package com.jarvis.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeWordTest {
    private fun cmd(text: String) = WakeWord.command(text, WakeWord.DEFAULT)

    @Test
    fun findsCommand() {
        assertEquals("mở YouTube", cmd("Jarvis ơi mở YouTube"))
        assertEquals("bật nhạc", cmd("gia vít, bật nhạc"))
        assertEquals("bật nhạc đi", cmd("bật nhạc đi Jarvis"))
        assertEquals("ạt lại trang", cmd("jarvis ạt lại trang"))
        assertEquals("", cmd("Jarvis ơi"))
        assertEquals("", cmd("Hey Jarvis"))
        assertNull(cmd("hôm nay trời đẹp"))
        assertNull(cmd("jarvisx mở nhạc"))
        assertEquals("mở nhạc", WakeWord.command("máy ơi mở nhạc", "máy"))
    }

    @Test
    fun recognisesStop() {
        for (s in listOf("dừng", "dừng lại", "Dừng lại đi", "thôi", "thôi dừng lại", "huỷ đi")) assertTrue(s, WakeWord.isStop(s))
        for (s in listOf("dừng nhạc", "mở nhạc", "")) assertFalse(s, WakeWord.isStop(s))
    }
}
