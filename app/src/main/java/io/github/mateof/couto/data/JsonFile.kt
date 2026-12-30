package io.github.mateof.couto.data

import android.content.Context
import android.util.AtomicFile
import java.io.File
import org.json.JSONObject

class JsonFile(context: Context, name: String) {
    private val file = AtomicFile(File(context.filesDir, name))

    @Synchronized
    fun read(): JSONObject? =
        if (file.baseFile.exists()) JSONObject(file.readFully().decodeToString()) else null

    @Synchronized
    fun write(content: JSONObject) {
        val stream = file.startWrite()
        try {
            stream.write(content.toString().encodeToByteArray())
            file.finishWrite(stream)
        } catch (error: java.io.IOException) {
            file.failWrite(stream)
            throw error
        }
    }

    @Synchronized
    fun delete() = file.delete()
}
