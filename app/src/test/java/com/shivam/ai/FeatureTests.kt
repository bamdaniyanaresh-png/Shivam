package com.shivam.ai

import com.shivam.ai.data.DepMap
import com.shivam.ai.data.Vec
import com.shivam.ai.ui.UndoStack
import com.shivam.ai.web.HtmlText
import com.shivam.ai.web.RobotsRules
import com.shivam.ai.web.SearchResult
import com.shivam.ai.web.WebResearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress

class FeatureTests {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun undoRedoAndGrouping() {
        val u = UndoStack("a")
        u.record("ab", 10_000); u.record("abc", 10_100)            // grouped (within 800 ms)
        u.record("abcd", 20_000)                                     // new step
        assertEquals("abc", u.undo()); assertEquals("a", u.undo()); assertFalse(u.canUndo())
        assertEquals("abc", u.redo()); assertTrue(u.canRedo())
        u.record("zzz", 30_000); assertFalse(u.canRedo())
    }
    @Test fun vectorsRoundTripAndCosine() {
        val v = floatArrayOf(0.5f, -1f, 2f)
        assertTrue(Vec.unpack(Vec.pack(v)).contentEquals(v))
        assertEquals(1.0, Vec.cosine(v, v), 1e-6); assertEquals(0.0, Vec.cosine(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f)), 1e-6)
    }
    @Test fun htmlToTextDropsScriptsAndDecodes() {
        val t = HtmlText.toText("<html><head><title>x</title></head><body><script>var secret=1</script><p>Hello &amp; welcome</p><p>Second</p></body></html>")
        assertTrue(t.contains("Hello & welcome")); assertFalse(t.contains("secret")); assertFalse(t.contains("<"))
    }
    @Test fun passagesPreferMatchingParagraphs() {
        val text = "Intro paragraph that is long enough to be kept as a paragraph here.\n\nThe gradle plugin must be applied in the build file before use, see docs.\n\nUnrelated closing paragraph with nothing relevant at all in it."
        assertTrue(HtmlText.passages(text, "gradle plugin", 1).single().contains("gradle plugin"))
    }
    @Test fun robotsLongestMatchWins() {
        val r = "User-agent: *\nDisallow: /private\nAllow: /private/ok\n"
        assertFalse(RobotsRules.allowed(r, "shivambot", "/private/x")); assertTrue(RobotsRules.allowed(r, "shivambot", "/private/ok/a"))
        assertTrue(RobotsRules.allowed(r, "shivambot", "/public")); assertTrue(RobotsRules.allowed("", "shivambot", "/x"))
        assertFalse(RobotsRules.allowed("User-agent: shivambot\nDisallow: /\n", "ShivamBot/0.1", "/anything"))
    }
    @Test fun searchRankDedupesAndPrefersOfficialDocs() {
        val out = WebResearch.rank(listOf(
            SearchResult("blog", "https://blog.example.com/post?utm_source=x", ""),
            SearchResult("docs", "https://learn.microsoft.com/minecraft/creator", ""),
            SearchResult("blog again", "https://blog.example.com/post", "")))
        assertEquals(2, out.size); assertEquals("docs", out.first().title)
    }
    @Test fun ssrfBlocksPrivateAddresses() {
        listOf("127.0.0.1", "10.0.0.5", "192.168.1.1", "169.254.169.254", "100.64.0.1", "0.0.0.0", "fd00::1", "::1").forEach {
            assertFalse(it, WebResearch.isPublicAddress(InetAddress.getByName(it)))
        }
        assertTrue(WebResearch.isPublicAddress(InetAddress.getByName("8.8.8.8")))
    }
    @Test fun dependencyMapResolvesKotlinPythonAndJs() {
        fun w(p: String, c: String) { File(tmp.root, p).also { it.parentFile?.mkdirs() }.writeText(c) }
        w("a/Main.kt", "package a\nimport b.Util\nclass Main"); w("b/Util.kt", "package b\nclass Util")
        w("app.js", "import x from \"./lib\";\n"); w("lib.js", "export default 1")
        w("m.py", "from pkg.helper import h\n"); w("pkg/helper.py", "h = 1")
        val m = DepMap.build(tmp.root, listOf("a/Main.kt", "b/Util.kt", "app.js", "lib.js", "m.py", "pkg/helper.py"))
        assertEquals(setOf("b/Util.kt"), m["a/Main.kt"]); assertEquals(setOf("lib.js"), m["app.js"]); assertEquals(setOf("pkg/helper.py"), m["m.py"])
    }
}
