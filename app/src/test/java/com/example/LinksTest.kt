package com.example

import com.example.data.LinkIndex
import com.example.model.Note
import com.example.data.layoutGraph
import com.example.data.linkedTitles
import com.example.data.renameLinks
import java.util.UUID
import kotlin.math.hypot
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class LinksTest {
    private fun note(title: String, content: String = "", trashed: Boolean = false) =
        Note(UUID.randomUUID().toString(), title, content, isArchived = trashed)

    @Test
    fun `finds links but not the ones written as code`() {
        val text = "[[A]] [[a]] [[B|texto]] [[C#parte]] `[[D]]`\n```\n[[E]]\n```\n[[F]] [[]] [G] [[H"
        assertEquals(listOf("A", "B", "C", "F"), linkedTitles(text))
        assertEquals(listOf("A"), linkedTitles("[[A]]\n```\n[[sin cerrar]]"))
    }

    @Test
    fun `renaming keeps the section and the shown text`() {
        assertEquals("[[N\$1#x|y]] [[Ab]]", renameLinks("[[a#x|y]] [[Ab]]", "A", "N\$1"))
    }

    @Test
    fun `each pair of notes is joined once and missing notes are marked`() {
        val a = note("A", "[[B]] [[B]] [[A]] [[Nada]] [[nada]] [[Borrada]]")
        val b = note("B", "[[A]]")
        val index = LinkIndex()
        val graph = index.build(listOf(a, b, note("Borrada", trashed = true), note("Suelta")))
        assertEquals(listOf("A", "B", "Suelta", "Nada", "Borrada"), graph.nodes.map { it.title })
        assertEquals(listOf("Nada", "Borrada"), graph.nodes.filter { it.missing }.map { it.title })
        assertEquals(3, graph.edges.size)

        val edited = index.build(listOf(a.copy(content = ""), b.copy(content = "")))
        assertTrue(edited.edges.isEmpty())
        assertEquals(2, edited.nodes.size)
    }

    @Test
    fun `the local graph stops at its depth`() {
        val chain = listOf(note("A", "[[B]]"), note("B", "[[C]]"), note("C", "[[D]]"), note("D"))
        val near = LinkIndex().build(chain).around(chain[0].id, 2)
        assertEquals(listOf("A", "B", "C"), near.nodes.map { it.title })
        assertEquals(2, near.edges.size)
    }

    @Test
    fun `a large vault is placed in reasonable time and without overlaps`() {
        val notes = (0 until 3000).map { note("N$it", "[[N${it / 3}]] [[N${it * 7 % 3000}]]") }
        val graph = LinkIndex().build(notes)
        val start = System.nanoTime()
        val points = layoutGraph(graph)
        val seconds = (System.nanoTime() - start) / 1e9
        println("3000 notes placed in $seconds s")
        assertEquals(3000, points.size)
        assertTrue(points.values.all { it.x.isFinite() && it.y.isFinite() })
        assertTrue("$seconds s", seconds < 20)
        val small = layoutGraph(LinkIndex().build(notes.take(40))).values.toList()
        for (i in small.indices) for (j in 0 until i) assertTrue(hypot(small[i].x - small[j].x, small[i].y - small[j].y) > 5)
    }
}
