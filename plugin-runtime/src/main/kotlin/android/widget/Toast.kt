package android.widget

import android.content.Context

/** Desktop stand-in for android.widget.Toast: prints instead of showing UI. */
class Toast private constructor(private val text: String) {
    fun show() { println("[toast] $text") }
    fun setText(s: CharSequence?) {}
    fun cancel() {}

    companion object {
        const val LENGTH_SHORT = 0
        const val LENGTH_LONG = 1

        @JvmStatic
        fun makeText(context: Context?, text: CharSequence?, duration: Int): Toast =
            Toast(text?.toString() ?: "")
    }
}
