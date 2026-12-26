package android.util

/** Desktop stand-in for android.util.Log: prints to stdout/stderr. */
object Log {
    const val VERBOSE = 2
    const val DEBUG = 3
    const val INFO = 4
    const val WARN = 5
    const val ERROR = 6

    @JvmStatic fun v(tag: String, msg: String): Int = print("V", tag, msg)
    @JvmStatic fun d(tag: String, msg: String): Int = print("D", tag, msg)
    @JvmStatic fun i(tag: String, msg: String): Int = print("I", tag, msg)
    @JvmStatic fun w(tag: String, msg: String): Int = print("W", tag, msg)
    @JvmStatic fun e(tag: String, msg: String): Int = print("E", tag, msg)
    @JvmStatic fun e(tag: String, msg: String, tr: Throwable?): Int {
        print("E", tag, msg)
        tr?.printStackTrace()
        return 0
    }
    @JvmStatic fun w(tag: String, msg: String, tr: Throwable?): Int {
        print("W", tag, msg)
        tr?.printStackTrace()
        return 0
    }

    private fun print(level: String, tag: String, msg: String): Int {
        println("$level/$tag: $msg")
        return 0
    }
}
