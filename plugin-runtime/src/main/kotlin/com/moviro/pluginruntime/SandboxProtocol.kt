package com.moviro.pluginruntime

import org.json.JSONObject
import java.io.BufferedReader

/**
 * Wire protocol between the desktop host and one extension worker JVM:
 * newline-delimited JSON over the worker's stdin/stdout. Stdout carries
 * ONLY protocol lines; everything else (extension prints, logs, stack
 * traces) is redirected to the worker's stderr log file.
 *
 * Request:  {"id":1,"op":"search","params":{"provider":"...","query":"..."}}
 * Response: {"id":1,"ok":true,"result":{...}}
 *           {"id":1,"ok":false,"error":{"message":"...","type":"..."}}
 *
 * One request is in flight per worker at a time (host-side mutex), ids are
 * monotonic per worker, and a response whose id does not match the request
 * is a protocol violation that kills the worker.
 */
internal object SandboxProtocol {
    /** Hard cap for one protocol line, in chars (~16 MiB of UTF-16 text). */
    const val MAX_LINE_CHARS: Int = 16 * 1024 * 1024

    const val OP_LOAD = "load"
    const val OP_MAIN_PAGE = "mainPage"
    const val OP_SEARCH = "search"
    const val OP_LOAD_DETAIL = "loadDetail"
    const val OP_LOAD_LINKS = "loadLinks"
    const val OP_OPEN_SETTINGS = "openSettings"
    const val OP_SET_CLEARANCE = "setClearance"
    const val OP_PING = "ping"
    const val OP_SHUTDOWN = "shutdown"

    data class Request(val id: Long, val op: String, val params: JSONObject)

    data class Response(
        val id: Long,
        val ok: Boolean,
        val result: JSONObject?,
        val errorMessage: String?,
        val errorType: String?,
    )

    fun encodeRequest(id: Long, op: String, params: JSONObject): String {
        require(id >= 0) { "request id must be >= 0" }
        require(op.isNotBlank()) { "op must not be blank" }
        return JSONObject()
            .put("id", id)
            .put("op", op)
            .put("params", params)
            .toString()
    }

    fun decodeRequest(line: String): Request {
        val json = parseLine(line)
        val id = json.optLong("id", -1)
        require(id >= 0) { "request missing valid id" }
        val op = json.optString("op")
        require(op.isNotBlank()) { "request missing op" }
        return Request(id, op, json.optJSONObject("params") ?: JSONObject())
    }

    fun encodeOk(id: Long, result: JSONObject): String = JSONObject()
        .put("id", id)
        .put("ok", true)
        .put("result", result)
        .toString()

    fun encodeError(id: Long, message: String, type: String?): String = JSONObject()
        .put("id", id)
        .put("ok", false)
        .put(
            "error",
            JSONObject()
                .put("message", message.take(4_000))
                .putNullable("type", type),
        )
        .toString()

    fun decodeResponse(line: String): Response {
        val json = parseLine(line)
        val id = json.optLong("id", -1)
        require(id >= 0) { "response missing valid id" }
        require(json.has("ok")) { "response missing ok flag" }
        val ok = json.optBoolean("ok")
        val error = json.optJSONObject("error")
        return Response(
            id = id,
            ok = ok,
            result = if (ok) json.optJSONObject("result") ?: JSONObject() else null,
            errorMessage = if (ok) null else error?.optStringOrNull("message")
                ?: "Worker returned an error without a message",
            errorType = if (ok) null else error?.optStringOrNull("type"),
        )
    }

    private fun parseLine(line: String): JSONObject {
        require(line.length <= MAX_LINE_CHARS) {
            "protocol line too large: ${line.length} chars (max $MAX_LINE_CHARS)"
        }
        require(line.isNotBlank()) { "empty protocol line" }
        return try {
            JSONObject(line)
        } catch (e: Exception) {
            throw IllegalArgumentException("invalid protocol JSON: ${e.message}", e)
        }
    }
}

/** Thrown when a peer sends a line longer than the protocol cap. */
internal class SandboxLineTooLongException(maxChars: Int) :
    Exception("protocol line exceeded $maxChars chars")

/**
 * Buffered line reader that enforces a maximum line length while reading,
 * so a worker spewing an unbounded line cannot exhaust host memory before
 * the cap is noticed (plain BufferedReader.readLine has no cap).
 * Returns null on EOF; a final unterminated line is returned once.
 */
internal class SandboxLineReader(
    private val reader: BufferedReader,
    private val maxChars: Int = SandboxProtocol.MAX_LINE_CHARS,
) {
    private var leftover: String = ""
    private var eof: Boolean = false
    private val chunk = CharArray(8_192)

    fun readLine(): String? {
        val current = StringBuilder()
        while (true) {
            if (leftover.isNotEmpty()) {
                val newline = leftover.indexOf('\n')
                if (newline >= 0) {
                    current.append(leftover, 0, newline)
                    leftover = leftover.substring(newline + 1)
                    return finish(current)
                }
                current.append(leftover)
                leftover = ""
                checkLength(current)
            }
            if (eof) {
                return if (current.isEmpty()) null else finish(current)
            }
            val read = reader.read(chunk)
            if (read < 0) {
                eof = true
            } else if (read > 0) {
                leftover = String(chunk, 0, read)
            }
        }
    }

    private fun checkLength(current: StringBuilder) {
        if (current.length > maxChars) throw SandboxLineTooLongException(maxChars)
    }

    private fun finish(current: StringBuilder): String {
        checkLength(current)
        var line = current.toString()
        if (line.endsWith('\r')) line = line.dropLast(1)
        return line
    }
}
