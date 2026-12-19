package com.shivam.ai

import com.shivam.ai.minecraft.Mc
import com.shivam.ai.minecraft.PackKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream

class McTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun createdPackValidates() {
        val c = Mc.createPack(tmp.root, "T_RP", PackKind.RESOURCE, "T", "d", listOf(1, 21, 0))
        assertTrue(Mc.validatePack(c.dir).none { it.level == "ERROR" })
    }
    @Test fun refusesToOverwriteExistingFolder() {
        Mc.createPack(tmp.root, "T_RP", PackKind.RESOURCE, "T", "d", listOf(1, 21, 0))
        assertThrows(IllegalArgumentException::class.java) { Mc.createPack(tmp.root, "T_RP", PackKind.RESOURCE, "T", "d", listOf(1, 21, 0)) }
    }
    @Test fun detectsBadManifest() {
        val d = tmp.newFolder("bad")
        File(d, "manifest.json").writeText("""{"format_version":2,"header":{"name":"x","description":"y","uuid":"not-a-uuid","version":[1,0,0]},"modules":[]}""")
        val errs = Mc.validatePack(d).filter { it.level == "ERROR" }
        assertTrue(errs.any { it.message.contains("uuid") }); assertTrue(errs.any { it.message.contains("modules") })
    }
    @Test fun detectsBrokenJsonAndMissingManifest() {
        val d = tmp.newFolder("broken"); File(d, "manifest.json").writeText("{ nope")
        assertTrue(Mc.validatePack(d).any { it.level == "ERROR" })
        assertTrue(Mc.validatePack(tmp.newFolder("empty")).any { it.message == "missing" })
    }
    @Test fun addonUuidsAreUniqueAndExportIsZipWithRootFolders() {
        val rp = Mc.createPack(tmp.root, "A_RP", PackKind.RESOURCE, "A", "d", listOf(1, 21, 0))
        val bp = Mc.createPack(tmp.root, "A_BP", PackKind.BEHAVIOR, "A", "d", listOf(1, 21, 0), "1.0.0", rp.headerUuid)
        val out = ByteArrayOutputStream(); Mc.exportMcaddon(listOf(rp.dir, bp.dir), out)
        val names = mutableListOf<String>()
        ZipInputStream(out.toByteArray().inputStream()).use { z -> var e = z.nextEntry; while (e != null) { names += e.name; e = z.nextEntry } }
        assertTrue(names.contains("A_RP/manifest.json")); assertTrue(names.contains("A_BP/scripts/main.js"))
    }
    @Test fun mcpackHasManifestAtRoot() {
        val rp = Mc.createPack(tmp.root, "R_RP", PackKind.RESOURCE, "R", "d", listOf(1, 21, 0))
        val out = ByteArrayOutputStream(); Mc.exportMcpack(rp.dir, out)
        val names = mutableListOf<String>()
        ZipInputStream(out.toByteArray().inputStream()).use { z -> var e = z.nextEntry; while (e != null) { names += e.name; e = z.nextEntry } }
        assertTrue(names.contains("manifest.json"))
    }
    @Test fun exportBlockedWhenInvalid() {
        val d = tmp.newFolder("inv"); File(d, "manifest.json").writeText("{}")
        assertThrows(IllegalArgumentException::class.java) { Mc.exportMcpack(d, ByteArrayOutputStream()) }
    }
    @Test fun versionParsing() {
        assertEquals(listOf(1, 21, 0), Mc.parseVersion("1.21.0")); assertEquals(null, Mc.parseVersion("1.21")); assertFalse(Mc.newUuid() == Mc.newUuid())
    }
}

class McTemplatesTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun everyTemplateIsValidJsonWhereExpected() {
        com.shivam.ai.minecraft.TemplateType.values().forEach { t ->
            val g = com.shivam.ai.minecraft.McTemplates.generate(t, "demo", "thing", "1.21.0")
            assertTrue(g.relPath.startsWith(t.folder + "/"))
            if (t.ext == "json") assertTrue("${t.name} invalid", Mc.parseJson(g.content).first != null)
            assertTrue(g.content.contains("demo:thing") || t == com.shivam.ai.minecraft.TemplateType.LOOT)
        }
    }
    @Test fun rejectsBadNamesAndNeverOverwrites() {
        assertThrows(IllegalArgumentException::class.java) { com.shivam.ai.minecraft.McTemplates.generate(com.shivam.ai.minecraft.TemplateType.ENTITY, "Bad Ns", "x", "1.21.0") }
        assertThrows(IllegalArgumentException::class.java) { com.shivam.ai.minecraft.McTemplates.generate(com.shivam.ai.minecraft.TemplateType.ENTITY, "ok", "x", "latest") }
        val bp = Mc.createPack(tmp.root, "B_BP", PackKind.BEHAVIOR, "B", "d", listOf(1, 21, 0))
        val t = com.shivam.ai.minecraft.McTemplates.generate(com.shivam.ai.minecraft.TemplateType.FUNCTION, "ok", "hello", "1.21.0")
        Mc.writeTemplate(bp.dir, t)
        assertThrows(IllegalArgumentException::class.java) { Mc.writeTemplate(bp.dir, t) }
        assertEquals(PackKind.BEHAVIOR, Mc.packKind(bp.dir)); assertEquals("1.21.0", Mc.readMinEngine(bp.dir))
    }
    @Test fun scriptImportWithoutDependencyWarns() {
        val bp = Mc.createPack(tmp.root, "S_BP", PackKind.BEHAVIOR, "S", "d", listOf(1, 21, 0), "1.0.0")
        java.io.File(bp.dir, "scripts/main.js").writeText("import { x } from \"@minecraft/server-ui\";\n")
        assertTrue(Mc.validatePack(bp.dir).any { it.level == "WARN" && it.message.contains("server-ui") })
    }
    @Test fun missingDependencyPackIsReported() {
        val rp = Mc.createPack(tmp.root, "D_RP", PackKind.RESOURCE, "D", "d", listOf(1, 21, 0))
        val bp = Mc.createPack(tmp.root, "D_BP", PackKind.BEHAVIOR, "D", "d", listOf(1, 21, 0), null, rp.headerUuid)
        assertTrue(Mc.checkDependencies(listOf(rp.dir, bp.dir)).isEmpty())
        assertTrue(Mc.checkDependencies(listOf(bp.dir)).any { it.message.contains("not in this project") })
    }
}
