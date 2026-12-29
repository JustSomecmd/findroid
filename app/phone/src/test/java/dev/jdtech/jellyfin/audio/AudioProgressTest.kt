package dev.jdtech.jellyfin.audio

import dev.jdtech.jellyfin.audio.AudioProgress.Save
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AudioProgressTest {
    /** Of an episode on the phone that plays with the screen off, unless said otherwise. */
    private fun staysOnPhone(
        kind: Save = Save.TICK,
        fromPhone: Boolean = true,
        shown: Boolean = false,
        sinceSentMs: Long = 15_000,
        watched: Boolean = false,
    ) = AudioProgress.staysOnPhone(kind, fromPhone, shown, sinceSentMs, watched)

    @Test
    fun `a regular save waits on the phone, for two minutes at most`() {
        assertTrue(staysOnPhone())
        assertTrue(staysOnPhone(sinceSentMs = 119_999))
        assertFalse(staysOnPhone(sinceSentMs = 120_000))
    }

    @Test
    fun `a pause, leaving and the end go out at once`() {
        for (kind in listOf(Save.PAUSE, Save.LEAVE, Save.END)) assertFalse(staysOnPhone(kind))
    }

    @Test
    fun `so does what streams, or is looked at`() {
        assertFalse(staysOnPhone(fromPhone = false))
        assertFalse(staysOnPhone(shown = true))
    }

    @Test
    fun `and where it counts as watched`() {
        assertFalse(staysOnPhone(watched = true))
    }
}
