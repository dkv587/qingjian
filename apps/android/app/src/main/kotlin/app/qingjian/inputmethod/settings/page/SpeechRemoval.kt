//! 语音页和存储页共用删除确认。

package app.qingjian.inputmethod.settings.page

import android.app.Activity
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.settings.widget.SettingsWidgets
import app.qingjian.inputmethod.settings.widget.Notice
import app.qingjian.inputmethod.settings.widget.Sheet
import app.qingjian.inputmethod.voice.SpeechPack
import app.qingjian.inputmethod.voice.SpeechTransfer

internal fun Activity.confirmPackRemoval(ui: SettingsWidgets, pack: SpeechPack) {
    Sheet.confirm(
        this, ui, getString(R.string.voice_pack_delete_title, getString(pack.title)),
        getString(R.string.voice_pack_delete_note), getString(R.string.voice_pack_delete),
    ) {
        SpeechTransfer.delete(this, pack) { success ->
            if (isDestroyed || isFinishing) return@delete
            if (!success) Notice.show(this, ui, getString(R.string.voice_pack_remove_failed), Notice.Kind.FAIL)
        }
    }
}
