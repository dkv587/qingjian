//! 九键整句页的首选与换字区。长句沿水平方向滑动，绘制和点击使用同一字符间距。
package app.qingjian.inputmethod.candidates.grid

import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.panel.base.Ink
import app.qingjian.inputmethod.panel.base.ScrollState

internal class SentenceEditor(
    private val context: Context,
    private val ink: Ink,
    private val scale: Float,
    private val scroll: ScrollState,
    private val edit: SentenceEdit,
) {
    private val palette = ink.palette
    private val radius = palette.keyRadius ?: 8f
    private val accent = if (palette.dark) palette.cloud else palette.brand
    private val cell = RectF()
    private val preview = RectF()
    private val choices = RectF()
    private val cancel = RectF()
    private val insert = RectF()
    private var step = 0f
    private val start get() = preview.left + ((preview.width() - step * edit.size) / 2).coerceAtLeast(0f) - scroll.offset
    val active get() = edit.active
    val listTop get() = preview.bottom + ink.dp(5f)

    fun layout(area: RectF) {
        preview.set(area)
        preview.bottom = area.top + (area.height() - ink.dp(5f)) * 0.27f
        step = (preview.width() / edit.size).coerceIn(ink.dp(29f), ink.dp(36f))
        scroll.max = step * edit.size - preview.width()
        val row = (area.bottom - listTop) / 3
        choices.set(area.left, listTop, area.right, area.bottom - row)
        cancel.set(area.left, choices.bottom + ink.dp(3f), area.centerX() - ink.dp(3f), area.bottom)
        insert.set(area.centerX() + ink.dp(3f), cancel.top, area.right, area.bottom)
    }

    fun contains(x: Float, y: Float) = preview.contains(x, y)

    fun draw(canvas: Canvas) {
        ink.round(canvas, preview, radius, palette.surface)
        canvas.save()
        canvas.clipRect(preview)
        val sp = minOf(19f * scale, step / ink.density * 0.8f, preview.height() / ink.density * 0.66f)
        for (i in 0 until edit.size) {
            val left = start + i * step
            val active = edit.position == i
            if (active || edit.changedAt(i)) {
                cell.set(left, preview.top, left + step, preview.bottom)
                cell.inset(ink.dp(1f), ink.dp(2f))
                ink.round(canvas, cell, radius, if (active) palette.brand else palette.functionalKey)
            }
            ink.text(canvas, edit.character(edit.preview, i), sp, if (active) palette.onBrand else accent,
                left + step / 2, preview.centerY())
        }
        canvas.restore()
        if (!edit.active) return
        ink.round(canvas, choices, radius, palette.surface)
        val hint = if (edit.choices.isEmpty()) R.string.grid_edit_empty else R.string.grid_edit_select
        val cy = choices.top + choices.height() * if (edit.choices.isEmpty()) 0.5f else 0.21f
        ink.text(canvas, context.getString(hint), minOf(12f, choices.height() / ink.density * 0.24f),
            palette.gloss, choices.centerX(), cy, maxWidth = choices.width())
        for ((i, word) in edit.choices.withIndex()) {
            val width = choices.width() / edit.choices.size
            val x = choices.left + i * width
            cell.set(x, choices.top + choices.height() * 0.36f, x + width, choices.bottom)
            cell.inset(ink.dp(3f), ink.dp(2f))
            val chosen = i == edit.selected
            if (chosen) ink.round(canvas, cell, radius, palette.brand)
            ink.text(canvas, edit.character(word, edit.position), minOf(21f * scale, cell.height() / ink.density * 0.76f),
                if (chosen) palette.onBrand else palette.text, cell.centerX(), cell.centerY())
        }
        val enabled = edit.changed
        ink.round(canvas, cancel, radius, palette.surface)
        ink.round(canvas, insert, radius, if (enabled) palette.brand else palette.functionalKey)
        val label = minOf(15f, insert.height() / ink.density * 0.62f)
        ink.text(canvas, context.getString(R.string.grid_edit_cancel), label, palette.text, cancel.centerX(), cancel.centerY())
        ink.text(canvas, context.getString(R.string.grid_edit_insert), label,
            if (enabled) palette.onBrand else palette.gloss, insert.centerX(), insert.centerY())
    }

    private fun reveal(pos: Int) {
        if (pos !in 0 until edit.size) return
        val left = start + pos * step
        scroll.drag(minOf(0f, left - preview.left) + maxOf(0f, left + step - preview.right))
    }

    fun tap(x: Float, y: Float, commit: (Int, IntArray) -> Unit): Boolean {
        when {
            contains(x, y) -> {
                val pos = kotlin.math.floor((x - start) / step).toInt()
                edit.focus(pos)
                reveal(pos)
            }
            !edit.active -> return y < listTop
            cancel.contains(x, y) -> edit.cancel()
            insert.contains(x, y) && edit.changed -> commit(-1, edit.indices())
            choices.contains(x, y) && y >= choices.top + choices.height() * 0.36f -> {
                edit.pick(((x - choices.left) * edit.choices.size / choices.width()).toInt())
                reveal(edit.position)
            }
        }
        return true
    }
}
