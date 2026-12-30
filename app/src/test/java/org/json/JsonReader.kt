package org.json

internal fun encodeJson(value: Any?): String = when (value) {
    null -> "null"
    is String -> value.flatMap { if (it == '"' || it == '\\') listOf('\\', it) else listOf(it) }.joinToString("", "\"", "\"")
    else -> value.toString()
}

internal class JsonReader(private val text: String) {
    private var position = 0

    fun readDocument(): Any? = readValue().also {
        skipSpaces()
        if (position != text.length) fail()
    }

    private fun readValue(): Any? {
        skipSpaces()
        return when (peek()) {
            '{' -> readObject()
            '[' -> readArray()
            '"' -> readText()
            else -> readLiteral()
        }
    }

    private fun readObject() = JSONObject().also { result ->
        readItems('{', '}') {
            val key = readText()
            skipSpaces()
            expect(':')
            result.entries[key] = readValue()
        }
    }

    private fun readArray() = JSONArray().also { result -> readItems('[', ']') { result.items.add(readValue()) } }

    private fun readItems(open: Char, close: Char, readItem: () -> Unit) {
        expect(open)
        skipSpaces()
        if (peek() == close) return expect(close)
        while (true) {
            skipSpaces()
            readItem()
            skipSpaces()
            if (peek() == close) return expect(close)
            expect(',')
        }
    }

    private fun readText(): String {
        expect('"')
        val result = StringBuilder()
        while (peek() != '"') {
            if (peek() == '\\') position++
            result.append(peek())
            position++
        }
        expect('"')
        return result.toString()
    }

    private fun readLiteral(): Any? {
        val literal = text.drop(position).takeWhile { it.isLetterOrDigit() || it == '-' }
        position += literal.length
        return when (literal) {
            "null" -> null
            "true" -> true
            "false" -> false
            else -> literal.toLongOrNull() ?: fail()
        }
    }

    private fun skipSpaces() {
        while (position < text.length && text[position].isWhitespace()) position++
    }

    private fun peek(): Char = text.getOrNull(position) ?: fail()

    private fun expect(char: Char) {
        if (peek() != char) fail()
        position++
    }

    private fun fail(): Nothing = throw JSONException("Unexpected text at $position")
}
