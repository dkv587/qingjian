package app.qingjian.inputmethod.settings.backup

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupArchiveTest {
    @get:Rule val temp = TemporaryFolder()
    private fun journal(save: () -> Unit = {}) =
        RestoreJournal(File(temp.root, "journal"), { emptyMap<String, Any>() }, { _, _ -> save() })

    private val prefs = mapOf("height_percent" to 85, "layout" to "NINE_KEY", "fuzzy" to setOf("an"),
        "drag_delete" to false, "hold_send_newline" to true)

    private val order = """{"Nine:64":{"米":1,"拟":-1},"blocked":{"你":-2}}"""

    @Test fun blockedWordsAreSeparateFromRanking() {
        assertTrue(BackupArchive.validPriority("blocked", -2))
        assertFalse(BackupArchive.validPriority("blocked", 1))
        assertFalse(BackupArchive.validPriority("Nine:64", -2))
        assertTrue(BackupArchive.validPriority("Nine:64", -1))
        assertTrue(BackupArchive.validPriority("pinyin:ni", 1))
    }

    private fun archive(): ByteArray {
        val data = temp.newFolder()
        File(data, "candidate-priorities.json").writeText(order)
        File(data, "user-words.tsv").writeText("个人词")
        File(data, "clipboard.jsonl").writeText("secret")
        File(data, "account.json").writeText("secret")
        val output = ByteArrayOutputStream()
        BackupArchive.write(output, data, prefs + mapOf("cloud_predict" to true, "token" to "secret"))
        return output.toByteArray()
    }

    @Test fun roundTripAndPrivacy() {
        val stage = temp.newFolder()
        val user = temp.newFolder()
        File(user, "clipboard.jsonl").writeText("kept")
        File(user, "user.tsv").writeText("old")
        val plan = BackupArchive.read(archive().inputStream(), stage)
        assertEquals(prefs, plan.keyboard)
        assertEquals(listOf(BackupPart.KEYBOARD, BackupPart.LEARNING, BackupPart.PRIORITIES), plan.parts)
        assertFalse(File(stage, "clipboard.jsonl").exists())
        assertFalse(File(stage, "account.json").exists())
        plan.restore(user, stage, plan.parts.toSet(), journal())
        assertEquals(order, File(user, "candidate-priorities.json").readText())
        assertEquals("个人词", File(user, "user-words.tsv").readText())
        assertFalse(File(user, "user.tsv").exists())
        assertEquals("kept", File(user, "clipboard.jsonl").readText())
    }

    @Test fun restoreFailureRollsBackReplacedAndNewFiles() {
        val stage = temp.newFolder()
        val user = temp.newFolder()
        File(user, "user.tsv").writeText("old")
        val plan = BackupArchive.read(archive().inputStream(), stage)
        assertTrue(runCatching { plan.restore(user, stage, plan.parts.toSet(), journal { error("disk full") }) }.isFailure)
        assertEquals("old", File(user, "user.tsv").readText())
        assertFalse(File(user, "user-words.tsv").exists())
    }

    @Test fun interruptedPreviewIsCleanedWithoutTouchingActiveOrRollbackData() {
        val cache = temp.newFolder()
        fun pending(name: String) = File(cache, name).apply {
            mkdir()
            File(this, "incoming.zip").writeText("archive")
            File(this, "user.tsv").writeText("preview")
        }
        val old = pending("restore-123")
        val unrelated = pending("restore-other")
        val interrupted = pending("restore-456")
        val previous = File(interrupted, "previous").apply { mkdir() }
        File(previous, "user.tsv").writeText("original")
        val active = RestoreCache.create(cache)
        File(active, "incoming.zip").writeText("current")
        RestoreCache.cleanInterrupted(cache)
        assertFalse(old.exists())
        assertTrue(unrelated.isDirectory)
        assertEquals("original", File(previous, "user.tsv").readText())
        assertFalse(File(interrupted, "incoming.zip").exists())
        assertEquals("current", File(active, "incoming.zip").readText())
        RestoreCache.release(active, committed = false)
        assertFalse(active.exists())
    }

    @Test fun emptyLegacyArchiveCannotReplaceLocalSettings() {
        val output = ByteArrayOutputStream()
        BackupArchive.write(output, temp.newFolder(), emptyMap<String, Any>())
        val plan = BackupArchive.read(output.toByteArray().inputStream(), temp.newFolder())
        assertTrue(plan.parts.isEmpty())
    }

    @Test fun selectedGroupsOnlyAndOldBackupKeepsMissingCategories() {
        val stage = temp.newFolder()
        val user = temp.newFolder()
        val vocab = File(user, "user-vocab.tsv").apply { writeText("today") }
        val words = File(user, "user-words.tsv").apply { writeText("local") }
        val plan = BackupArchive.read(archive().inputStream(), stage)
        assertFalse(BackupPart.VOICE in plan.parts)
        assertTrue(runCatching { plan.restore(user, stage, setOf(BackupPart.VOCABULARY), journal()) }.isFailure)
        plan.restore(user, stage, setOf(BackupPart.PRIORITIES), journal())
        assertEquals(order, File(user, "candidate-priorities.json").readText())
        assertEquals("local", words.readText())
        assertEquals("today", vocab.readText())
    }

    @Test fun refusesToReplaceWhenStagedDataWasEvicted() {
        val stage = temp.newFolder()
        val user = temp.newFolder()
        val words = File(user, "user.tsv").apply { writeText("local") }
        val plan = BackupArchive.read(archive().inputStream(), stage)
        File(stage, "user-words.tsv").delete()
        assertTrue(runCatching { plan.restore(user, stage, setOf(BackupPart.LEARNING), journal()) }.isFailure)
        assertEquals("local", words.readText())
    }

    @Test fun offlineSettingsExcludeNetworkAndConsent() {
        val saved = mapOf("punctuation" to true, "dictation_correction_level" to 2,
            "dictation_correction_words" to "清减=青简")
        val excluded = mapOf("provider" to "volcengine", "dictation_personal_words" to true,
            "api_key_cipher" to "secret", "speech_pack" to "large")
        val output = ByteArrayOutputStream()
        BackupArchive.write(output, temp.newFolder(), prefs, saved + excluded)
        val plan = BackupArchive.read(output.toByteArray().inputStream(), temp.newFolder())
        assertEquals(prefs, plan.keyboard)
        assertEquals(saved, plan.voice)
        assertEquals(listOf(BackupPart.KEYBOARD, BackupPart.VOICE), plan.parts)
    }

    @Test fun rejectsTruncatedOrUnrelatedArchives() {
        val bytes = archive()
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use {
            it.putNextEntry(ZipEntry("../user.tsv"))
            it.write(1)
        }
        for (invalid in listOf(bytes.copyOf(bytes.size - 12), output.toByteArray())) {
            assertTrue(runCatching { BackupArchive.read(invalid.inputStream(), temp.newFolder()) }.isFailure)
        }
        assertFalse(File(temp.root, "user.tsv").exists())
    }
}
