package com.shivam.ai

import com.shivam.ai.data.ChunkEntity
import com.shivam.ai.data.Diff
import com.shivam.ai.data.Retriever
import com.shivam.ai.data.Workspace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RetrieverTest {
    private fun c(path: String, text: String) = ChunkEntity(projectId = "p", path = path, ordinal = 0, text = text, indexedAt = 0)

    @Test fun ranksRelevantChunkFirst() {
        val hits = Retriever.rank("parse manifest uuid", listOf(
            c("a.kt", "fun unrelated() {}"),
            c("b.kt", "validate manifest uuid; parse manifest; uuid uuid"),
            c("notes.md", "manifest")
        ), 3)
        assertEquals("b.kt", hits.first().path)
        assertTrue(hits.none { it.path == "a.kt" })
    }
    @Test fun emptyQueryReturnsNothing() { assertTrue(Retriever.rank("the and", listOf(c("a", "the and")), 3).isEmpty()) }
    @Test fun chunkingKeepsAllText() {
        val text = (1..400).joinToString("\n") { "line number $it" }
        val chunks = Workspace.chunk(text)
        assertTrue(chunks.size > 1)
        assertEquals(text.lines().size, chunks.sumOf { it.trimEnd('\n').lines().size })
    }
    @Test fun diffMarksChanges() {
        val d = Diff.unified("a\nb\nc", "a\nB\nc")
        assertTrue(d.contains("- b")); assertTrue(d.contains("+ B"))
    }
}
