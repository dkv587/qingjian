//! 在内存中只保留本次提示，点过或关闭的复制在有效期内不再出现。

package app.qingjian.inputmethod.verification

object Inbox {
    private var entry: Suggestion? = null
    private val consumed = linkedMapOf<Long, Long>()
    var onChanged: (() -> Unit)? = null

    fun offer(item: Suggestion?, now: Long = System.currentTimeMillis()) {
        consumed.entries.removeAll { it.value <= now }
        if (item == null || item.timestamp <= 0 || item.timestamp > now || item.expiresAt <= now ||
            consumed.containsKey(item.timestamp)) {
            clear()
            return
        }
        if (entry == item) return
        entry = item
        onChanged?.invoke()
    }

    fun current(now: Long = System.currentTimeMillis()): Suggestion? {
        if (entry?.let { it.expiresAt <= now } == true) entry = null
        return entry
    }

    fun consume(item: Suggestion) {
        if (entry !== item) return
        consumed[item.timestamp] = item.expiresAt
        while (consumed.size > 128) consumed.remove(consumed.keys.first())
        clear()
    }

    fun clear() {
        if (entry == null) return
        entry = null
        onChanged?.invoke()
    }
}
