package dev.personal.nooklauncher.system

import java.security.MessageDigest

fun md5(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
