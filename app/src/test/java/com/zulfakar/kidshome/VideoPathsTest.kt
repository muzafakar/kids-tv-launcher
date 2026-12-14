package com.zulfakar.kidshome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class VideoPathsTest {
    @Test fun keepsNormalVideoNames() {
        assertEquals("Bluey Family Time! 💙.mp4", VideoPaths.sanitizeFileName("Bluey Family Time! 💙.mp4"))
        assertEquals("Katuri.MKV".substringBeforeLast('.') + ".mkv", VideoPaths.sanitizeFileName("Katuri.MKV"))
    }

    @Test fun stripsFoldersAndBadCharacters() {
        assertEquals("evil.mp4", VideoPaths.sanitizeFileName("../../data/evil.mp4"))
        assertEquals("a b c.mp4", VideoPaths.sanitizeFileName("a:b*c.mp4"))
        assertEquals("hidden.mp4", VideoPaths.sanitizeFileName("..hidden.mp4"))
    }

    @Test fun rejectsNonVideosAndEmptyNames() {
        assertNull(VideoPaths.sanitizeFileName("photo.jpg"))
        assertNull(VideoPaths.sanitizeFileName("noextension"))
        assertNull(VideoPaths.sanitizeFileName(".mp4"))
        assertNull(VideoPaths.sanitizeFileName("  ???.mp4"))
    }

    @Test fun resolveIdStaysInsideRoot() {
        val root = Files.createTempDirectory("movies").toFile()
        File(root, "sub").mkdirs()
        assertEquals(File(root, "a.mp4").canonicalFile, VideoPaths.resolveId(root, "a.mp4"))
        assertEquals(File(root, "sub/b.mp4").canonicalFile, VideoPaths.resolveId(root, "sub/b.mp4"))
        assertNull(VideoPaths.resolveId(root, "../outside.mp4"))
        assertNull(VideoPaths.resolveId(root, "sub/../../outside.mp4"))
        assertEquals(File(root, "etc/passwd").canonicalFile, VideoPaths.resolveId(root, "/etc/passwd")) // joined under root
        assertNull(VideoPaths.resolveId(root, ""))
        assertNull(VideoPaths.resolveId(root, "."))
    }

    @Test fun idRoundTrips() {
        val root = Files.createTempDirectory("movies").toFile()
        val f = File(root, "sub/c d.mp4")
        assertEquals("sub/c d.mp4", VideoPaths.idOf(root, f))
        assertEquals(f.canonicalFile, VideoPaths.resolveId(root, VideoPaths.idOf(root, f)))
    }

    @Test fun fitsKeepsReserve() {
        val gb = 1024L * 1024 * 1024
        assertTrue(VideoPaths.fits(500L * 1024 * 1024, gb))
        assertFalse(VideoPaths.fits(800L * 1024 * 1024, gb))
        assertFalse(VideoPaths.fits(1, 100L * 1024 * 1024))
        assertFalse(VideoPaths.fits(-1, gb))
    }
}
