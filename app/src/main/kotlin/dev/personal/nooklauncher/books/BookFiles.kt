package dev.personal.nooklauncher.books

import java.io.File

/** A name the storage accepts, without the ".epub". */
fun fileName(wanted: String, otherwise: String = "Book"): String =
    wanted.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+"), " ").replace(Regex("\\s+"), " ").trimStart('.', ' ').take(110).trim().ifEmpty { otherwise }

/** A file that doesn't exist yet, with a number behind the name if need be. */
fun freeFile(folder: File, name: String): File {
    var file = File(folder, "$name.epub")
    var n = 2
    while (file.exists()) file = File(folder, "$name (${n++}).epub")
    return file
}
