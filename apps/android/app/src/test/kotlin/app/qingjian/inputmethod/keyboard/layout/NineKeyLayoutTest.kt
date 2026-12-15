//! 九键排版与上滑数字回归。

package app.qingjian.inputmethod.keyboard.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NineKeyLayoutTest {
    private val rows = KeyboardLayout.nineKey("符号")

    @Test fun rowsFillTheKeyboardAndBottomControlsAlign() {
        for ((index, row) in rows.withIndex()) {
            val side = if (index < KeyboardLayout.SIDE_ROWS) KeyboardLayout.SIDE_WIDTH else 0f
            assertEquals(KeyboardLayout.UNITS_PER_ROW, row.fold(side) { sum, key -> sum + key.weight }, 0.001f)
        }
        val (symbols, numbers, space, language, enter) = rows.last()
        assertTrue(symbols is Key.Symbols && numbers is Key.NumberPage && space is Key.Space)
        assertTrue(language is Key.Language && enter is Key.Enter)
        assertEquals(KeyboardLayout.SIDE_WIDTH, symbols.weight)
        assertEquals(rows.first().last().weight, enter.weight)
        assertEquals(numbers.weight, language.weight)
        assertTrue(space.weight > KeyboardLayout.NINE_KEY_WIDTH)
    }

    @Test fun tallEnterUsesTwoRowsAndMovesZeroToSpace() {
        val tall = KeyboardLayout.nineKey("符号", tallEnter = true)
        val enter = tall.last().last() as Key.Enter
        assertTrue(enter.tall)
        assertTrue((tall.first().first() as Key.Digit).symbolsWhenIdle)
        val space = tall.last().filterIsInstance<Key.Space>().single()
        assertEquals("青简", space.label)
        assertEquals("0", space.flick)
        assertEquals(10f, tall[2].fold(KeyboardLayout.SIDE_WIDTH + enter.weight) { sum, key -> sum + key.weight }, 0.001f)
        assertTrue(!(rows.last().last() as Key.Enter).tall)
    }

    @Test fun flickAndHoldStillSelectThePrintedDigits() {
        val digits = rows.flatten().filterIsInstance<Key.Digit>()
        assertEquals("123456789", digits.joinToString("") { it.digit.toString() })
        for (key in digits) assertEquals(key.digit.toString(), key.flick)
        assertEquals(Key.Backspace, rows[0].last())
        assertEquals(Key.Clear, rows[1].last())
        assertEquals("0", (rows[2].last() as Key.Text).text)
    }
}
