package com.joabtv.app.ui.movies

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SubFontsTest {
    @Test fun aceitaSoAssinaturaDeFonte() {
        assertTrue(SubFonts.looksLikeFont(byteArrayOf(0, 1, 0, 0, 9)))
        assertTrue(SubFonts.looksLikeFont("OTTO....".toByteArray()))
        assertTrue(SubFonts.looksLikeFont("true....".toByteArray()))
        assertFalse(SubFonts.looksLikeFont("PK\u0003\u0004....".toByteArray()))
        assertFalse(SubFonts.looksLikeFont("<html>".toByteArray()))
        assertFalse(SubFonts.looksLikeFont(byteArrayOf(0, 1)))
    }

    @Test fun leAteOTetoERecusaMaior() {
        val small = ByteArray(200_000) { it.toByte() }
        assertArrayEquals(small, SubFonts.readCapped(small.inputStream()))
        try {
            SubFonts.readCapped(java.io.ByteArrayInputStream(ByteArray(15 * 1024 * 1024 + 1)))
            fail("aceitou arquivo maior que 15 MB")
        } catch (e: IllegalArgumentException) { /* esperado */ }
    }
}
