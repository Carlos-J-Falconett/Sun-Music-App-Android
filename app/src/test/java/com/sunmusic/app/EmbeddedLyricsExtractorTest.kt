package com.sunmusic.app

import com.sunmusic.app.core.lyrics.EmbeddedLyricsExtractor
import com.sunmusic.app.core.lyrics.EnhancedLrcParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

class EmbeddedLyricsExtractorTest {

    private fun intToBe4(v: Int): ByteArray = byteArrayOf(
        ((v ushr 24) and 0xFF).toByte(),
        ((v ushr 16) and 0xFF).toByte(),
        ((v ushr 8) and 0xFF).toByte(),
        (v and 0xFF).toByte()
    )

    private fun intToLe4(v: Int): ByteArray = byteArrayOf(
        (v and 0xFF).toByte(),
        ((v ushr 8) and 0xFF).toByte(),
        ((v ushr 16) and 0xFF).toByte(),
        ((v ushr 24) and 0xFF).toByte()
    )

    private fun intToSyncsafe4(v: Int): ByteArray = byteArrayOf(
        ((v ushr 21) and 0x7F).toByte(),
        ((v ushr 14) and 0x7F).toByte(),
        ((v ushr 7) and 0x7F).toByte(),
        (v and 0x7F).toByte()
    )

    @Test
    fun extractsId3v23UsltUnsyncedLyrics() {
        val lyricsBody = "Sunlight across the wooden shelf\nSpinning slow beneath the ring"
        val framePayload = ByteArrayOutputStream().apply {
            write(3) // UTF-8 encoding
            write("eng".toByteArray(StandardCharsets.ISO_8859_1))
            write(0) // empty content descriptor null-terminator
            write(lyricsBody.toByteArray(StandardCharsets.UTF_8))
        }.toByteArray()

        val frame = ByteArrayOutputStream().apply {
            write("USLT".toByteArray(StandardCharsets.ISO_8859_1))
            write(intToBe4(framePayload.size))
            write(byteArrayOf(0, 0)) // flags
            write(framePayload)
        }.toByteArray()

        val mp3Bytes = ByteArrayOutputStream().apply {
            write("ID3".toByteArray(StandardCharsets.ISO_8859_1))
            write(byteArrayOf(3, 0, 0)) // v2.3, flags=0
            write(intToSyncsafe4(frame.size))
            write(frame)
            write(ByteArray(32)) // audio bytes placeholder
        }.toByteArray()

        val extracted = EmbeddedLyricsExtractor.extractFromBytes(mp3Bytes)
        assertEquals(lyricsBody, extracted)
    }

    @Test
    fun extractsId3v23SyltSynchronizedLyricsAsLrc() {
        val framePayload = ByteArrayOutputStream().apply {
            write(3) // UTF-8
            write("eng".toByteArray(StandardCharsets.ISO_8859_1))
            write(2) // millisecond timestamps
            write(1) // lyrics content type
            write(0) // empty descriptor
            write("First line".toByteArray(StandardCharsets.UTF_8))
            write(0)
            write(intToBe4(12_500)) // 00:12.50
            write("Second line".toByteArray(StandardCharsets.UTF_8))
            write(0)
            write(intToBe4(25_000)) // 00:25.00
        }.toByteArray()

        val frame = ByteArrayOutputStream().apply {
            write("SYLT".toByteArray(StandardCharsets.ISO_8859_1))
            write(intToBe4(framePayload.size))
            write(byteArrayOf(0, 0))
            write(framePayload)
        }.toByteArray()

        val mp3Bytes = ByteArrayOutputStream().apply {
            write("ID3".toByteArray(StandardCharsets.ISO_8859_1))
            write(byteArrayOf(3, 0, 0))
            write(intToSyncsafe4(frame.size))
            write(frame)
        }.toByteArray()

        val extracted = EmbeddedLyricsExtractor.extractFromBytes(mp3Bytes)
        assertNotNull(extracted)
        val parsed = EnhancedLrcParser.parse(extracted!!)
        assertTrue(parsed.isSynchronized)
        assertEquals(2, parsed.lines.size)
        assertEquals(12_500L, parsed.lines[0].startMs)
        assertEquals("First line", parsed.lines[0].text)
        assertEquals(25_000L, parsed.lines[1].startMs)
        assertEquals("Second line", parsed.lines[1].text)
    }

    @Test
    fun extractsFlacVorbisCommentLyrics() {
        val vendor = "reference libFLAC".toByteArray(StandardCharsets.UTF_8)
        val comment1 = "ARTIST=Aurora Vale".toByteArray(StandardCharsets.UTF_8)
        val comment2 = "LYRICS=[00:05.00]Hello from FLAC".toByteArray(StandardCharsets.UTF_8)

        val vorbisPayload = ByteArrayOutputStream().apply {
            write(intToLe4(vendor.size))
            write(vendor)
            write(intToLe4(2))
            write(intToLe4(comment1.size))
            write(comment1)
            write(intToLe4(comment2.size))
            write(comment2)
        }.toByteArray()

        val flacBytes = ByteArrayOutputStream().apply {
            write("fLaC".toByteArray(StandardCharsets.ISO_8859_1))
            // Last metadata block (0x80) | VORBIS_COMMENT (4)
            write(0x84)
            write((vorbisPayload.size ushr 16) and 0xFF)
            write((vorbisPayload.size ushr 8) and 0xFF)
            write(vorbisPayload.size and 0xFF)
            write(vorbisPayload)
        }.toByteArray()

        val extracted = EmbeddedLyricsExtractor.extractFromBytes(flacBytes)
        assertEquals("[00:05.00]Hello from FLAC", extracted)
    }

    @Test
    fun extractsMp4CopyrightLyrAtom() {
        fun atom(typeBytes: ByteArray, content: ByteArray): ByteArray = ByteArrayOutputStream().apply {
            write(intToBe4(8 + content.size))
            write(typeBytes)
            write(content)
        }.toByteArray()

        val lyricsUtf8 = "Echoes in the M4A atom".toByteArray(StandardCharsets.UTF_8)
        val dataContent = ByteArrayOutputStream().apply {
            write(intToBe4(1)) // UTF-8 data type
            write(intToBe4(0)) // locale
            write(lyricsUtf8)
        }.toByteArray()
        val dataAtom = atom("data".toByteArray(StandardCharsets.ISO_8859_1), dataContent)
        val lyrAtom = atom(byteArrayOf(0xA9.toByte(), 'l'.code.toByte(), 'y'.code.toByte(), 'r'.code.toByte()), dataAtom)
        val ilstAtom = atom("ilst".toByteArray(StandardCharsets.ISO_8859_1), lyrAtom)
        val metaContent = ByteArrayOutputStream().apply {
            write(intToBe4(0)) // FullBox version + flags
            write(ilstAtom)
        }.toByteArray()
        val metaAtom = atom("meta".toByteArray(StandardCharsets.ISO_8859_1), metaContent)
        val udtaAtom = atom("udta".toByteArray(StandardCharsets.ISO_8859_1), metaAtom)
        val moovAtom = atom("moov".toByteArray(StandardCharsets.ISO_8859_1), udtaAtom)
        val ftypAtom = atom("ftyp".toByteArray(StandardCharsets.ISO_8859_1), "M4A ".toByteArray(StandardCharsets.ISO_8859_1))

        val mp4Bytes = ftypAtom + moovAtom
        assertEquals("Echoes in the M4A atom", EmbeddedLyricsExtractor.extractFromBytes(mp4Bytes))
    }
}
