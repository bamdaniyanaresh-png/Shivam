package com.shivam.ai.device

class PolicyException(msg: String) : Exception(msg)

/**
 * Pure, unit-testable policy for model-proposed commands. There is NO shell: an executable path plus a
 * separate argument array is dispatched. Anything not explicitly allowed is rejected.
 * Kinds: READ (inspect), WRITE (create/copy/move), PROJECT (runs project code), INSTALL (pkg/pip install), DELETE (rm).
 * PROJECT/INSTALL/DELETE additionally need their own user switches.
 */
object CommandPolicy {
    const val PREFIX = "/data/data/com.termux/files/usr/bin/"
    enum class Kind { READ, WRITE, PROJECT, INSTALL, DELETE }

    class Resolved(val path: String, val args: List<String>, val workdir: String, val kind: Kind) {
        fun display() = "cd $workdir\n$path ${args.joinToString(" ")}".trim()
    }

    val KINDS = mapOf(
        "ls" to Kind.READ, "cat" to Kind.READ, "head" to Kind.READ, "tail" to Kind.READ, "wc" to Kind.READ,
        "grep" to Kind.READ, "git" to Kind.READ, "pwd" to Kind.READ, "echo" to Kind.READ, "find" to Kind.READ,
        "diff" to Kind.READ, "which" to Kind.READ, "pkg" to Kind.READ, "pip" to Kind.READ,
        "mkdir" to Kind.WRITE, "touch" to Kind.WRITE, "cp" to Kind.WRITE, "mv" to Kind.WRITE, "unzip" to Kind.WRITE,
        "rm" to Kind.DELETE,
        "python3" to Kind.PROJECT, "node" to Kind.PROJECT, "gradle" to Kind.PROJECT, "gradlew" to Kind.PROJECT
    )

    private val BAD = Regex("[;&|`$<>\\n\\r\\u0000]")
    private val SAFE_FLAG = Regex("^-[A-Za-z0-9]{1,6}$")
    private val GREP_FLAG = Regex("^-[nirlcwFEH]{1,8}$")
    private val GIT_SUB = setOf("status", "diff", "log", "show")
    private val GIT_FLAGS = setOf("--stat", "--oneline", "--name-only", "--name-status", "--cached", "--short", "-s", "-b", "--no-color")
    private val GRADLE_FLAGS = setOf("--stacktrace", "--info", "--offline", "--no-daemon")
    private val TASK = Regex("^[A-Za-z][A-Za-z0-9:_-]*$")
    private val REF = Regex("^[A-Za-z0-9._/@~^-]+$")
    private val PKG_NAME = Regex("^[a-z0-9][a-z0-9+._-]{0,60}$")
    private val PIP_NAME = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,60}(==[0-9][A-Za-z0-9.]{0,20})?$")
    private val WHICH_NAME = Regex("^[A-Za-z0-9._+-]{1,40}$")

    private fun inRoots(p: String, roots: List<String>) = roots.any { r ->
        val rr = r.trimEnd('/'); p == rr || p.startsWith("$rr/")
    }
    private fun strictlyInside(p: String, roots: List<String>) = roots.any { r -> p.startsWith(r.trimEnd('/') + "/") }

    private fun checkPathArg(a: String, roots: List<String>) {
        if (a.startsWith("~")) throw PolicyException("'~' paths are not allowed")
        if (a.split('/').any { it == ".." }) throw PolicyException("'..' is not allowed in paths")
        if (a.startsWith("/") && !inRoots(a, roots)) throw PolicyException("Path outside allowed folders: $a")
    }

    private fun onlyFlags(exe: String, flags: List<String>, ok: Set<String>) {
        flags.forEach { if (it !in ok) throw PolicyException("$exe: flag not allowed: $it") }
    }

    fun check(
        exe: String, args: List<String>, workdir: String, allowed: Set<String>, roots: List<String>,
        projectCodeOk: Boolean, allowInstall: Boolean = false, allowDelete: Boolean = false
    ): Resolved {
        var kind = KINDS[exe] ?: throw PolicyException("Executable not in catalogue: $exe")
        if (exe !in allowed) throw PolicyException("Executable not enabled by the user: $exe")
        if (kind == Kind.PROJECT && !projectCodeOk) throw PolicyException("Running project code is disabled in settings")
        if (kind == Kind.DELETE && !allowDelete) throw PolicyException("Deleting files is disabled in settings")
        if (!workdir.startsWith("/") || workdir.split('/').any { it == ".." } || !inRoots(workdir, roots))
            throw PolicyException("Working directory must be inside an allowed folder")
        if (args.size > 20) throw PolicyException("Too many arguments")
        for (a in args) {
            if (a.length > 500) throw PolicyException("Argument too long")
            if (BAD.containsMatchIn(a)) throw PolicyException("Shell metacharacters are not allowed: $a")
            if (!a.startsWith("-")) checkPathArg(a, roots)
        }
        val flags = args.filter { it.startsWith("-") }
        val pos = args.filter { !it.startsWith("-") }
        when (exe) {
            "git" -> {
                if (args.isEmpty() || args[0] !in GIT_SUB) throw PolicyException("git: only ${GIT_SUB.joinToString()} allowed")
                for (a in args.drop(1)) {
                    val ok = if (a.startsWith("-")) a in GIT_FLAGS || Regex("^-\\d{1,2}$").matches(a) else REF.matches(a)
                    if (!ok) throw PolicyException("git: argument not allowed: $a")
                }
            }
            "grep" -> flags.forEach { if (!GREP_FLAG.matches(it)) throw PolicyException("grep: flag not allowed: $it") }
            "ls", "cat", "head", "tail", "wc" -> flags.forEach {
                if (!SAFE_FLAG.matches(it) || (exe == "tail" && 'f' in it)) throw PolicyException("$exe: flag not allowed: $it")
            }
            "mkdir" -> { onlyFlags(exe, flags, setOf("-p")); if (pos.isEmpty()) throw PolicyException("mkdir: a path is required") }
            "touch" -> { if (flags.isNotEmpty()) throw PolicyException("touch: no flags allowed"); if (pos.isEmpty()) throw PolicyException("touch: a path is required") }
            "pwd" -> if (args.isNotEmpty()) throw PolicyException("pwd takes no arguments")
            "echo" -> {}
            "cp" -> { onlyFlags(exe, flags, setOf("-r", "-n", "-v")); if (pos.size < 2) throw PolicyException("cp: source and destination required") }
            "mv" -> { onlyFlags(exe, flags, setOf("-n", "-v")); if (pos.size < 2) throw PolicyException("mv: source and destination required") }
            "diff" -> { onlyFlags(exe, flags, setOf("-u", "-r", "-q")); if (pos.size != 2) throw PolicyException("diff: exactly two paths required") }
            "which" -> { if (flags.isNotEmpty() || pos.isEmpty()) throw PolicyException("which: names only"); pos.forEach { if (!WHICH_NAME.matches(it)) throw PolicyException("which: invalid name") } }
            "rm" -> {
                onlyFlags(exe, flags, setOf("-r", "-v"))
                if (pos.isEmpty()) throw PolicyException("rm: a path is required")
                for (p in pos) {
                    if (p == "." || p == "./" || p.isEmpty() || p.any { it in "*?[" }) throw PolicyException("rm: refusing path '$p'")
                    if (p.startsWith("/") && !strictlyInside(p, roots)) throw PolicyException("rm: path must be strictly inside an allowed folder")
                }
            }
            "find" -> {
                var i = 0
                if (args.isNotEmpty() && !args[0].startsWith("-")) i = 1
                while (i < args.size) {
                    val opt = args[i]; val v = args.getOrNull(i + 1) ?: throw PolicyException("find: option $opt needs a value")
                    when (opt) {
                        "-name" -> if (v.startsWith("-")) throw PolicyException("find: bad -name value")
                        "-type" -> if (v != "f" && v != "d") throw PolicyException("find: -type must be f or d")
                        "-maxdepth" -> if (!Regex("^\\d{1,2}$").matches(v)) throw PolicyException("find: bad -maxdepth")
                        else -> throw PolicyException("find: option not allowed: $opt")
                    }
                    i += 2
                }
            }
            "unzip" -> {
                var zips = 0; var i = 0
                while (i < args.size) {
                    val a = args[i]
                    if (a == "-d") { if (args.getOrNull(i + 1)?.startsWith("-") != false) throw PolicyException("unzip: -d needs a folder"); i += 2; continue }
                    if (a.startsWith("-")) { if (a !in setOf("-q", "-o", "-l")) throw PolicyException("unzip: flag not allowed: $a") }
                    else { if (!a.endsWith(".zip")) throw PolicyException("unzip: only .zip files"); zips++ }
                    i++
                }
                if (zips != 1) throw PolicyException("unzip: exactly one .zip file required")
            }
            "pkg" -> {
                val sub = args.firstOrNull() ?: throw PolicyException("pkg: subcommand required")
                when (sub) {
                    "list-installed" -> if (args.size != 1) throw PolicyException("pkg list-installed takes no arguments")
                    "search", "show" -> if (args.size != 2 || !PKG_NAME.matches(args[1])) throw PolicyException("pkg $sub: one valid package name required")
                    "install" -> {
                        if (!allowInstall) throw PolicyException("Installing packages is disabled in settings")
                        val names = args.drop(1).filter { it != "-y" }
                        if (args.drop(1).any { it.startsWith("-") && it != "-y" }) throw PolicyException("pkg install: only -y is allowed")
                        if (names.isEmpty() || names.size > 10 || names.any { !PKG_NAME.matches(it) }) throw PolicyException("pkg install: 1-10 valid package names required")
                        kind = Kind.INSTALL
                    }
                    else -> throw PolicyException("pkg: only list-installed, search, show, install are allowed")
                }
            }
            "pip" -> {
                val sub = args.firstOrNull() ?: throw PolicyException("pip: subcommand required")
                when (sub) {
                    "list" -> if (args.size != 1) throw PolicyException("pip list takes no arguments")
                    "show" -> if (args.size != 2 || !PIP_NAME.matches(args[1])) throw PolicyException("pip show: one valid package name required")
                    "install" -> {
                        if (!allowInstall) throw PolicyException("Installing packages is disabled in settings")
                        val names = args.drop(1)
                        if (names.isEmpty() || names.size > 10 || names.any { !PIP_NAME.matches(it) }) throw PolicyException("pip install: 1-10 valid package names required (no flags/URLs/files)")
                        kind = Kind.INSTALL
                    }
                    else -> throw PolicyException("pip: only list, show, install are allowed")
                }
            }
            "python3", "node" -> {
                val s = args.firstOrNull() ?: throw PolicyException("$exe: a script file is required (no -c/-e)")
                if (s.startsWith("-") || !(s.endsWith(".py") || s.endsWith(".js") || s.endsWith(".mjs")))
                    throw PolicyException("$exe: first argument must be a .py/.js script file")
                if (args.drop(1).any { it.startsWith("-") }) throw PolicyException("$exe: option flags not allowed")
            }
            "gradle", "gradlew" -> args.forEach {
                if (!(it in GRADLE_FLAGS || (!it.startsWith("-") && TASK.matches(it)))) throw PolicyException("gradle: argument not allowed: $it")
            }
        }
        val path = if (exe == "gradlew") workdir.trimEnd('/') + "/gradlew" else PREFIX + exe
        return Resolved(path, args, workdir, kind)
    }
}
