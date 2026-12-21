//! 按位置分组的换字预览和原有整句列表分开传递，列表下标只对当前查询有效。
package app.qingjian.inputmethod.core.frame

import org.json.JSONArray

class RepairResults(val rows: List<String>, val first: String, val changes: List<List<String>>) {
    companion object {
        fun parse(json: String): RepairResults {
            fun strings(array: JSONArray) = List(array.length()) { array.getString(it) }
            val result = JSONArray(json)
            val preview = result.optJSONArray(1)
            val changes = preview?.getJSONArray(1)
            return RepairResults(
                strings(result.getJSONArray(0)),
                preview?.getString(0).orEmpty(),
                if (changes == null) emptyList() else List(changes.length()) { strings(changes.getJSONArray(it)) },
            )
        }
    }
}
