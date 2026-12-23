//! 候选的显示间距只用于排版。上屏、长按和学习始终使用原候选及其下标。

package app.qingjian.inputmethod.candidates

import android.text.TextPaint
import android.text.TextUtils

private const val GAP = '\u200A'

private fun alphanumeric(code: Int) =
    code in '0'.code..'9'.code || code in 'A'.code..'Z'.code || code in 'a'.code..'z'.code

internal fun String.hasLatinOrDigit() = any { alphanumeric(it.code) }

/** 已有空白和标点原样显示。按码点走，避免拆开扩展汉字、旗帜和键帽。 */
internal fun candidateLabel(text: String): String {
    if (text.length < 2 || !text.hasLatinOrDigit()) return text
    var out: StringBuilder? = null
    var i = 0
    var previous = 0
    var last = 0
    while (i < text.length) {
        val code = text.codePointAt(i)
        val next = i + Character.charCount(code)
        val keycap = text.getOrNull(next) == '\uFE0F' || text.getOrNull(next) == '\u20E3'
        val latin = alphanumeric(code) && !keycap
        if (latin && Character.isIdeographic(previous) ||
            alphanumeric(previous) && Character.isIdeographic(code)
        ) {
            if (out == null) out = StringBuilder(text.length + 4)
            out.append(text, last, i).append(GAP)
            last = i
        }
        previous = if (keycap) 0 else code
        i = next
    }
    return out?.append(text, last, text.length)?.toString() ?: text
}

/** 候选差异区用原文的 UTF-16 下标；跳过额外的排版间隙，保留原文自带的空白。 */
internal fun labelOffset(raw: String, label: String, offset: Int): Int {
    if (raw === label) return offset
    var to = 0
    for (i in 0 until offset) {
        if (label[to] == GAP && raw[i] != GAP) to++
        to++
    }
    return to
}

/** 超长型号、邮件和混排词保留结尾，普通中文仍从尾部省略。 */
internal fun fitCandidate(label: String, paint: TextPaint, room: Float): String {
    val mode = if (label.hasLatinOrDigit()) TextUtils.TruncateAt.MIDDLE else TextUtils.TruncateAt.END
    return TextUtils.ellipsize(label, paint, room.coerceAtLeast(1f), mode).toString()
}
