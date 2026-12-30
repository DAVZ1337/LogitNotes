package com.example.data

import com.example.model.Note
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** [[Note]], [[Note#section]] or [[Note|shown text]]. */
val NOTE_LINK = Regex("""\[\[([^\[\]|#\n]+)(#[^\[\]|\n]*)?(?:\|([^\[\]\n]*))?\]\]""")

/** What a reader sees in place of the link. */
fun shownText(link: MatchResult): String =
    link.groupValues[3].ifBlank { link.groupValues[1].trim() + link.groupValues[2] }

/** Fenced blocks and inline code, where a link is only text. */
private val CODE = Regex("""^[ \t]*```.*?(?:^[ \t]*```[ \t]*$|\z)|`[^`\n]+`""", setOf(RegexOption.MULTILINE, RegexOption.DOT_MATCHES_ALL))

/** Titles are compared ignoring case and the spaces around them. */
fun titleKey(title: String): String = title.trim().lowercase()

private fun links(content: String): Sequence<MatchResult> {
    if ("[[" !in content) return emptySequence()
    val code = CODE.findAll(content).map { it.range }.toList()
    return NOTE_LINK.findAll(content).filter { link -> code.none { link.range.first in it } }
}

/** The titles a text links to, without repeating them. */
fun linkedTitles(content: String): List<String> =
    links(content).map { it.groupValues[1].trim() }.filter { it.isNotEmpty() }.distinctBy(::titleKey).toList()

/** Points the links to [old] at [new], keeping their section and shown text. */
fun renameLinks(content: String, old: String, new: String): String {
    val result = StringBuilder(content)
    for (link in links(content).toList().asReversed()) {
        val title = link.groups[1]!!
        if (titleKey(title.value) == titleKey(old)) result.replace(title.range.first, title.range.last + 1, new.trim())
    }
    return result.toString()
}

/** A title with these characters cannot be written inside a link. */
fun canBeLinked(title: String): Boolean = title.isNotBlank() && title.none { it in "[]|#\n" }

/** The notes that are not in the trash, by title. */
class NoteTitles(notes: List<Note>) {
    private val byKey = notes.filterNot { it.isArchived || it.title.isBlank() }.groupBy { titleKey(it.title) }

    /** When several notes share the title, one in the same folder goes first, and then the oldest. */
    fun find(title: String, fromFolder: String): Note? =
        byKey[titleKey(title)]?.minWithOrNull(compareBy({ it.folder != fromFolder }, { it.createdAt }, { it.id }))
}

/** A [missing] node is a title that some note links to but no note has. */
data class GraphNode(val id: String, val title: String, val folder: String?, val missing: Boolean = false)

/** [edges] are pairs of positions in [nodes], each pair only once whatever its direction. */
data class NoteGraph(val nodes: List<GraphNode>, val edges: List<Pair<Int, Int>>) {
    val neighbours: List<Set<Int>> by lazy {
        List(nodes.size) { mutableSetOf<Int>() }.also { sets ->
            edges.forEach { (a, b) -> sets[a] += b; sets[b] += a }
        }
    }

    /** The note and everything within [depth] links of it. */
    fun around(id: String, depth: Int): NoteGraph {
        val start = nodes.indexOfFirst { it.id == id }
        if (start < 0) return NoteGraph(emptyList(), emptyList())
        val kept = linkedSetOf(start)
        repeat(depth) { kept += kept.flatMap { neighbours[it] } }
        val position = kept.withIndex().associate { (new, old) -> old to new }
        return NoteGraph(
            kept.map { nodes[it] },
            edges.mapNotNull { (a, b) -> position[a]?.let { from -> position[b]?.let { to -> from to to } } }
        )
    }
}

/** Builds the graph, reading again only the notes whose text changed. */
class LinkIndex {
    private val parsed = HashMap<String, Pair<String, List<String>>>()

    fun build(notes: List<Note>): NoteGraph {
        val active = notes.filterNot { it.isArchived }
        parsed.keys.retainAll(active.mapTo(HashSet()) { it.id })
        val titles = NoteTitles(active)
        val nodes = active.mapTo(mutableListOf()) { GraphNode(it.id, it.title, it.folder) }
        val position = HashMap<String, Int>()
        nodes.forEachIndexed { index, node -> position[node.id] = index }
        val edges = LinkedHashSet<Pair<Int, Int>>()
        active.forEachIndexed { from, note ->
            val cached = parsed[note.id]?.takeIf { it.first == note.content }
                ?: (note.content to linkedTitles(note.content)).also { parsed[note.id] = it }
            for (title in cached.second) {
                val id = titles.find(title, note.folder)?.id ?: "missing:${titleKey(title)}"
                val to = position.getOrPut(id) {
                    nodes += GraphNode(id, title, null, missing = true)
                    nodes.lastIndex
                }
                if (from != to) edges += min(from, to) to maxOf(from, to)
            }
        }
        return NoteGraph(nodes, edges.toList())
    }

    fun clear() = parsed.clear()
}

data class Point(val x: Float, val y: Float)

/**
 * Places linked notes close together and the rest apart (Fruchterman-Reingold). Nodes only push the
 * ones in nearby cells, so the work grows with the number of notes and not with its square.
 * Notes that already had a place in [previous] start from it, so an edit does not shuffle the graph.
 */
fun layoutGraph(graph: NoteGraph, previous: Map<String, Point> = emptyMap(), onStep: () -> Unit = {}): Map<String, Point> {
    val count = graph.nodes.size
    val x = FloatArray(count)
    val y = FloatArray(count)
    // A sunflower spiral, with the notes of each folder together
    graph.nodes.indices.sortedBy { graph.nodes[it].folder ?: "" }.forEachIndexed { order, i ->
        val old = previous[graph.nodes[i].id]
        val radius = SPACING * 0.7f * sqrt(order.toFloat())
        val angle = order * (PI * (3 - sqrt(5.0))).toFloat()
        x[i] = old?.x ?: (radius * cos(angle))
        y[i] = old?.y ?: (radius * sin(angle))
    }
    val moveX = FloatArray(count)
    val moveY = FloatArray(count)
    val settled = count > 0 && graph.nodes.all { it.id in previous }
    val steps = if (count > 1500) 120 else 300
    val reach = SPACING * 3
    repeat(steps) { step ->
        onStep()
        moveX.fill(0f)
        moveY.fill(0f)
        fun cell(value: Float) = floor(value / reach).toInt()
        fun key(cx: Int, cy: Int) = (cx.toLong() shl 32) xor (cy.toLong() and 0xffffffffL)
        val cells = HashMap<Long, MutableList<Int>>()
        for (i in 0 until count) cells.getOrPut(key(cell(x[i]), cell(y[i]))) { mutableListOf() } += i
        for (i in 0 until count) {
            for (cx in cell(x[i]) - 1..cell(x[i]) + 1) for (cy in cell(y[i]) - 1..cell(y[i]) + 1) {
                for (j in cells[key(cx, cy)] ?: continue) {
                    if (j == i) continue
                    val dx = x[i] - x[j]
                    // Two notes on the same spot need some direction to separate
                    val dy = (y[i] - y[j]).let { if (dx == 0f && it == 0f) (i - j) * 0.01f else it }
                    val squared = maxOf(dx * dx + dy * dy, 1f)
                    if (squared > reach * reach) continue
                    val force = SPACING * SPACING / squared
                    moveX[i] += dx * force
                    moveY[i] += dy * force
                }
            }
            moveX[i] -= x[i] * GRAVITY
            moveY[i] -= y[i] * GRAVITY
        }
        for ((a, b) in graph.edges) {
            val dx = x[a] - x[b]
            val dy = y[a] - y[b]
            val pull = sqrt(dx * dx + dy * dy) / SPACING
            moveX[a] -= dx * pull
            moveY[a] -= dy * pull
            moveX[b] += dx * pull
            moveY[b] += dy * pull
        }
        val limit = (if (settled) SPACING * 0.1f else SPACING) * (1 - step / steps.toFloat())
        for (i in 0 until count) {
            val length = sqrt(moveX[i] * moveX[i] + moveY[i] * moveY[i])
            if (length < 0.001f) continue
            val scale = min(length, limit) / length
            x[i] += moveX[i] * scale
            y[i] += moveY[i] * scale
        }
    }
    return graph.nodes.withIndex().associate { (i, node) -> node.id to Point(x[i], y[i]) }
}

private const val SPACING = 90f
private const val GRAVITY = 0.12f
