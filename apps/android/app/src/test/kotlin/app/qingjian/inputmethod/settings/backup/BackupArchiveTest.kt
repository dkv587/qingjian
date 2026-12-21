package app.qingjian.inputmethod.settings.backup

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupArchiveTest {
    @get:Rule val temp = TemporaryFolder()
    private val prefs = mapOf("height_percent" to 85, "layout" to "NINE_KEY", "fuzzy" to setOf("an"),
        "drag_delete" to false)

    private fun archive(): ByteArray {
        val data = temp.newFolder()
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
        val values = BackupArchive.read(archive().inputStream(), stage)
        assertEquals(prefs, values)
        assertFalse(File(stage, "clipboard.jsonl").exists())
        assertFalse(File(stage, "account.json").exists())
        BackupArchive.replace(user, stage) {}
        assertEquals("个人词", File(user, "user-words.tsv").readText())
        assertFalse(File(user, "user.tsv").exists())
        assertEquals("kept", File(user, "clipboard.jsonl").readText())
    }

    @Test fun restoreFailureRollsBackReplacedAndNewFiles() {
        val stage = temp.newFolder()
        val user = temp.newFolder()
        File(user, "user.tsv").writeText("old")
        BackupArchive.read(archive().inputStream(), stage)
        assertTrue(runCatching { BackupArchive.replace(user, stage) { error("disk full") } }.isFailure)
        assertEquals("old", File(user, "user.tsv").readText())
        assertFalse(File(user, "user-words.tsv").exists())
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
