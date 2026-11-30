package com.dannycom888.mydictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** Language toggle: persistence encoding + per-language string selection. */
class UiStringsTest {

    @Test
    fun parseLangDefaultsToChinese() {
        assertEquals(UiStrings.Lang.ZH, UiStrings.parseLang(null))
        assertEquals(UiStrings.Lang.ZH, UiStrings.parseLang(""))
        assertEquals(UiStrings.Lang.ZH, UiStrings.parseLang("zh"))
        assertEquals(UiStrings.Lang.ZH, UiStrings.parseLang("anything-else"))
    }

    @Test
    fun parseLangEnglish() {
        assertEquals(UiStrings.Lang.EN, UiStrings.parseLang("en"))
    }

    @Test
    fun chineseStrings() {
        val s = UiStrings.stringsFor(UiStrings.Lang.ZH)
        assertEquals("我的字典", s.appTitle)
        assertEquals("查词", s.lookup)
        assertEquals("词典管理", s.manage)
        assertEquals("重新扫描", s.rescan)
        assertEquals("历史记录", s.history)
        assertEquals("在 3 本词典里查到「good」", s.foundStatus(3, 6, "good"))
    }

    @Test
    fun englishStrings() {
        val s = UiStrings.stringsFor(UiStrings.Lang.EN)
        assertEquals("My Dictionary", s.appTitle)
        assertEquals("Look up", s.lookup)
        assertEquals("Dictionaries", s.manage)
        assertEquals("Rescan", s.rescan)
        assertEquals("History", s.history)
        assertEquals("Found \"good\" in 3 of 6 dictionaries", s.foundStatus(3, 6, "good"))
        assertNotEquals(s.lookup, UiStrings.stringsFor(UiStrings.Lang.ZH).lookup)
    }
}
