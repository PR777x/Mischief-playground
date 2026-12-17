package com.mischief.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class WallpaperRotationTest {
    private val photos = (1..6).map { "content://photo/$it" }

    @Test
    fun everyPhotoGetsATurnBeforeAnyRepeats() {
        val random = Random(7)
        var round = emptyList<String>()
        val firstSix = mutableListOf<String>()
        repeat(6) {
            val (pick, next) = pickNextPhoto(photos, round, random)!!
            firstSix += pick
            round = next
        }
        assertEquals(photos.toSet(), firstSix.toSet())
        // The next round never opens with the photo just shown.
        repeat(50) {
            val (pick, next) = pickNextPhoto(photos, round, random)!!
            if (next.size == 1) assertNotEquals(round.last(), pick)
            round = next
        }
    }

    @Test
    fun photosRemovedFromTheAlbumAreForgotten() {
        val round = listOf("content://gone", photos[0])
        val (pick, next) = pickNextPhoto(photos, round, Random(1))!!
        assertTrue(pick in photos && pick != photos[0])
        assertFalse("content://gone" in next)
    }

    @Test
    fun emptyAlbumPicksNothingAndOnePhotoStillWorks() {
        assertNull(pickNextPhoto(emptyList(), emptyList()))
        val one = listOf("content://only")
        assertEquals("content://only", pickNextPhoto(one, one)!!.first)
    }

    @Test
    fun dueAfterTheIntervalOrWhenNeverRun() {
        val hour = 3_600_000L
        assertTrue(rotationDue(0L, 1000L, 24))
        assertFalse(rotationDue(1000L, 1000L + 23 * hour, 24))
        assertTrue(rotationDue(1000L, 1000L + 24 * hour, 24))
        assertTrue(rotationDue(1000L, 1000L + hour, 1))
    }

    @Test
    fun intervalsReadNaturally() {
        assertEquals("Hourly", intervalLabel(1))
        assertEquals("Every 3 hours", intervalLabel(3))
        assertEquals("Daily", intervalLabel(24))
        assertEquals("Every 3 days", intervalLabel(72))
        assertEquals("Weekly", intervalLabel(168))
        assertEquals("Every 2 weeks", intervalLabel(336))
        assertEquals("Monthly", intervalLabel(720))
    }

    @Test
    fun rotationSettingsSurviveSaving() {
        val s = LauncherSettings(
            rotateOn = true,
            rotateSource = RotationSource.PICKED,
            rotateAlbumId = "123",
            rotateAlbumName = SUGGESTED_ALBUM,
            rotatePicked = listOf("content://a", "content://b"),
            rotateEveryHours = 72,
            rotateLockToo = true,
        )
        assertEquals(s, LauncherPrefs.decodeSettings(LauncherPrefs.encodeSettings(s)))
        val old = LauncherPrefs.decodeSettings(org.json.JSONObject())
        assertFalse(old.rotateOn)
        assertEquals(24, old.rotateEveryHours)
    }
}
