package app.qingjian.inputmethod.service.floating

import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.inputmethodservice.InputMethodService
import android.view.View
import app.qingjian.inputmethod.settings.FloatingKeyboard
import app.qingjian.inputmethod.settings.Settings
import app.qingjian.inputmethod.theme.Palette

/**
 * 悬浮键盘这一块：哪个应用该用它、建浮层、触摸区，以及拖动栏上的按钮。
 * 改设置都经 [Host.writeSettings]（不触发重建键盘），要换键盘时交给 [Host.rebuild]。
 */
class FloatingMode(private val context: Context, private val host: Host) : FloatingFrame.Listener {
    interface Host {
        /** 当前输入框所在应用的包名，没有输入框时是 null。 */
        val editorPackage: String?

        /** 写设置时不重建键盘。 */
        fun writeSettings(block: () -> Unit)

        /** 重建键盘并按需进出全屏编辑。 */
        fun rebuild()
    }

    /** 悬浮键盘开着时它浮着的那一层，与它给的应用（包名）；普通键盘时都是 null。 */
    private var frame: FloatingFrame? = null
    var packageName: String? = null
        private set
    private val touch = Rect()

    /** 现在的输入框该不该用悬浮键盘：返回它的应用包名，不该用是 null（见 [FloatingKeyboard.wanted]）。 */
    fun target(): String? = host.editorPackage?.takeIf { FloatingKeyboard.wanted(context, it) }

    val enabledHere: Boolean?
        get() = host.editorPackage?.let { FloatingKeyboard.wanted(context, it) }

    fun wrap(app: String?, settings: Settings, config: FloatingKeyboard?, content: View): View? {
        packageName = app
        if (app == null || config == null) {
            frame = null
            return null
        }
        return FloatingFrame(
            context, Palette.of(settings.theme, settings.appearance.dark(context)), content,
            config.placement(context, app), config.transparency, this,
        ).also { frame = it }
    }

    /**
     * 悬浮键盘铺满整屏但不顶起应用：内容区与可见区都从窗口最底下算起，只有键盘那一块收触摸，
     * 别处的点击透给应用。普通键盘时不动。
     */
    fun computeInsets(outInsets: InputMethodService.Insets, windowHeight: Int?) {
        val frame = frame ?: return
        val height = windowHeight ?: return
        outInsets.contentTopInsets = height
        outInsets.visibleTopInsets = height
        frame.touchableRect(touch)
        outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(touch)
    }

    /** 横屏打字的应用记下来，悬浮键盘设置页按它列出可勾的应用。 */
    fun rememberLandscapeApp(packageName: String?) {
        if (packageName == null || packageName == context.packageName) return
        if (context.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE) return
        host.writeSettings { FloatingKeyboard.remember(context, packageName) }
    }

    override fun toggle() = toggle(landscapeOnly = false)

    fun toggle(landscapeOnly: Boolean) {
        val app = host.editorPackage ?: return
        val on = enabledHere != true
        host.writeSettings {
            if (on) {
                FloatingKeyboard.remember(context, app)
                Settings.preferences(context).edit().putBoolean(FloatingKeyboard.KEY_ENABLED, true).apply()
            }
            FloatingKeyboard.setApp(context, app, on, landscapeOnly)
        }
        host.rebuild()
    }

    override fun place(position: FloatingKeyboard.Placement) {
        val app = packageName ?: return
        host.writeSettings { FloatingKeyboard.save(context, app, position) }
    }

    override fun cycleTransparency() {
        val steps = listOf(0, 20, 40, 60)
        val next = steps.firstOrNull { it > FloatingKeyboard.load(context).transparency } ?: steps.first()
        host.writeSettings {
            Settings.preferences(context).edit().putInt(FloatingKeyboard.KEY_TRANSPARENCY, next).apply()
        }
        frame?.setTransparency(next)
    }
}
