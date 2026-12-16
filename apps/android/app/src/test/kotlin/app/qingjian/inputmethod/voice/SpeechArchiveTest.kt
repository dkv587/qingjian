//! 错包、中断和崩溃恢复都不得破坏已安装模型。

package app.qingjian.inputmethod.voice

import java.io.File
import java.util.concurrent.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SpeechArchiveTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun rejectsPartialFileAndCleansStagingArea() {
        val installed = temp.newFolder("installed")
        val token = File(installed, "tokens.txt").apply { writeText("keep") }
        assertThrows(IllegalArgumentException::class.java) {
            SpeechArchive.install(SpeechPack.XASR, ByteArray(1000).inputStream(), installed) {}
        }
        assertThrows(CancellationException::class.java) {
            SpeechArchive.install(SpeechPack.SENSE, ByteArray(1000).inputStream(), installed) {
                throw CancellationException()
            }
        }
        assertEquals("keep", token.readText())
        assertEquals(listOf("installed"), temp.root.list()!!.toList())
    }

    @Test fun processRestartCleansOnlyInterruptedFiles() {
        val download = temp.newFile(".archive")
        val stage = temp.newFolder(".install")
        File(stage, "tokens.txt").writeText("incomplete")
        temp.newFolder(SpeechPack.XASR.sha256)
        temp.newFolder(SpeechPack.SENSE.sha256)
        SpeechArchive.clean(temp.root)
        assertFalse(stage.exists())
        assertFalse(download.exists())
        assertEquals(setOf(SpeechPack.XASR.sha256, SpeechPack.SENSE.sha256), temp.root.list()!!.toSet())
    }
}
