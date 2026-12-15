package app.qingjian.inputmethod.core.strip

import org.json.JSONObject

/** 主题排好的候选正文。不含图标和译文，坐标和字号均为位图像素。 */
class StripWord(data: JSONObject) {
    val index = data.getInt("index")
    val x = data.getDouble("x").toFloat()
    val y = data.getDouble("y").toFloat()
    val width = data.getDouble("width").toFloat()
    val size = data.getDouble("size").toFloat()
    val color = data.getLong("color").toInt()
    val diffColor = data.getLong("diff_color").toInt()
    val diff = data.optJSONArray("diff")?.let { ranges ->
        List(ranges.length()) { i ->
            val pair = ranges.getJSONArray(i)
            pair.getInt(0) until pair.getInt(1)
        }
    }.orEmpty()
}
