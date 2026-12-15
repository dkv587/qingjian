package app.qingjian.inputmethod.settings.page

import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.settings.FloatingKeyboard

/**
 * 键盘 › 悬浮键盘：总开关、样子（透明度、大小、译词）与用它的应用。
 * 列出横屏输入过的应用和主动开启过悬浮的应用。
 */
class FloatingKeyboardActivity : PageActivity() {
    override val title = R.string.page_floating_keyboard

    override fun content(): List<View> {
        val config = FloatingKeyboard.load(this)
        return listOf(
            ui.intro(R.string.floating_keyboard_note),
            ui.group(
                null,
                ui.toggle(R.string.page_floating_keyboard, null, config.enabled) {
                    prefs.edit().putBoolean(FloatingKeyboard.KEY_ENABLED, it).apply()
                },
            ),
            ui.group(
                R.string.section_floating_look,
                ui.slider(
                    R.string.floating_transparency_title, null, 0, FloatingKeyboard.TRANSPARENCY_MAX, config.transparency, step = 10,
                    format = { "$it%" },
                ) { prefs.edit().putInt(FloatingKeyboard.KEY_TRANSPARENCY, it).apply() },
                ui.segmentedRow(R.string.floating_size_title, FloatingKeyboard.Size.entries.map { getString(it.label) }, config.size.ordinal) {
                    FloatingKeyboard.setSize(this, FloatingKeyboard.Size.entries[it])
                },
                ui.toggle(R.string.floating_glosses_title, null, config.glosses) {
                    prefs.edit().putBoolean(FloatingKeyboard.KEY_GLOSSES, it).apply()
                },
                footer = R.string.floating_look_note,
            ),
            ui.group(
                getString(R.string.section_floating_apps),
                appRows(config),
                getString(R.string.floating_apps_note),
            ),
        )
    }

    // 透明度、勾选在键盘上也能改（拖动栏、功能面板），回到这页重画
    override fun onRestart() {
        super.onRestart()
        rebuild()
    }

    private fun appRows(config: FloatingKeyboard): List<View> {
        val seen = FloatingKeyboard.seen(this, config.apps)
        if (seen.isEmpty()) return listOf(ui.row(getString(R.string.floating_apps_empty), null))
        return seen.map { app ->
            val note = if (app.packageName in config.landscapeOnly) getString(R.string.floating_legacy) else null
            ui.toggle(app.label, note, app.packageName in config.apps, null) {
                FloatingKeyboard.setApp(this, app.packageName, it)
                if (note != null) rebuild()
            }.apply {
                addView(appIcon(app), 0, LinearLayout.LayoutParams(ui.dp(ICON_DP), ui.dp(ICON_DP)).apply { marginStart = ui.dp(16) })
                getChildAt(1).setPadding(ui.dp(12), ui.dp(12), ui.dp(8), ui.dp(12))
            }
        }
    }

    /** 应用图标；取不到（应用卸了、查不到）就用名字的头一个字放在色块里。 */
    private fun appIcon(app: FloatingKeyboard.SeenApp): View {
        val icon = runCatching { packageManager.getApplicationIcon(app.packageName) }.getOrNull()
        if (icon != null) return ImageView(this).apply { setImageDrawable(icon) }
        return TextView(this).apply {
            text = app.label.take(1)
            gravity = Gravity.CENTER
            textSize = 13f
            setTextColor(0xFFFFFFFF.toInt())
            background = ui.rounded(ui.colors.tileMuted, ICON_DP * 0.25f)
        }
    }

    private companion object {
        const val ICON_DP = 32
    }
}
