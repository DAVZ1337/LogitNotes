package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.example.R
import com.example.data.GraphNode
import com.example.data.NoteGraph
import com.example.data.Point
import com.example.data.layoutGraph
import com.example.ui.VaultViewModel
import com.example.ui.theme.FolderAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/** How far from its note the local graph goes. */
private const val NEARBY = 2
private const val MAX_LABELS = 80
private const val DEFAULT_FOLDER = "General"
private val FOLDER_COLORS = listOf(
    FolderAmber, Color(0xFF0EA5E9), Color(0xFFA855F7), Color(0xFFF43F5E),
    Color(0xFF14B8A6), Color(0xFF6366F1), Color(0xFF84CC16), Color(0xFFEC4899)
)

data class GraphViewport(val scale: Float, val offset: Offset) {
    fun toScreen(point: Point) = Offset(point.x, point.y) * scale + offset

    fun zoom(factor: Float, around: Offset): GraphViewport {
        val new = (scale * factor).coerceIn(0.05f, 8f)
        return GraphViewport(new, around - (around - offset) * (new / scale))
    }

    fun centredOn(point: Point, size: Size, density: Float): GraphViewport {
        val near = maxOf(scale, density)
        return GraphViewport(near, size.center - Offset(point.x, point.y) * near)
    }
}

/** Shows every point. */
private fun fit(points: Collection<Point>, size: Size, density: Float): GraphViewport {
    if (points.isEmpty() || size.minDimension <= 0f) return GraphViewport(1f, size.center)
    val area = Rect(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y })
    val margin = 56 * density
    val room = Size(maxOf(size.width - margin * 2, 1f), maxOf(size.height - margin * 2, 1f))
    val scale = minOf(room.width / maxOf(area.width, 1f), room.height / maxOf(area.height, 1f)).coerceIn(0.05f, 1.6f * density)
    return GraphViewport(scale, size.center - area.center * scale)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GraphScreen(screen: VaultViewModel.Screen.Graph, viewModel: VaultViewModel, modifier: Modifier = Modifier) {
    val whole by viewModel.noteGraph.collectAsState(initial = null)
    val graph = remember(whole, screen) {
        if (screen.noteId == null) whole else whole?.around(screen.noteId, NEARBY)
    }
    // From the whole vault, so a folder has the same colour in both graphs
    val colors = remember(whole) {
        whole?.nodes.orEmpty().mapNotNull { it.folder }.distinctBy { it.lowercase() }
            .filterNot { it.equals(DEFAULT_FOLDER, true) }.sortedBy { it.lowercase() }
            .withIndex().associate { (i, folder) -> folder.lowercase() to FOLDER_COLORS[i % FOLDER_COLORS.size] }
    }
    val plain = MaterialTheme.colorScheme.onSurfaceVariant
    val density = LocalDensity.current.density

    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<String?>(null) }
    var onlyLoose by remember { mutableStateOf(false) }
    var placed by remember { mutableStateOf<Pair<NoteGraph, Map<String, Point>>?>(null) }
    // Null until the user moves it
    var moved by remember { mutableStateOf(viewModel.graphViews[screen]) }
    var size by remember { mutableStateOf(Size.Zero) }

    fun move(view: GraphViewport?) {
        moved = view
        viewModel.graphViews = if (view == null) viewModel.graphViews - screen else viewModel.graphViews + (screen to view)
    }

    LaunchedEffect(graph) {
        val current = graph ?: return@LaunchedEffect
        // Only the whole graph keeps its places. A local one is better arranged on its own.
        val previous = placed?.second ?: if (screen.noteId == null) viewModel.graphPoints else emptyMap()
        val points = withContext(Dispatchers.Default) { layoutGraph(current, previous) { ensureActive() } }
        placed = current to points
        if (screen.noteId == null) viewModel.graphPoints = points
    }

    BackHandler { viewModel.goBack() }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    val note = graph?.nodes?.firstOrNull { it.id == screen.noteId }
                    Text(
                        text = if (note == null) stringResource(R.string.graph_title)
                        else stringResource(R.string.graph_of, note.title),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { viewModel.goBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                    }
                },
                actions = {
                    if (screen.noteId != null) {
                        IconButton(onClick = { viewModel.openFromHere(VaultViewModel.Screen.Graph(null)) }) {
                            Icon(Icons.Default.Hub, stringResource(R.string.graph_whole_vault))
                        }
                    }
                    IconButton(onClick = { move(null) }) {
                        Icon(Icons.Default.FitScreen, stringResource(R.string.graph_show_all))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { innerPadding ->
        Column(Modifier.fillMaxSize().padding(innerPadding).imePadding()) {
            val points = placed?.takeIf { it.first == graph }?.second
            val view = moved ?: remember(points, size) { fit(points?.values.orEmpty(), size, density) }
            val loose = remember(graph) {
                graph?.let { g -> g.nodes.indices.filter { g.neighbours[it].isEmpty() }.toSet() }.orEmpty()
            }
            Search(graph, query, onQuery = { query = it; if (it.isBlank()) found = null }) { node ->
                onlyLoose = false
                found = node.id
                points?.get(node.id)?.let { move(view.centredOn(it, size, density)) }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    graph == null || points == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    graph.nodes.isEmpty() ->
                        Text(stringResource(R.string.graph_empty), Modifier.align(Alignment.Center), color = plain)
                    else -> GraphCanvas(
                        graph, points, view,
                        colorOf = { node -> node.folder?.let { colors[it.lowercase()] } ?: plain },
                        highlighted = when {
                            onlyLoose -> loose
                            found != null -> graph.nodes.indexOfFirst { it.id == found }.takeIf { it >= 0 }
                                ?.let { graph.neighbours[it] + it }
                            else -> null
                        },
                        main = found ?: screen.noteId,
                        onSize = { size = it },
                        onMove = { move(it) },
                        onOpen = { node ->
                            if (node.missing) viewModel.openLink(node.title, DEFAULT_FOLDER)
                            else viewModel.openFromHere(VaultViewModel.Screen.NoteDetail(node.id))
                        }
                    )
                }
            }
            if (graph != null) Legend(graph, { colors[it.lowercase()] ?: plain }, loose.size, onlyLoose) { onlyLoose = !onlyLoose }
        }
    }
}

@Composable
private fun GraphCanvas(
    graph: NoteGraph,
    points: Map<String, Point>,
    view: GraphViewport,
    colorOf: (GraphNode) -> Color,
    highlighted: Set<Int>?,
    main: String?,
    onSize: (Size) -> Unit,
    onMove: (GraphViewport) -> Unit,
    onOpen: (GraphNode) -> Unit
) {
    val density = LocalDensity.current
    val theme = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer(256)
    val labelStyle = MaterialTheme.typography.labelMedium
    val description = stringResource(R.string.graph_size, graph.nodes.size, graph.edges.size)
    val byDegree = remember(graph) { graph.nodes.indices.sortedByDescending { graph.neighbours[it].size } }

    fun radius(index: Int) = with(density) {
        (6 + 2 * sqrt(graph.neighbours[index].size.toFloat())).dp.toPx() * (view.scale / this.density).coerceIn(0.4f, 1.5f)
    }

    fun nodeAt(position: Offset): Int? {
        // Never less than a fingertip
        val reach = with(density) { 24.dp.toPx() }
        return graph.nodes.indices
            .map { it to (view.toScreen(points.getValue(graph.nodes[it].id)) - position).getDistance() }
            .filter { (index, distance) -> distance <= maxOf(radius(index), reach) }
            .minByOrNull { it.second }?.first
    }
    // The gesture detectors outlive a recomposition, so they must read the latest values
    val transform by rememberUpdatedState { centre: Offset, pan: Offset, zoom: Float ->
        val zoomed = view.zoom(zoom, centre)
        onMove(zoomed.copy(offset = zoomed.offset + pan))
    }
    val tap by rememberUpdatedState { position: Offset -> nodeAt(position)?.let { onOpen(graph.nodes[it]) } }

    Canvas(
        Modifier
            .fillMaxSize()
            .clipToBounds()
            .testTag("graph_canvas")
            .onSizeChanged { onSize(it.toSize()) }
            .semantics { contentDescription = description }
            .pointerInput(Unit) { detectTransformGestures { centre, pan, zoom, _ -> transform(centre, pan, zoom) } }
            .pointerInput(Unit) { detectTapGestures { tap(it) } }
    ) {
        val places = graph.nodes.map { view.toScreen(points.getValue(it.id)) }
        val visible = Rect(Offset.Zero, size).inflate(40.dp.toPx())
        for ((a, b) in graph.edges) {
            val outside = maxOf(places[a].x, places[b].x) < visible.left || minOf(places[a].x, places[b].x) > visible.right ||
                    maxOf(places[a].y, places[b].y) < visible.top || minOf(places[a].y, places[b].y) > visible.bottom
            if (outside) continue
            val lit = highlighted != null && a in highlighted && b in highlighted
            drawLine(
                color = if (lit) theme.onSurface else theme.onSurfaceVariant,
                start = places[a], end = places[b], strokeWidth = (if (lit) 1.5.dp else 1.dp).toPx(),
                alpha = if (lit) 1f else if (highlighted == null) 0.45f else 0.12f
            )
        }
        for (index in graph.nodes.indices) {
            val node = graph.nodes[index]
            if (places[index] !in visible) continue
            val alpha = if (highlighted == null || index in highlighted) 1f else 0.2f
            val radius = radius(index)
            // Covers the lines that end under the node
            drawCircle(theme.background, radius, places[index])
            if (node.missing) drawCircle(theme.error, radius, places[index], alpha, Stroke(1.5.dp.toPx()))
            else drawCircle(colorOf(node), radius, places[index], alpha)
            if (node.id == main) drawCircle(theme.onSurface, radius + 4.dp.toPx(), places[index], style = Stroke(2.dp.toPx()))
        }
        // The most linked notes choose first, and a label that would cover another is left out
        val taken = mutableListOf<Rect>()
        val first = graph.nodes.indexOfFirst { it.id == main }
        for (index in if (first >= 0) listOf(first) + (byDegree - first) else byDegree) {
            if (taken.size >= MAX_LABELS) break
            if (places[index] !in visible || (highlighted != null && index !in highlighted)) continue
            val text = measurer.measure(
                graph.nodes[index].title, labelStyle, TextOverflow.Ellipsis, maxLines = 1,
                constraints = Constraints(maxWidth = 140.dp.roundToPx())
            )
            val corner = places[index] + Offset(-text.size.width / 2f, radius(index) + 4.dp.toPx())
            val area = Rect(corner, text.size.toSize())
            if (index != first && taken.any { it.overlaps(area) }) continue
            taken += area
            // So a line behind the label does not make it hard to read
            drawRect(theme.background, corner, area.size, alpha = 0.7f)
            drawText(text, if (graph.nodes[index].missing) theme.error else theme.onSurface, corner)
        }
    }
}

@Composable
private fun Search(graph: NoteGraph?, query: String, onQuery: (String) -> Unit, onFind: (GraphNode) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val matches = remember(graph, query) {
        if (query.isBlank()) emptyList() else graph?.nodes.orEmpty().filter { it.title.contains(query.trim(), true) }.take(5)
    }
    fun find(node: GraphNode) {
        open = false
        focus.clearFocus()
        onFind(node)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { open = true; onQuery(it) },
            modifier = Modifier.fillMaxWidth().testTag("graph_search"),
            placeholder = { Text(stringResource(R.string.graph_find)) },
            leadingIcon = { Icon(Icons.Default.Search, null, Modifier.size(20.dp)) },
            trailingIcon = if (query.isEmpty()) null else ({
                IconButton(onClick = { onQuery("") }) {
                    Icon(Icons.Default.Close, stringResource(R.string.action_close), Modifier.size(18.dp))
                }
            }),
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { matches.firstOrNull()?.let(::find) })
        )
        if (open && query.isNotBlank()) {
            if (matches.isEmpty()) Text(stringResource(R.string.graph_no_results), Modifier.padding(12.dp))
            matches.forEach { node ->
                Text(
                    node.title, Modifier.fillMaxWidth().clickable { find(node) }.padding(12.dp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun Legend(graph: NoteGraph, colorOf: (String) -> Color, loose: Int, onlyLoose: Boolean, onLoose: () -> Unit) {
    val folders = remember(graph) {
        graph.nodes.mapNotNull { it.folder }.distinctBy { it.lowercase() }.sortedBy { it.lowercase() }
    }
    val missing = graph.nodes.count { it.missing }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (loose > 0) Surface(
            shape = RoundedCornerShape(10.dp),
            color = if (onlyLoose) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onLoose)
        ) {
            Text(
                stringResource(R.string.graph_loose, loose), Modifier.padding(12.dp, 10.dp),
                style = MaterialTheme.typography.labelMedium
            )
        }
        if (missing > 0) Text(
            stringResource(R.string.graph_missing, missing),
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium
        )
        folders.forEach { folder ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.size(10.dp).background(colorOf(folder), CircleShape))
                Text(folder, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
    }
}
