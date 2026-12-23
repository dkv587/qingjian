//! 面板按已收到的音频帧计时，校对通知仅显示改动附近的一小段。

package app.qingjian.inputmethod.voice

internal object VoiceFeedback {
    fun duration(seconds: Long): String =
        (seconds / 60).toString().padStart(2, '0') + ":" + (seconds % 60).toString().padStart(2, '0')

    /** 相隔很远的多处改动不拼成假词，交由通用的撤销提示处理。 */
    fun change(original: String, corrected: String): String? {
        val first = original.commonPrefixWith(corrected).length
        if (first == original.length && first == corrected.length) return null
        val last = original.substring(first).commonSuffixWith(corrected.substring(first)).length
        val a = original.length - last
        val b = corrected.length - last
        // 单字改动带一个相邻的汉字，补字或删字也能显示出两边的写法。
        var from = first
        var tail = 0
        if (minOf(a, b) - first <= 1) {
            if (first > 0 && Character.isIdeographic(original[first - 1].code)) from--
            if (last > 0 && Character.isIdeographic(original[a].code)) tail++
        }
        val before = original.substring(from, a + tail)
        val after = corrected.substring(from, b + tail)
        if (listOf(before, after).any { it.length !in 1..6 || !it.all { c -> Character.isIdeographic(c.code) } }) return null
        return "$before → $after"
    }
}
