package dev.personal.nooklauncher.club

import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.books.BookStore
import dev.personal.nooklauncher.books.Theirs
import dev.personal.nooklauncher.books.annotations

/** Your annotations as others may see them. Private books, and those whose annotations you keep to yourself, are left out. */
fun BookStore.written(books: List<Book>): List<Theirs> =
    books.filter { !it.isPrivate && !reading(it.key).kept }.distinctBy { it.key }.map { annotations(it, reading(it.key), Club.id, Club.name) }
