//! 翻页只更换可见的三行。向会话提交的是整份建议列表的下标。

package app.qingjian.inputmethod.candidates.grid

internal class RepairPage private constructor(private val results: List<String>, val second: Boolean) {
    constructor(results: List<String>) : this(results, false)

    private val offset = if (second) SIZE else 0
    val rows = results.subList(offset, minOf(offset + SIZE, results.size))
    val hasMore get() = results.size > SIZE

    fun turn() = if (hasMore) RepairPage(results, !second) else this

    fun index(row: Int): Int? = if (row in rows.indices) offset + row else null

    companion object {
        const val SIZE = 3
    }
}
