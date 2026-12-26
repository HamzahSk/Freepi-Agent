package android.util

/** Desktop stand-in for android.util.Base64 backed by java.util.Base64. */
object Base64 {
    const val DEFAULT = 0
    const val NO_PADDING = 1
    const val NO_WRAP = 2
    const val CRLF = 4
    const val URL_SAFE = 8
    const val NO_CLOSE = 16

    @JvmStatic
    fun encodeToString(input: ByteArray, flags: Int): String =
        if (flags and URL_SAFE != 0) java.util.Base64.getUrlEncoder().encodeToString(input)
        else java.util.Base64.getEncoder().encodeToString(input)

    @JvmStatic
    fun encode(input: ByteArray, flags: Int): ByteArray = encodeToString(input, flags).toByteArray()

    @JvmStatic
    fun decode(input: String, flags: Int): ByteArray =
        if (flags and URL_SAFE != 0) java.util.Base64.getUrlDecoder().decode(input)
        else java.util.Base64.getMimeDecoder().decode(input)

    @JvmStatic
    fun decode(input: ByteArray, flags: Int): ByteArray = decode(String(input), flags)
}
