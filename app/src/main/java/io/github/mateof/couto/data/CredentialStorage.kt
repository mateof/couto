package io.github.mateof.couto.data

import java.io.File

fun credentialStorage(directory: File, backupDirectory: File, isUnlocked: Boolean): Storage {
    check(isUnlocked) { "The storage is closed until the first unlock" }
    return Storage(directory, backupDirectory)
}
