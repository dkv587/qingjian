package app.qingjian.inputmethod.voice

import android.content.Context
import android.view.inputmethod.InputConnection
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.core.Engine
import app.qingjian.inputmethod.panel.VoicePanel

/**
 * 语音输入的唯一入口：长按空格、工具栏话筒、全面屏底栏的语音键都走 [start]。
 * 挑识别方式、查录音权限、开关语音面板；听出来的字边说边以编辑中的文字放进输入框，说完经 Core 落定。
 * 识别本身在 [VoiceRecognizer] 的实现里。
 */
class VoiceInput(private val context: Context, private val engine: Engine, private val host: Host) :
    VoiceRecognizer.Listener, VoicePanel.Actions {
    interface Host {
        /** 盖上语音面板，点它的各块接回 [actions]；键盘没建起来时为 null。 */
        fun openVoicePanel(actions: VoicePanel.Actions): VoicePanel?

        fun closeVoicePanel()

        /** 开始说话前：组句落下，识别出的字接在后面。 */
        fun prepareVoice()

        val keyboardVisible: Boolean

        val allowVoiceCorrection: Boolean

        val connection: InputConnection?

        /** 说话途中听出来的字：放进输入框、处在编辑中；空串撤掉。 */
        fun composeVoice(text: String) {
            val current = connection ?: return
            current.setComposingText(text, 1)
            if (text.isEmpty()) current.finishComposingText()
        }

        /** 最终结果上屏（经 Core），替换掉编辑中的那段。 */
        fun commitVoice(text: String, original: String?)

        /** 执行输入框的回车动作（发送、搜索）；没有动作时什么都不做。 */
        fun performVoiceAction()

        fun hideKeyboard()

        fun toast(message: String)

        /** 还没选识别服务：提示去「语音识别」页配。 */
        fun voiceNeedsSetup()
    }

    /** 最终结果上屏之后还要做的事。 */
    private enum class After { NOTHING, ACTION, HIDE }

    private var recognizer: VoiceRecognizer? = null
    private var panel: VoicePanel? = null
    private var after = After.NOTHING
    private var preview = ""

    val active: Boolean get() = recognizer != null

    fun startFromButton() { start(holding = false) }

    /** 开始说话；[holding] 是按着空格说。返回开没开起来：不能用、要先申请权限都是 false。 */
    fun start(holding: Boolean): Boolean {
        if (active) return true
        // 只走明确选择的服务。离线失败或切换配置时绝不回退到云端。
        val route = VoiceConfig.route(context)
        val picked = when (route) {
            VoiceRoute.LOCAL -> OfflineRecognizer(context, host.allowVoiceCorrection)
            VoiceRoute.CLOUD -> EngineRecognizer(context, engine)
            VoiceRoute.PAUSED -> {
                host.toast(context.getString(R.string.voice_cloud_paused))
                return false
            }
            VoiceRoute.OFF -> UnavailableRecognizer
        }
        if (!picked.available) {
            host.voiceNeedsSetup()
            return false
        }
        if (picked.needsMicrophone && !MicrophonePermissionActivity.granted(context)) {
            // 权限窗口可能使键盘隐藏。只在原输入框仍可见时继续，否则等待用户再次发起。
            val connection = host.connection
            MicrophonePermissionActivity.request(context) { granted ->
                when {
                    !granted -> host.toast(context.getString(R.string.voice_no_permission))
                    VoiceConfig.route(context) != route -> return@request
                    connection == null || host.connection !== connection || !host.keyboardVisible ->
                        host.toast(context.getString(R.string.voice_permission_ready))
                    else -> start(holding = false)
                }
            }
            return false
        }
        host.prepareVoice()
        // 权限、路由与长按均已确认。首帧回调在主线程排队，可与面板创建并行。
        picked.start(this)
        val panel = host.openVoicePanel(this) ?: run {
            picked.cancel()
            return false
        }
        panel.offline = route == VoiceRoute.LOCAL
        panel.holding = holding
        this.panel = panel
        after = After.NOTHING
        recognizer = picked
        return true
    }

    /** 手指在面板里的位置，包含松手的最后一帧。 */
    fun drag(x: Float, y: Float) {
        panel?.takeIf { it.holding }?.track(x, y)
    }

    /** 按着空格的手指抬起：松在「撤回」上撤回，松在右边那块上上屏并执行回车动作，别处只是说完。[cancel] 是手指被系统收走。 */
    fun release(cancel: Boolean) {
        val panel = panel?.takeIf { it.holding } ?: return
        panel.holding = false
        when {
            cancel || panel.target == VoicePanel.Target.CANCEL -> onCancel()
            else -> onFinish(act = panel.target == VoicePanel.Target.ACTION, hide = false)
        }
    }

    override fun onFinish(act: Boolean, hide: Boolean) {
        val recognizer = recognizer ?: return
        after = when {
            act -> After.ACTION
            hide -> After.HIDE
            else -> After.NOTHING
        }
        panel?.showProgress(after == After.NOTHING && preview.isNotBlank())
        recognizer.finish()
    }

    /** 只有普通结束可以提前保留当前文字。发送、搜索等动作必须等最终结果。 */
    override fun acceptPreview() {
        if (!active || after != After.NOTHING || preview.isBlank()) return
        val current = recognizer ?: return
        if (current is OfflineRecognizer) {
            onFinal(current.acceptPreview())
        } else {
            current.cancel()
            onFinal(preview)
        }
    }

    /** 不要这一段（撤回、返回键、换输入框、收起键盘）：编辑中的字撤掉。 */
    override fun onCancel() {
        val recognizer = recognizer ?: return
        recognizer.cancel()
        host.composeVoice("")
        end()
    }

    /** 外面要停（返回键、换输入框、键盘重建）：同撤回。 */
    fun cancel() = onCancel()

    override fun onPartial(text: String) {
        if (!active) return
        preview = text
        // 私密输入框与内部编辑器不在面板上再次展示文字。
        panel?.showTranscript(if (host.allowVoiceCorrection) text else "")
        host.composeVoice(text)
    }

    override fun onFinal(text: String) {
        val then = after
        val original = (recognizer as? OfflineRecognizer)?.beforeCorrection
        end()
        if (text.isBlank()) {
            host.composeVoice("")
        } else {
            // 直接发送或收起键盘时没有机会撤销，沿用整理后的原文。
            if (then == After.NOTHING) host.commitVoice(text, original)
            else host.commitVoice(original ?: text, null)
            if (then == After.ACTION) host.performVoiceAction()
        }
        if (then == After.HIDE) host.hideKeyboard()
    }

    override fun onError(message: String) {
        host.composeVoice("")
        end()
        host.toast(message)
    }

    override fun onReady() {
        panel?.ready()
    }

    override fun onLevel(level: Float) {
        panel?.addLevel(level)
    }

    private fun end() {
        preview = ""
        recognizer = null
        panel = null
        after = After.NOTHING
        host.closeVoicePanel()
    }
}
