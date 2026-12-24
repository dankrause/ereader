package dev.personal.nooklauncher.system

import java.security.MessageDigest

fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

fun md5(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray()).hex()
