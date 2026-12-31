package io.github.mateof.couto.update

import java.io.File
import java.security.MessageDigest

fun sha256(content: ByteArray): String = digest { update(content) }

fun sha256(file: File): String = digest { file.forEachBlock { block, count -> update(block, 0, count) } }

private fun digest(read: MessageDigest.() -> Unit): String =
    MessageDigest.getInstance("SHA-256").apply(read).digest().joinToString("") { "%02x".format(it) }
