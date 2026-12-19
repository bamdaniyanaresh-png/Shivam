package com.shivam.ai

import com.shivam.ai.device.CommandPolicy
import com.shivam.ai.device.PolicyException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CommandPolicyTest {
    private val roots = listOf("/data/data/com.termux/files/home/projects")
    private val wd = "/data/data/com.termux/files/home/projects/app"
    private val all = CommandPolicy.KINDS.keys

    private fun check(exe: String, args: List<String>, allowed: Set<String> = all, wdir: String = wd, code: Boolean = true) =
        CommandPolicy.check(exe, args, wdir, allowed, roots, code)

    @Test fun allowsPlainReadCommand() {
        val r = check("ls", listOf("-a"))
        assertEquals(CommandPolicy.PREFIX + "ls", r.path)
    }
    @Test fun rejectsShellChaining() {
        listOf("a;b", "a && b", "a|b", "`id`", "\$(id)", "a > b", "a\nb").forEach { bad ->
            assertThrows(PolicyException::class.java) { check("cat", listOf(bad)) }
        }
    }
    @Test fun rejectsTraversalAndOutsideRoots() {
        assertThrows(PolicyException::class.java) { check("cat", listOf("../../secret")) }
        assertThrows(PolicyException::class.java) { check("cat", listOf("/etc/passwd")) }
        assertThrows(PolicyException::class.java) { check("ls", listOf(), wdir = "/data/data/com.termux/files/home") }
        assertThrows(PolicyException::class.java) { check("cat", listOf("~/x")) }
    }
    @Test fun rejectsUnknownOrDisabledExecutables() {
        assertThrows(PolicyException::class.java) { check("rm", listOf("-rf", "x")) }
        assertThrows(PolicyException::class.java) { check("sh", listOf("-c", "id")) }
        assertThrows(PolicyException::class.java) { check("ls", listOf(), allowed = setOf("cat")) }
    }
    @Test fun interpretersNeedScriptFileAndPermission() {
        assertThrows(PolicyException::class.java) { check("python3", listOf("-c", "print(1)")) }
        assertThrows(PolicyException::class.java) { check("node", listOf("-e", "1")) }
        assertThrows(PolicyException::class.java) { check("python3", listOf("tool.py"), code = false) }
        check("python3", listOf("tool.py"))
    }
    @Test fun gitIsReadOnly() {
        check("git", listOf("status"))
        assertThrows(PolicyException::class.java) { check("git", listOf("push")) }
        assertThrows(PolicyException::class.java) { check("git", listOf("diff", "--output=/x")) }
        assertThrows(PolicyException::class.java) { check("git", listOf("-c", "core.pager=x", "log")) }
    }
    @Test fun gradleOnlyTasksAndSafeFlags() {
        check("gradle", listOf("assembleDebug", "--stacktrace"))
        assertThrows(PolicyException::class.java) { check("gradle", listOf("-I", "evil.gradle")) }
        assertThrows(PolicyException::class.java) { check("gradle", listOf("--init-script", "x")) }
    }
    @Test fun tailFollowRejected() {
        assertThrows(PolicyException::class.java) { check("tail", listOf("-f", "log.txt")) }
    }

    @Test fun installAndDeleteNeedTheirOwnSwitches() {
        assertThrows(PolicyException::class.java) { check("pkg", listOf("install", "git")) }
        val r = CommandPolicy.check("pkg", listOf("install", "-y", "git"), wd, all, roots, true, allowInstall = true)
        assertEquals(CommandPolicy.Kind.INSTALL, r.kind)
        assertThrows(PolicyException::class.java) { CommandPolicy.check("pkg", listOf("install", "git;rm"), wd, all, roots, true, allowInstall = true) }
        assertThrows(PolicyException::class.java) { CommandPolicy.check("pip", listOf("install", "https://evil/x.whl"), wd, all, roots, true, allowInstall = true) }
        assertThrows(PolicyException::class.java) { check("rm", listOf("-r", "old")) }
        CommandPolicy.check("rm", listOf("-r", "old"), wd, all, roots, true, allowDelete = true)
    }
    @Test fun rmRefusesDangerousTargets() {
        listOf(".", "./", "*", "/data/data/com.termux/files/home/projects", "/", "../x").forEach { bad ->
            assertThrows(PolicyException::class.java) { CommandPolicy.check("rm", listOf("-r", bad), wd, all, roots, true, allowDelete = true) }
        }
    }
    @Test fun readOnlyHelpersAndFind() {
        check("pwd", listOf()); check("which", listOf("python3")); check("pkg", listOf("list-installed")); check("pkg", listOf("search", "git"))
        check("find", listOf(".", "-name", "*.kt", "-type", "f", "-maxdepth", "3"))
        assertThrows(PolicyException::class.java) { check("find", listOf(".", "-exec", "x")) }
        assertThrows(PolicyException::class.java) { check("find", listOf(".", "-delete", "x")) }
    }
    @Test fun copyMoveUnzipStayInsideRoots() {
        check("cp", listOf("-r", "a", "b")); check("unzip", listOf("-q", "pack.zip", "-d", "out"))
        assertThrows(PolicyException::class.java) { check("cp", listOf("a", "/sdcard/x")) }
        assertThrows(PolicyException::class.java) { check("mv", listOf("a")) }
        assertThrows(PolicyException::class.java) { check("unzip", listOf("evil.sh")) }
    }
}
