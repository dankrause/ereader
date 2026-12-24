package dev.personal.nooklauncher.system

private val ALIASES = listOf("/sdcard", "/mnt/sdcard", "/storage/sdcard0", "/storage/emulated/legacy")

/** The storage can be reached through several mount points. This is the same path for the same file. */
fun storagePath(path: String): String {
    val alias = ALIASES.firstOrNull { path.startsWith("$it/") } ?: return path
    return "/storage/emulated/0" + path.removePrefix(alias)
}
