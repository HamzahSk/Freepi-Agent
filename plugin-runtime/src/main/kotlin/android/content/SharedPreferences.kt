package android.content

import java.io.File
import java.util.Properties

/** Desktop stand-in for android.content.SharedPreferences (properties file). */
interface SharedPreferences {
    fun getString(key: String, defValue: String?): String?
    fun getStringSet(key: String, defValues: Set<String>?): Set<String>?
    fun getInt(key: String, defValue: Int): Int
    fun getLong(key: String, defValue: Long): Long
    fun getFloat(key: String, defValue: Float): Float
    fun getBoolean(key: String, defValue: Boolean): Boolean
    fun contains(key: String): Boolean
    fun edit(): Editor

    interface Editor {
        fun putString(key: String, value: String?): Editor
        fun putStringSet(key: String, values: Set<String>?): Editor
        fun putInt(key: String, value: Int): Editor
        fun putLong(key: String, value: Long): Editor
        fun putFloat(key: String, value: Float): Editor
        fun putBoolean(key: String, value: Boolean): Editor
        fun remove(key: String): Editor
        fun clear(): Editor
        fun commit(): Boolean
        fun apply()
    }
}

internal class FileSharedPreferences(private val file: File) : SharedPreferences {
    private val props = Properties()

    init {
        if (file.isFile) file.inputStream().use { props.load(it) }
    }

    private fun save() {
        file.parentFile?.mkdirs()
        file.outputStream().use { props.store(it, "moviro-desktop") }
    }

    override fun getString(key: String, defValue: String?): String? = props.getProperty(key) ?: defValue
    override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? =
        props.getProperty(key)?.split('\n')?.toSet() ?: defValues
    override fun getInt(key: String, defValue: Int): Int = props.getProperty(key)?.toIntOrNull() ?: defValue
    override fun getLong(key: String, defValue: Long): Long = props.getProperty(key)?.toLongOrNull() ?: defValue
    override fun getFloat(key: String, defValue: Float): Float = props.getProperty(key)?.toFloatOrNull() ?: defValue
    override fun getBoolean(key: String, defValue: Boolean): Boolean =
        props.getProperty(key)?.toBooleanStrictOrNull() ?: defValue
    override fun contains(key: String): Boolean = props.containsKey(key)

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        override fun putString(key: String, value: String?) = apply {
            if (value == null) props.remove(key) else props.setProperty(key, value)
        }
        override fun putStringSet(key: String, values: Set<String>?) = apply {
            if (values == null) props.remove(key) else props.setProperty(key, values.joinToString("\n"))
        }
        override fun putInt(key: String, value: Int) = putString(key, value.toString())
        override fun putLong(key: String, value: Long) = putString(key, value.toString())
        override fun putFloat(key: String, value: Float) = putString(key, value.toString())
        override fun putBoolean(key: String, value: Boolean) = putString(key, value.toString())
        override fun remove(key: String) = apply { props.remove(key) }
        override fun clear() = apply { props.clear() }
        override fun commit(): Boolean { save(); return true }
        override fun apply() { save() }
    }
}
