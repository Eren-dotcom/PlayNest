package com.playnest.player.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptionLanguageTest {
    @Test
    fun `blank and auto request detection while supported codes are normalized`() {
        assertEquals("", CaptionLanguage.normalize(""))
        assertEquals("", CaptionLanguage.normalize(" auto "))
        assertEquals("en", CaptionLanguage.normalize(" EN "))
        assertEquals("hi", CaptionLanguage.normalize("hi"))
        assertEquals("mr", CaptionLanguage.normalize("MR"))
        assertEquals("haw", CaptionLanguage.normalize("haw"))
    }

    @Test
    fun `unsupported and region language codes are rejected`() {
        assertNull(CaptionLanguage.normalize("english"))
        assertNull(CaptionLanguage.normalize("en-US"))
        assertNull(CaptionLanguage.normalize("eng"))
        assertNull(CaptionLanguage.normalize("en_US"))
        assertNull(CaptionLanguage.normalize("e"))
        assertNull(CaptionLanguage.normalize("xx"))
        assertNull(CaptionLanguage.normalize("../en"))
    }

    @Test
    fun `english only models accept English and reject other languages`() {
        assertTrue(CaptionLanguage.isEnglish("en"))
        assertTrue(CaptionLanguage.isEnglish("EN"))
        assertFalse(CaptionLanguage.isEnglish("hi"))
        assertFalse(CaptionLanguage.isEnglish("en-US"))
        assertFalse(CaptionLanguage.isEnglish("not a code"))
    }
}
