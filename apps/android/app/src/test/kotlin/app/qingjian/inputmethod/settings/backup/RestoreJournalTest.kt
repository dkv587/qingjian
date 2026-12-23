//! 模拟进程在文件、偏好和回滚之间被终止。每次启动重新创建日志对象。

package app.qingjian.inputmethod.settings.backup

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RestoreJournalTest {
    @get:Rule val temp = TemporaryFolder()
    private val user by lazy { temp.newFolder() }
    private val stage by lazy { temp.newFolder() }
    private val dir by lazy { File(temp.root, "private") }
    private val original = mapOf(
        BackupPart.KEYBOARD to mapOf("layout" to "NINE_KEY", "fuzzy" to setOf("an"), "cloud" to true),
        BackupPart.VOICE to mapOf("punctuation" to false, "token" to "excluded"),
    )
    private val state = original.toMutableMap()
    private val plan = RestorePlan(mapOf("layout" to "QWERTY"), mapOf("punctuation" to true),
        mapOf("user.tsv" to 3L, "user-words.tsv" to 3L))

    private fun journal(stop: BackupPart? = null) = RestoreJournal(dir, { state.getValue(it) }, { part, values ->
        state[part] = values.mapValues { requireNotNull(it.value) }
        if (part == stop) throw SimulatedExit()
    })

    private class SimulatedExit : Error()

    private fun prepare() {
        File(user, "user.tsv").writeText("old")
        File(user, "user-days.tsv").writeText("days")
        File(user, "phrases.json").writeText("keep")
        for (name in listOf("user.tsv", "user-words.tsv")) File(stage, name).writeText("new")
    }

    private fun interrupt() {
        prepare()
        val result = runCatching { plan.restore(user, stage, plan.parts.toSet(), journal(BackupPart.KEYBOARD)) }
        assertTrue(result.exceptionOrNull() is SimulatedExit)
        assertTrue(journal().pending)
        assertEquals("new", File(user, "user.tsv").readText())
        assertFalse(File(user, "user-days.tsv").exists())
        stage.deleteRecursively()
    }

    private fun checkRecovered() {
        journal().recover(user)
        assertEquals("old", File(user, "user.tsv").readText())
        assertEquals("days", File(user, "user-days.tsv").readText())
        assertEquals("keep", File(user, "phrases.json").readText())
        assertFalse(File(user, "user-words.tsv").exists())
        assertEquals(original.getValue(BackupPart.KEYBOARD) - "cloud", state[BackupPart.KEYBOARD])
        assertEquals(mapOf("punctuation" to false), state[BackupPart.VOICE])
        assertFalse(dir.exists())
    }

    @Test fun previousFilesAndWhitelistedPreferencesSurviveCacheEviction() {
        interrupt()
        checkRecovered()
        File(user, "user.tsv").writeText("edited")
        journal().recover(user)
        assertEquals("edited", File(user, "user.tsv").readText())
    }

    @Test fun interruptedRollbackIsRepeatable() {
        interrupt()
        val result = runCatching { journal(BackupPart.VOICE).recover(user) }
        assertTrue(result.exceptionOrNull() is SimulatedExit)
        assertTrue(journal().pending)
        checkRecovered()
    }

    @Test fun partiallyMovedFilesLeaveUntouchedOriginalsInPlace() {
        interrupt()
        check(File(dir, "user.tsv").renameTo(File(user, "user.tsv")))
        check(File(user, "user-words.tsv").delete())
        checkRecovered()
    }

    @Test fun successfulCommitCannotBeUndoneByLateCleanup() {
        prepare()
        plan.restore(user, stage, plan.parts.toSet(), journal())
        check(dir.mkdir())
        File(dir, "user.tsv").writeText("old")
        journal().recover(user)
        assertEquals("new", File(user, "user.tsv").readText())
        assertEquals(plan.keyboard, state[BackupPart.KEYBOARD])
        assertEquals(plan.voice, state[BackupPart.VOICE])
        assertFalse(dir.exists())
    }

    @Test fun damagedButReadablePreferenceDoesNotOverwriteLocalData() {
        interrupt()
        val pending = File(dir, "pending")
        val bytes = pending.readBytes()
        // 最后一项是布尔偏好，翻转后仍符合格式，但校验值应不匹配。
        val offset = bytes.lastIndex - Long.SIZE_BYTES
        bytes[offset] = (bytes[offset].toInt() xor 1).toByte()
        pending.writeBytes(bytes)
        assertTrue(runCatching { journal().recover(user) }.isFailure)
        assertEquals("old", File(dir, "user.tsv").readText())
        assertEquals("new", File(user, "user-words.tsv").readText())
        assertTrue(journal().pending)
    }

    @Test fun invalidMarkerPreventsAnyMoreReplacementAndPreservesOriginals() {
        interrupt()
        File(dir, "pending").writeText("truncated")
        assertTrue(runCatching { journal().recover(user) }.isFailure)
        assertEquals("old", File(dir, "user.tsv").readText())
        assertEquals("new", File(user, "user.tsv").readText())
        assertTrue(journal().pending)
    }
}
