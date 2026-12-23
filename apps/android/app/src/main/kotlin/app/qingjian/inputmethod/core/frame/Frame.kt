package app.qingjian.inputmethod.core.frame

import org.json.JSONArray
import org.json.JSONObject

/** 一次操作之后要做的事：先上屏 [commit]，再按 [preedit] / [candidates] 重画；[notice] 是一句话提示。 */
data class Frame(
    val commit: String,
    /** 上屏前先删掉光标前几个字符（选算式结果时把算式换掉）。 */
    val replace: Int,
    val preedit: String,
    val notice: String,
    /** 九宫格的拼音列，最可能的在前；全键盘下为空。 */
    val pinyinChoices: List<String>,
    val candidates: List<Candidate>,
    /** 组句处在算式（`v1+2`）或码点里：数字与运算符进缓冲区，换数字键盘不顶首选。 */
    val expression: Boolean,
    /** 这段组句在单字模式：候选只有单字，展开面板的「单字」标签亮着。 */
    val singleChars: Boolean = false,
    /** 拼音已经全部定音，退格会先撤销末音。 */
    val fullyPinned: Boolean = false,
    /** 拼音前面选好、还可撤回的词占几个 Unicode 码点。定音只选了读音，不算选词。 */
    val heldCodePoints: Int = 0,
    val retryKeys: String = "",
) {
    val heldText: String
        get() = preedit.substring(0, preedit.offsetByCodePoints(0, heldCodePoints))

    companion object {
        val EMPTY = Frame("", 0, "", "", emptyList(), emptyList(), false)

        fun parse(json: String?): Frame {
            if (json == null) return EMPTY
            val root = JSONObject(json)
            val candidates = root.getJSONArray("candidates").mapObjects { item ->
                Candidate(
                    text = item.getString("text"),
                    senses = item.getJSONArray("senses").mapObjects { sense ->
                        Sense(
                            pos = sense.optStringOrNull("pos"),
                            text = sense.getString("text"),
                            reading = sense.optStringOrNull("reading"),
                            fresh = sense.optBoolean("fresh"),
                        )
                    },
                    forgettable = item.optBoolean("forgettable"),
                    cloud = item.optBoolean("cloud"),
                    contact = item.optBoolean("contact"),
                    undo = item.optBoolean("undo"),
                    priority = if (item.has("priority")) item.getInt("priority") else null,
                    followUp = item.optBoolean("follow_up"),
                    contactDetail = item.optBoolean("contact_detail"),
                )
            }
            val choices = root.getJSONArray("pinyin_choices")
            val pinned = root.optJSONArray("preedit_pinned")
            val preedit = root.getString("preedit")
            val end = preedit.codePointCount(0, preedit.length)
            return Frame(
                root.getString("commit"), root.optInt("replace"), preedit, root.getString("notice"),
                List(choices.length(), choices::getString), candidates, root.optBoolean("expression"),
                root.optBoolean("single_chars"),
                pinned != null && pinned.optInt(0) < end && pinned.optInt(1) == end && root.optInt("preedit_cursor") == end,
                retryKeys = root.optString("retry_keys"),
                heldCodePoints = (pinned?.optInt(0) ?: 0).coerceIn(0, end),
            )
        }

        // 每次按键都要解析一帧，直接生成最终列表，没有译文的候选共用空列表。
        private inline fun <T> JSONArray.mapObjects(transform: (JSONObject) -> T): List<T> =
            if (length() == 0) emptyList() else List(length()) { transform(getJSONObject(it)) }

        private fun JSONObject.optStringOrNull(name: String): String? =
            if (isNull(name)) null else getString(name)
    }
}
