package app.qingjian.inputmethod.settings

import android.content.Context
import android.content.res.Configuration
import app.qingjian.inputmethod.R

/** 悬浮键盘沿用游戏键盘的外观设置，横屏快捷键沿用只在横屏生效的应用名单。 */
data class FloatingKeyboard(
    val enabled: Boolean,
    val transparency: Int,
    val size: Size,
    val glosses: Boolean,
    val apps: Set<String>,
    val landscapeOnly: Set<String>,
) {
    enum class Size(val label: Int, val widthDp: Float) {
        SMALL(R.string.floating_size_small, 254f),
        MEDIUM(R.string.floating_size_medium, 294f),
        LARGE(R.string.floating_size_large, 340f),
    }

    data class SeenApp(val packageName: String, val label: String)

    data class Placement(val x: Float, val y: Float, val widthDp: Float)

    fun applies(app: String, landscape: Boolean) =
        enabled && app in apps && (landscape || app !in landscapeOnly)

    fun placement(context: Context, app: String): Placement {
        val prefs = Settings.preferences(context)
        val landscape = landscape(context)
        val coords = prefs.getString(key(app, landscape), null)
            ?: if (landscape) prefs.getString("game_position:$app", null) else null
        val parts = coords?.split(',').orEmpty()
        fun value(at: Int) = parts.getOrNull(at)?.toFloatOrNull()?.takeIf { it.isFinite() }
        return Placement(
            value(0)?.coerceIn(0f, 1f) ?: 0.94f,
            value(1)?.coerceIn(0f, 1f) ?: if (landscape) 0.5f else 0.8f,
            value(2)?.takeIf { it > 0f } ?: size.widthDp,
        )
    }

    companion object {
        const val KEY_ENABLED = "game_keyboard"
        const val KEY_TRANSPARENCY = "game_transparency"
        const val KEY_GLOSSES = "game_glosses"
        private const val KEY_SIZE = "game_size"
        private const val LANDSCAPE_APPS = "game_apps"
        private const val KEY_APPS = "floating_apps"
        private const val KEY_SEEN = "game_seen"
        private const val PREFIX = "floating_position:"
        const val TRANSPARENCY_MAX = 70
        const val HEIGHT_PERCENT = 86
        private const val SEEN_LIMIT = 60

        fun load(context: Context): FloatingKeyboard {
            val prefs = Settings.preferences(context)
            val wide = prefs.getStringSet(LANDSCAPE_APPS, null).orEmpty()
            return FloatingKeyboard(
                enabled = prefs.getBoolean(KEY_ENABLED, true),
                transparency = prefs.getInt(KEY_TRANSPARENCY, 0).coerceIn(0, TRANSPARENCY_MAX),
                size = Size.entries.firstOrNull { it.name == prefs.getString(KEY_SIZE, null) } ?: Size.MEDIUM,
                glosses = prefs.getBoolean(KEY_GLOSSES, false),
                apps = prefs.getStringSet(KEY_APPS, null).orEmpty() + wide,
                landscapeOnly = wide,
            )
        }

        private fun landscape(context: Context) =
            context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

        fun wanted(context: Context, app: String) = load(context).applies(app, landscape(context))

        fun setApp(context: Context, app: String, on: Boolean, landscapeOnly: Boolean = false) {
            val prefs = Settings.preferences(context)
            val apps = prefs.getStringSet(KEY_APPS, null).orEmpty()
            val wide = prefs.getStringSet(LANDSCAPE_APPS, null).orEmpty()
            prefs.edit()
                .putStringSet(LANDSCAPE_APPS, if (on && landscapeOnly) wide + app else wide - app)
                .putStringSet(KEY_APPS, if (on && !landscapeOnly) apps + app else apps - app)
                .apply()
        }

        private fun key(app: String, landscape: Boolean) = "$PREFIX$landscape:$app"

        fun save(context: Context, app: String, position: Placement) {
            Settings.preferences(context).edit().putString(
                key(app, landscape(context)), "${position.x},${position.y},${position.widthDp}",
            ).apply()
        }

        /** 更换预设时只清除自定义宽度，保留每个方向的位置。 */
        fun setSize(context: Context, size: Size) {
            val prefs = Settings.preferences(context)
            val editor = prefs.edit().putString(KEY_SIZE, size.name)
            for (key in prefs.all.keys.filter { it.startsWith(PREFIX) }) {
                val parts = prefs.getString(key, null)?.split(',') ?: continue
                if (parts.size >= 3) editor.putString(key, parts.take(2).joinToString(","))
            }
            editor.apply()
        }

        /** 只登记横屏输入过或用户明确选择的应用，仍在启用的条目即使超过最近记录上限也能关闭。 */
        fun seen(context: Context, active: Set<String> = emptySet()): List<SeenApp> {
            val recent = Settings.preferences(context).getString(KEY_SEEN, null).orEmpty().lines()
                .mapNotNull { line -> line.split('\t').takeIf { it.size == 2 }?.let { SeenApp(it[0], it[1]) } }
                .reversed()
            return recent + (active - recent.map { it.packageName }.toSet()).map { SeenApp(it, it) }
        }

        fun remember(context: Context, app: String) {
            val list = seen(context)
            if (list.any { it.packageName == app }) return
            val label = runCatching {
                val manager = context.packageManager
                manager.getApplicationLabel(manager.getApplicationInfo(app, 0)).toString()
            }.getOrDefault(app)
            val kept = list.asReversed().takeLast(SEEN_LIMIT - 1) + SeenApp(app, label)
            Settings.preferences(context).edit()
                .putString(KEY_SEEN, kept.joinToString("\n") { "${it.packageName}\t${it.label.replace('\t', ' ').replace('\n', ' ')}" })
                .apply()
        }
    }
}
