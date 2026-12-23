//! 预览、替换、回滚共用的个人数据分组。一个文件只能属于一个分组。

package app.qingjian.inputmethod.settings.backup

import app.qingjian.inputmethod.R

internal enum class BackupPart(val title: Int, vararg val files: String) {
    KEYBOARD(R.string.restore_keyboard),
    LEARNING(
        R.string.restore_learning, "user.tsv", "user-days.tsv", "user-words.tsv", "user-code-words.tsv",
        "user-choices.tsv", "user-ngram.tsv", "user-demoted.tsv", "user-english.tsv",
        "user-english-days.tsv", "user-typos.tsv", "user-typos-days.tsv",
    ),
    PRIORITIES(R.string.restore_priorities, "candidate-priorities.json"),
    PHRASES(R.string.restore_phrases, "phrases.json"),
    VOCABULARY(R.string.restore_vocabulary, "user-vocab.tsv", "vocab-log.tsv"),
    STATISTICS(R.string.restore_stats, "panel-usage.tsv", "usage.tsv", "usage-hourly.tsv"),
    VOICE(R.string.restore_voice);

    companion object {
        private val glossary = Regex("user-glossary-[a-zA-Z0-9-]{1,16}\\.tsv")
        private val known = entries.flatMap { part -> part.files.map { it to part } }.toMap()

        fun of(name: String): BackupPart? = known[name] ?: VOCABULARY.takeIf { glossary.matches(name) }
    }
}
