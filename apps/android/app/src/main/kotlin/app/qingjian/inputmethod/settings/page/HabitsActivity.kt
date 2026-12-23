//! 本机输入习惯。查询与删除用稳定的词条和输入码，不依赖排序后的行号。
package app.qingjian.inputmethod.settings.page

import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.core.Engine
import app.qingjian.inputmethod.settings.widget.SearchBox
import app.qingjian.inputmethod.settings.widget.Sheet
import org.json.JSONArray
import org.json.JSONObject
import kotlin.concurrent.thread

class HabitsActivity : PageActivity() {
    override val title = R.string.habits_title
    private val categories = listOf(
        R.string.habit_all, R.string.habit_chosen, R.string.habit_word,
        R.string.habit_blocked, R.string.habit_pin, R.string.habit_lower,
        R.string.habit_english, R.string.habit_typo,
    )
    private val handler = Handler(Looper.getMainLooper())
    private val search by lazy {
        SearchBox(this, ui, getString(R.string.habit_search)) {
            handler.removeCallbacks(filter)
            handler.postDelayed(filter, 120)
        }.apply {
            field.imeOptions = field.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        }
    }
    private val filter = Runnable {
        page = 0
        display()
    }
    private val results by lazy { LinearLayout(this).apply { orientation = LinearLayout.VERTICAL } }
    private val tabs by lazy { LinearLayout(this) }
    private val chips by lazy {
        HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabs)
        }
    }
    private var entries = emptyList<HabitEntry>()
    private var selected = R.string.habit_all
    private var page = 0
    private var revision = 0
    private var loading = true
    private var failed = false
    private var undo: JSONObject? = null

    override fun content(): List<View> {
        drawTabs()
        return listOf(spaced(search, 12), spaced(chips, 12), results)
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    override fun onDestroy() {
        undo = null
        revision++
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun load(retries: Int = 0) {
        val ticket = ++revision
        val payload = Engine.manageHabits(this, JSONObject().put("op", "list").toString())
        if (payload == null && retries < 8) {
            handler.postDelayed({ if (revision == ticket) load(retries + 1) }, 180)
            return
        }
        thread(name = "qingjian-habits-list") {
            val data = runCatching {
                val rows = JSONArray(requireNotNull(payload))
                List(rows.length()) {
                    val row = rows.getJSONArray(it)
                    HabitEntry(row.getJSONObject(0), row.getInt(1))
                }.sortedWith(compareByDescending<HabitEntry> { it.count }.thenBy { it.word }.thenBy { it.code })
            }.getOrNull()
            handler.post {
                if (ticket != revision || isDestroyed) return@post
                loading = false
                failed = data == null
                entries = data.orEmpty()
                display()
            }
        }
    }

    private fun drawTabs() {
        tabs.removeAllViews()
        for (label in categories) {
            val chosen = label == selected
            val view = ui.text(getString(label), 14f, if (chosen) ui.colors.onBrand else ui.colors.text, chosen).apply {
                isSelected = chosen
                gravity = Gravity.CENTER
                minimumHeight = ui.dp(40)
                setPadding(ui.dp(15), 0, ui.dp(15), 0)
                background = ui.rounded(if (chosen) ui.colors.brand else ui.colors.surface, 21f)
                setOnClickListener {
                    selected = label
                    page = 0
                    drawTabs()
                    display()
                }
            }
            tabs.addView(view, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = ui.dp(7) })
        }
    }

    private fun display() {
        results.removeAllViews()
        undo?.let { command ->
            val note = if (command.optString("op") == "undo") R.string.habit_deleted else R.string.habit_changed
            results.addView(ui.group(null, ui.action(R.string.habit_undo, getString(note)) {
                change(command, reversing = true)
            }))
        }
        if (loading || failed) {
            results.addView(ui.button(if (failed) R.string.habit_error else R.string.habit_loading, null) { load() })
            return
        }
        val query = search.field.text.toString().trim()
        val compact = query.replace(" ", "")
        val matches = entries.filter {
            (selected == R.string.habit_all || selected == it.category) &&
                (it.word.contains(query, true) || it.compactCode.contains(compact, true))
        }
        val total = getString(R.string.habit_total, matches.size)
        if (selected == R.string.habit_all || selected == R.string.habit_blocked) {
            results.addView(ui.group(null, ui.action(R.string.habit_add, total) { addBlocked() }))
        } else results.addView(ui.label(total))
        if (matches.isEmpty()) {
            results.addView(ui.intro(if (query.isEmpty()) R.string.habit_no_data else R.string.habit_no_results))
        } else {
            val pages = (matches.size + PAGE_SIZE - 1) / PAGE_SIZE
            page = page.coerceIn(0, pages - 1)
            val rows = matches.drop(page * PAGE_SIZE).take(PAGE_SIZE).map(::entry)
            results.addView(ui.group(null, rows, getString(if (selected == R.string.habit_blocked) {
                R.string.habit_block_note
            } else R.string.habit_local)))
            if (pages > 1) results.addView(ui.pills(
                listOf(getString(R.string.habit_previous), getString(R.string.habit_page, page + 1, pages), getString(R.string.habit_next)),
                listOf(page > 0, false, page < pages - 1),
            ) { turn ->
                page += turn - 1
                display()
                goToTop()
            })
        }
    }

    private fun entry(item: HabitEntry): View {
        val label = if (item.category == R.string.habit_typo) "${item.code} → ${item.word}" else item.word
        val description = listOfNotNull(
            getString(item.category), item.scheme?.let { getString(it) },
            item.data.optString("scheme").ifEmpty { null },
            item.code.takeIf { it.isNotEmpty() && item.category != R.string.habit_typo },
            item.count.takeIf { it > 0 }?.let { getString(R.string.habit_count, it) },
        ).joinToString(" · ")
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ui.row(label, description), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            val remove = item.action == R.string.habit_remove
            addView(ui.text(getString(item.action), 14f, if (remove) ui.colors.danger else ui.colors.brand).apply {
                background = ui.pressable(16f)
                gravity = Gravity.CENTER
                minimumHeight = ui.dp(48)
                contentDescription = "${getString(item.action)} $label"
                setPadding(ui.dp(12), 0, ui.dp(16), 0)
                setOnClickListener {
                    if (remove) {
                        Sheet.confirm(this@HabitsActivity, ui, label, getString(R.string.habit_delete_note), getString(item.action)) {
                            change(item.removal())
                        }
                    } else change(item.removal())
                }
            })
        }
    }

    private fun addBlocked() {
        Sheet.text(
            this, ui, getString(R.string.habit_add), getString(R.string.habit_block_note),
            "", null, InputType.TYPE_CLASS_TEXT, privateInput = true,
        ) { word ->
            when {
                word.isBlank() || word.codePointCount(0, word.length) > 128 || word.any(Char::isISOControl) ->
                    showMessage(R.string.habit_invalid)
                entries.any { it.category == R.string.habit_blocked && it.word == word } ->
                    showMessage(R.string.habit_duplicate)
                else -> {
                    val item = JSONObject().put("scope", "blocked").put("word", word)
                    val command = JSONObject().put("op", "change").put("item", item).put("from", 0).put("to", -2)
                    if (!change(command)) return@text
                    selected = R.string.habit_blocked
                    drawTabs()
                    tabs.getChildAt(categories.indexOf(selected)).let { tab ->
                        chips.post { chips.smoothScrollTo(tab.left, 0) }
                    }
                    search.field.text.clear()
                }
            }
        }
    }

    private fun change(command: JSONObject, reversing: Boolean = false): Boolean {
        val result = Engine.manageHabits(this, command.toString())
        if (result == null) {
            showMessage(R.string.habit_failed)
        } else {
            undo = if (reversing) null else JSONObject(result)
            if (reversing) showMessage(R.string.habit_undone)
            getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(search.windowToken, 0)
            goToTop()
        }
        load()
        return result != null
    }

    private fun goToTop() {
        var parent = results.parent
        while (parent != null && parent !is ScrollView) parent = parent.parent
        (parent as? ScrollView)?.scrollTo(0, 0)
    }

    private fun showMessage(message: Int) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private companion object {
        const val PAGE_SIZE = 24
    }
}
