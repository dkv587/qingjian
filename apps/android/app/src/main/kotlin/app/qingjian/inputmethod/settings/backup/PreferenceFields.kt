//! 个人备份的设置白名单。序列化和恢复只操作同一组键。

package app.qingjian.inputmethod.settings.backup

import android.content.SharedPreferences
import java.io.DataInputStream
import java.io.DataOutputStream

internal class PreferenceFields(
    private val flags: Set<String>,
    private val numbers: Set<String>,
    private val strings: Set<String>,
    private val sets: Set<String> = emptySet(),
) {
    private val keys = flags + numbers + strings + sets

    fun contains(values: Map<String, *>) = values.keys.any { it in keys }

    fun write(out: DataOutputStream, values: Map<String, *>) {
        val saved = values.filterKeys { it in keys }
        out.writeInt(saved.size)
        saved.forEach { (k, value) ->
            out.writeUTF(k)
            when (k) {
                in flags -> out.writeBoolean(value as Boolean)
                in numbers -> out.writeInt(value as Int)
                in strings -> out.writeUTF(value as String)
                in sets -> {
                    val items = value as Set<*>
                    require(items.size <= 256)
                    out.writeInt(items.size)
                    items.forEach { out.writeUTF(it as String) }
                }
            }
        }
    }

    fun read(input: DataInputStream): Map<String, Any> = buildMap {
        repeat(input.readInt().also { require(it in 0..this@PreferenceFields.keys.size) }) {
            val key = input.readUTF()
            require(!containsKey(key))
            val value: Any = when (key) {
                in flags -> input.readUnsignedByte().also { require(it <= 1) } == 1
                in numbers -> input.readInt().also { require(it in 0..10000) }
                in strings -> input.readUTF().also { require(it.length <= 4096) }
                in sets -> List(input.readInt().also { require(it in 0..256) }) {
                    input.readUTF().also { require(it.length <= 512) }
                }.toSet()
                else -> error("Unknown setting")
            }
            put(key, value)
        }
    }

    fun apply(prefs: SharedPreferences, values: Map<String, *>) {
        val editor = prefs.edit()
        for (key in keys) {
            when (val value = values[key]) {
                null -> editor.remove(key)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is String -> editor.putString(key, value)
                is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
            }
        }
        check(editor.commit())
    }
}
