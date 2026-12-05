package com.sunmusic.app.core.lyrics

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Pure-Kotlin embedded lyrics tag extractor supporting:
 * - ID3v2.3 / ID3v2.4 `USLT` (unsynchronized) & `SYLT` (synchronized -> LRC) frames (MP3 / AIFF / WAV)
 * - FLAC `VORBIS_COMMENT` metadata blocks (`SYNCEDLYRICS`, `SYNCHRONISEDLYRICS`, `LYRICS`, `UNSYNCEDLYRICS`, `UNSYNCHRONISEDLYRICS`)
 * - MP4 / M4A / ALAC `moov -> udta -> meta -> ilst -> ©lyr` atoms (including non-fast-start files with `moov` after `mdat`)
 *
 * Strictly bounded in memory so large lossless files are never loaded in full.
 */
object EmbeddedLyricsExtractor {

    private const val MAX_SCAN_BYTES = 4 * 1024 * 1024 // 4 MB header/tag scan budget

    private val KNOWN_MP4_META_CHILDREN = setOf(
        "hdlr", "ilst", "keys", "free", "skip", "mhdr", "dinf", "pitm", "iinf", "iloc"
    )

    fun extractFromFile(file: File): String? {
        if (!file.exists() || !file.isFile || !file.canRead() || file.length() <= 16L) return null
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val fileLen = raf.length()
                if (fileLen <= 16L) return@use null
                val magic = ByteArray(16)
                raf.readFully(magic)

                // 1. ID3v2 header at start of file ("ID3")
                if (magic[0] == 'I'.code.toByte() && magic[1] == 'D'.code.toByte() && magic[2] == '3'.code.toByte()) {
                    extractId3v2FromRaf(raf, magic, fileLen)?.let { return@use it }
                }

                // 2. FLAC stream marker ("fLaC") — seek past huge PICTURE blocks without loading them
                if (magic[0] == 'f'.code.toByte() && magic[1] == 'L'.code.toByte() &&
                    magic[2] == 'a'.code.toByte() && magic[3] == 'C'.code.toByte()
                ) {
                    extractFlacFromRaf(raf, fileLen)?.let { return@use it }
                }

                // 3. MP4 / M4A / ALAC container ("ftyp" at offset 4) — seek past huge mdat atoms
                if (magic[4] == 'f'.code.toByte() && magic[5] == 't'.code.toByte() &&
                    magic[6] == 'y'.code.toByte() && magic[7] == 'p'.code.toByte()
                ) {
                    findMp4LyricsInRaf(raf, 0L, fileLen, depth = 0)?.let { return@use it }
                }

                null
            }
        }.getOrNull()
    }

    fun extractFromInputStream(input: InputStream): String? = runCatching {
        val buf = readBounded(input, MAX_SCAN_BYTES)
        if (buf.size < 16) return@runCatching null
        extractFromBytes(buf)
    }.getOrNull()

    fun extractFromBytes(data: ByteArray): String? = runCatching {
        if (data.size < 16) return@runCatching null
        // 1. ID3v2 header at start of file ("ID3")
        if (data[0] == 'I'.code.toByte() && data[1] == 'D'.code.toByte() && data[2] == '3'.code.toByte()) {
            parseId3v2(data)?.let { return@runCatching it }
        }
        // 2. FLAC stream marker ("fLaC")
        if (data[0] == 'f'.code.toByte() && data[1] == 'L'.code.toByte() &&
            data[2] == 'a'.code.toByte() && data[3] == 'C'.code.toByte()
        ) {
            parseFlacVorbisLyrics(data)?.let { return@runCatching it }
        }
        // 3. MP4 / M4A / ALAC container ("ftyp" at offset 4)
        if (data[4] == 'f'.code.toByte() && data[5] == 't'.code.toByte() &&
            data[6] == 'y'.code.toByte() && data[7] == 'p'.code.toByte()
        ) {
            parseMp4LyricsAtom(data)?.let { return@runCatching it }
        }
        null
    }.getOrNull()

    private fun readBounded(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream(minOf(maxBytes, 65536))
        val chunk = ByteArray(16 * 1024)
        var total = 0
        while (total < maxBytes) {
            val toRead = minOf(chunk.size, maxBytes - total)
            val n = input.read(chunk, 0, toRead)
            if (n <= 0) break
            out.write(chunk, 0, n)
            total += n
        }
        return out.toByteArray()
    }

    // -------------------------------------------------------------------------
    // ID3v2.3 / ID3v2.4 (`USLT` & `SYLT`)
    // -------------------------------------------------------------------------
    private fun extractId3v2FromRaf(raf: RandomAccessFile, magic: ByteArray, fileLen: Long): String? {
        val majorVersion = magic[3].toInt() and 0xFF
        if (majorVersion != 3 && majorVersion != 4) return null
        val flags = magic[5].toInt() and 0xFF
        val tagUnsync = (flags and 0x80) != 0
        val tagSize = readSyncsafeInt(magic, 6)
        val tagEnd = minOf(fileLen, 10L + tagSize.toLong())
        if (tagEnd <= 10L) return null

        // Small/typical ID3 tags: read only the exact tag size (often a few KB instead of 4 MB)
        if (tagEnd <= MAX_SCAN_BYTES.toLong()) {
            val buf = ByteArray(tagEnd.toInt())
            raf.seek(0L)
            raf.readFully(buf)
            return parseId3v2(buf)
        }

        // Large ID3v2.3 tag with tag-level unsync requires linear scan of the prefix
        if (majorVersion == 3 && tagUnsync) {
            val buf = ByteArray(MAX_SCAN_BYTES)
            raf.seek(0L)
            raf.readFully(buf)
            return parseId3v2(buf)
        }

        // Large ID3 tag (e.g., huge APIC cover art): walk frames via RandomAccessFile, skipping non-lyrics frames
        var pos = 10L
        if ((flags and 0x40) != 0 && 4L <= tagEnd - pos) {
            val extBuf = ByteArray(4)
            raf.seek(pos)
            raf.readFully(extBuf)
            val extAdvance = if (majorVersion == 4) {
                val s = readSyncsafeInt(extBuf, 0).toLong()
                if (s < 4L || s > tagEnd - pos) return null
                s
            } else {
                val s = readBigEndianUInt(extBuf, 0)
                if (s > tagEnd - pos - 4L) return null
                4L + s
            }
            pos += extAdvance
        }

        val frameHeader = ByteArray(10)
        var unsyncedFallback: String? = null
        while (10L <= tagEnd - pos) {
            raf.seek(pos)
            raf.readFully(frameHeader)
            if (frameHeader[0] == 0.toByte()) break
            val frameId = String(frameHeader, 0, 4, StandardCharsets.ISO_8859_1)
            val frameSizeLong = if (majorVersion == 4) {
                readSyncsafeInt(frameHeader, 4).toLong()
            } else {
                readBigEndianUInt(frameHeader, 4)
            }
            val flag1 = frameHeader[9].toInt() and 0xFF
            pos += 10L
            if (frameSizeLong == 0L) continue
            if (frameSizeLong < 0L || frameSizeLong > tagEnd - pos) break

            if ((frameId == "SYLT" || (frameId == "USLT" && unsyncedFallback == null)) &&
                frameSizeLong <= MAX_SCAN_BYTES.toLong()
            ) {
                val payload = ByteArray(frameSizeLong.toInt())
                raf.readFully(payload)
                val decoded = decodeId3Frame(
                    frameId = frameId,
                    majorVersion = majorVersion,
                    tagUnsync = tagUnsync,
                    flag1 = flag1,
                    data = payload,
                    offset = 0,
                    length = payload.size
                )
                if (frameId == "SYLT" && decoded != null) return decoded
                if (frameId == "USLT" && unsyncedFallback == null) unsyncedFallback = decoded
            }
            pos += frameSizeLong
        }
        return unsyncedFallback
    }

    private fun parseId3v2(data: ByteArray): String? {
        if (data.size < 10) return null
        val majorVersion = data[3].toInt() and 0xFF
        if (majorVersion != 3 && majorVersion != 4) return null
        val flags = data[5].toInt() and 0xFF
        val tagUnsync = (flags and 0x80) != 0
        val tagSize = readSyncsafeInt(data, 6)
        val rawTagEnd = 10 + minOf(tagSize, data.size - 10)
        if (rawTagEnd <= 10) return null

        // In ID3v2.3, tag-level unsynchronisation applies across the entire tag body (including frame headers).
        // In ID3v2.4, unsynchronisation is applied per-frame (never to frame headers).
        val body: ByteArray
        var pos: Int
        val tagEnd: Int
        if (majorVersion == 3 && tagUnsync) {
            body = deUnsynchronise(data, 10, rawTagEnd - 10)
            pos = 0
            tagEnd = body.size
        } else {
            body = data
            pos = 10
            tagEnd = rawTagEnd
        }

        // Skip optional extended header (using subtraction bounds checks to avoid 32-bit overflow)
        if ((flags and 0x40) != 0 && 4 <= tagEnd - pos) {
            if (majorVersion == 4) {
                val extSize = readSyncsafeInt(body, pos)
                if (extSize < 4 || extSize > tagEnd - pos) return null
                pos += extSize
            } else {
                val extSize = readBigEndianUInt(body, pos)
                if (extSize > (tagEnd - pos - 4).toLong()) return null
                pos += 4 + extSize.toInt()
            }
        }

        var unsyncedFallback: String? = null
        while (10 <= tagEnd - pos) {
            if (body[pos] == 0.toByte()) break
            val frameId = String(body, pos, 4, StandardCharsets.ISO_8859_1)
            val frameSizeLong = if (majorVersion == 4) {
                readSyncsafeInt(body, pos + 4).toLong()
            } else {
                readBigEndianUInt(body, pos + 4)
            }
            val flag1 = body[pos + 9].toInt() and 0xFF
            pos += 10

            // Skip zero-length frames cleanly rather than terminating the tag scan
            if (frameSizeLong == 0L) continue
            if (frameSizeLong < 0L || frameSizeLong > (tagEnd - pos).toLong()) break
            val frameSize = frameSizeLong.toInt()

            when (frameId) {
                "SYLT" -> {
                    decodeId3Frame(frameId, majorVersion, tagUnsync, flag1, body, pos, frameSize)?.let { return it }
                }
                "USLT" -> {
                    if (unsyncedFallback == null) {
                        unsyncedFallback = decodeId3Frame(frameId, majorVersion, tagUnsync, flag1, body, pos, frameSize)
                    }
                }
            }
            pos += frameSize
        }
        return unsyncedFallback
    }

    private fun decodeId3Frame(
        frameId: String,
        majorVersion: Int,
        tagUnsync: Boolean,
        flag1: Int,
        data: ByteArray,
        offset: Int,
        length: Int
    ): String? {
        if (length <= 0) return null

        val frameBytes: ByteArray
        var innerOffset: Int
        val innerEnd: Int

        if (majorVersion == 3) {
            // ID3v2.3 format flags byte 2: bit 7 = compression, bit 6 = encryption, bit 5 = grouping identity
            if ((flag1 and 0x80) != 0 || (flag1 and 0x40) != 0) return null
            frameBytes = data
            innerOffset = offset
            innerEnd = offset + length
            if ((flag1 and 0x20) != 0) {
                if (1 > innerEnd - innerOffset) return null
                innerOffset += 1
            }
        } else {
            // ID3v2.4 format flags byte 2:
            // bit 6 (0x40) = grouping identity (1 byte)
            // bit 3 (0x08) = compression
            // bit 2 (0x04) = encryption
            // bit 1 (0x02) = unsynchronisation
            // bit 0 (0x01) = data length indicator (4 bytes)
            if ((flag1 and 0x08) != 0 || (flag1 and 0x04) != 0) return null
            val needsUnsync = tagUnsync || ((flag1 and 0x02) != 0)
            if (needsUnsync) {
                frameBytes = deUnsynchronise(data, offset, length)
                innerOffset = 0
                innerEnd = frameBytes.size
            } else {
                frameBytes = data
                innerOffset = offset
                innerEnd = offset + length
            }
            if ((flag1 and 0x40) != 0) {
                if (1 > innerEnd - innerOffset) return null
                innerOffset += 1
            }
            if ((flag1 and 0x01) != 0) {
                if (4 > innerEnd - innerOffset) return null
                innerOffset += 4
            }
        }

        val innerLen = innerEnd - innerOffset
        if (innerLen <= 0) return null
        return when (frameId) {
            "SYLT" -> decodeSyltFrame(frameBytes, innerOffset, innerLen)
            "USLT" -> decodeUsltFrame(frameBytes, innerOffset, innerLen)
            else -> null
        }
    }

    private fun deUnsynchronise(data: ByteArray, offset: Int, length: Int): ByteArray {
        val out = ByteArrayOutputStream(length)
        var i = offset
        val end = offset + length
        while (i < end) {
            val b = data[i].toInt() and 0xFF
            out.write(b)
            if (b == 0xFF && i + 1 < end && data[i + 1] == 0.toByte()) {
                i += 2
            } else {
                i += 1
            }
        }
        return out.toByteArray()
    }

    private fun decodeUsltFrame(data: ByteArray, offset: Int, length: Int): String? {
        if (length < 5) return null
        val encoding = data[offset].toInt() and 0xFF
        // Bytes offset+1..offset+3 are 3-char ISO-639-2 language code
        val payloadStart = offset + 4
        val payloadEnd = offset + length
        val isTwoByteNull = encoding == 1 || encoding == 2
        val descEnd = findNullTerminator(data, payloadStart, payloadEnd, isTwoByteNull)
        val inheritedUtf16 = if (encoding == 1 && descEnd > payloadStart) {
            detectBomCharset(data, payloadStart, descEnd - payloadStart)
        } else {
            null
        }
        val textStart = if (descEnd >= 0) descEnd + (if (isTwoByteNull) 2 else 1) else payloadStart
        if (textStart >= payloadEnd) return null
        return decodeId3Text(data, textStart, payloadEnd - textStart, encoding, inheritedUtf16)
            .trim()
            .takeIf { it.isNotEmpty() }
    }

    private fun decodeSyltFrame(data: ByteArray, offset: Int, length: Int): String? {
        if (length < 8) return null
        val encoding = data[offset].toInt() and 0xFF
        // offset+1..offset+3: language; offset+4: timestamp format (2 = ms); offset+5: content type (1 = lyrics, 2 = transcription)
        val tsFormat = data[offset + 4].toInt() and 0xFF
        if (tsFormat != 2) return null // Only millisecond timestamps map cleanly to LRC
        val contentType = data[offset + 5].toInt() and 0xFF
        if (contentType != 1 && contentType != 2) return null

        val isTwoByteNull = encoding == 1 || encoding == 2
        val end = offset + length
        val descEnd = findNullTerminator(data, offset + 6, end, isTwoByteNull)
        var utf16Charset: Charset? = if (encoding == 1 && descEnd > offset + 6) {
            detectBomCharset(data, offset + 6, descEnd - (offset + 6))
        } else {
            null
        }
        var pos = if (descEnd >= 0) descEnd + (if (isTwoByteNull) 2 else 1) else offset + 6

        val lines = mutableListOf<Pair<Long, String>>()
        while (pos < end) {
            val term = findNullTerminator(data, pos, end, isTwoByteNull)
            if (term < 0) break
            if (encoding == 1) {
                detectBomCharset(data, pos, term - pos)?.let { utf16Charset = it }
            }
            val rawText = decodeId3Text(data, pos, term - pos, encoding, utf16Charset)
            val tsPos = term + (if (isTwoByteNull) 2 else 1)
            if (4 > end - tsPos) break
            val ms = readBigEndianUInt(data, tsPos)
            for (subLine in rawText.split("\r\n", "\n", "\r")) {
                val cleaned = subLine.trim()
                if (cleaned.isNotEmpty()) {
                    lines += ms to cleaned
                }
            }
            pos = tsPos + 4
        }
        if (lines.isEmpty()) return null
        return buildString {
            lines.sortedBy { it.first }.forEach { (ms, text) ->
                val totalSec = ms / 1000L
                val mins = (totalSec / 60L).toString().padStart(2, '0')
                val secs = (totalSec % 60L).toString().padStart(2, '0')
                val centis = ((ms % 1000L) / 10L).toString().padStart(2, '0')
                appendLine("[$mins:$secs.$centis]$text")
            }
        }.trim()
    }

    private fun findNullTerminator(data: ByteArray, start: Int, end: Int, twoBytes: Boolean): Int {
        if (!twoBytes) {
            for (i in start until end) {
                if (data[i] == 0.toByte()) return i
            }
            return -1
        }
        var i = start
        while (i + 1 < end) {
            if (data[i] == 0.toByte() && data[i + 1] == 0.toByte()) return i
            i += 2
        }
        return -1
    }

    private fun detectBomCharset(data: ByteArray, offset: Int, length: Int): Charset? {
        if (length < 2) return null
        val b0 = data[offset].toInt() and 0xFF
        val b1 = data[offset + 1].toInt() and 0xFF
        return when {
            b0 == 0xFF && b1 == 0xFE -> StandardCharsets.UTF_16LE
            b0 == 0xFE && b1 == 0xFF -> StandardCharsets.UTF_16BE
            else -> null
        }
    }

    private fun decodeId3Text(
        data: ByteArray,
        offset: Int,
        length: Int,
        encoding: Int,
        inheritedUtf16Charset: Charset? = null
    ): String {
        if (length <= 0) return ""
        if (encoding == 1) {
            val bomCharset = detectBomCharset(data, offset, length)
            return if (bomCharset != null) {
                if (length <= 2) "" else String(data, offset + 2, length - 2, bomCharset)
            } else {
                String(data, offset, length, inheritedUtf16Charset ?: StandardCharsets.UTF_16BE)
            }.trimStart('\uFEFF').trimEnd('\u0000')
        }
        val charset: Charset = when (encoding) {
            0 -> StandardCharsets.ISO_8859_1
            2 -> StandardCharsets.UTF_16BE
            3 -> StandardCharsets.UTF_8
            else -> StandardCharsets.UTF_8
        }
        return String(data, offset, length, charset).trimStart('\uFEFF').trimEnd('\u0000')
    }

    // -------------------------------------------------------------------------
    // FLAC Vorbis Comment (`SYNCEDLYRICS` / `SYNCHRONISEDLYRICS` / `LYRICS` / `UNSYNCEDLYRICS` / `UNSYNCHRONISEDLYRICS`)
    // -------------------------------------------------------------------------
    private fun extractFlacFromRaf(raf: RandomAccessFile, fileLen: Long): String? {
        var pos = 4L
        var fallback: String? = null
        val header = ByteArray(4)
        while (4L <= fileLen - pos) {
            raf.seek(pos)
            raf.readFully(header)
            val firstByte = header[0].toInt() and 0xFF
            val isLast = (firstByte and 0x80) != 0
            val blockType = firstByte and 0x7F
            val blockLen = ((header[1].toInt() and 0xFF) shl 16) or
                ((header[2].toInt() and 0xFF) shl 8) or
                (header[3].toInt() and 0xFF)
            pos += 4L
            if (blockLen.toLong() > fileLen - pos) break

            if (blockType == 4 && blockLen in 1..MAX_SCAN_BYTES) { // VORBIS_COMMENT
                val blockBytes = ByteArray(blockLen)
                raf.readFully(blockBytes)
                val (synced, unsynced) = parseFlacVorbisCommentBlock(blockBytes, 0, blockBytes.size)
                if (synced != null) return synced
                if (fallback == null && unsynced != null) fallback = unsynced
            }
            pos += blockLen.toLong()
            if (isLast) break
        }
        return fallback
    }

    private fun parseFlacVorbisLyrics(data: ByteArray): String? {
        var pos = 4
        var fallback: String? = null
        while (4 <= data.size - pos) {
            val header = data[pos].toInt() and 0xFF
            val isLast = (header and 0x80) != 0
            val blockType = header and 0x7F
            val blockLen = ((data[pos + 1].toInt() and 0xFF) shl 16) or
                ((data[pos + 2].toInt() and 0xFF) shl 8) or
                (data[pos + 3].toInt() and 0xFF)
            pos += 4
            if (blockLen > data.size - pos) break

            if (blockType == 4) { // VORBIS_COMMENT
                val (synced, unsynced) = parseFlacVorbisCommentBlock(data, pos, pos + blockLen)
                if (synced != null) return synced
                if (fallback == null && unsynced != null) fallback = unsynced
            }
            pos += blockLen
            if (isLast) break
        }
        return fallback
    }

    private fun parseFlacVorbisCommentBlock(data: ByteArray, start: Int, blockEnd: Int): Pair<String?, String?> {
        var cur = start
        var fallback: String? = null
        if (4 > blockEnd - cur) return null to null
        val vendorLen = readLittleEndianUInt(data, cur)
        cur += 4
        if (vendorLen > (blockEnd - cur).toLong()) return null to null
        cur += vendorLen.toInt()

        if (4 > blockEnd - cur) return null to null
        val count = readLittleEndianUInt(data, cur).coerceAtMost(2000L).toInt()
        cur += 4
        for (i in 0 until count) {
            if (4 > blockEnd - cur) break
            val lenLong = readLittleEndianUInt(data, cur)
            cur += 4
            if (lenLong == 0L) continue
            if (lenLong > (blockEnd - cur).toLong()) break
            val len = lenLong.toInt()
            val entry = String(data, cur, len, StandardCharsets.UTF_8)
            cur += len
            val eqIdx = entry.indexOf('=')
            if (eqIdx > 0) {
                val key = entry.substring(0, eqIdx).trim().uppercase(Locale.US)
                val value = entry.substring(eqIdx + 1).trim()
                if (value.isNotEmpty()) {
                    if (key == "SYNCEDLYRICS" || key == "SYNCHRONISEDLYRICS") {
                        return value to fallback
                    }
                    if (key == "LYRICS" || key == "UNSYNCEDLYRICS" || key == "UNSYNCHRONISEDLYRICS") {
                        if (fallback == null) fallback = value
                    }
                }
            }
        }
        return null to fallback
    }

    // -------------------------------------------------------------------------
    // MP4 / M4A / ALAC (`moov` -> `udta` -> `meta` -> `ilst` -> `©lyr` -> `data`)
    // -------------------------------------------------------------------------
    private fun findMp4LyricsInRaf(raf: RandomAccessFile, start: Long, end: Long, depth: Int): String? {
        if (depth > 8) return null
        var pos = start
        val header = ByteArray(8)
        val extSizeBuf = ByteArray(8)

        while (8L <= end - pos) {
            raf.seek(pos)
            raf.readFully(header)
            val rawSizeU = readBigEndianUInt(header, 0)
            val remaining = end - pos
            val headerLen: Long
            val atomSize: Long
            when {
                rawSizeU == 0L -> {
                    headerLen = 8L
                    atomSize = remaining
                }
                rawSizeU == 1L -> {
                    if (remaining < 16L) break
                    raf.readFully(extSizeBuf)
                    val extSize = readBigEndianLong(extSizeBuf, 0)
                    if (extSize < 16L) break
                    headerLen = 16L
                    atomSize = minOf(extSize, remaining)
                }
                rawSizeU >= 8L -> {
                    headerLen = 8L
                    atomSize = minOf(rawSizeU, remaining)
                }
                else -> break
            }
            val atomEnd = pos + atomSize
            if (atomEnd < pos + headerLen) break
            if (atomEnd == pos + headerLen) {
                pos = atomEnd
                continue
            }

            val b0 = header[4].toInt() and 0xFF
            val b1 = header[5].toInt() and 0xFF
            val b2 = header[6].toInt() and 0xFF
            val b3 = header[7].toInt() and 0xFF

            // Check for ©lyr (0xA9, 'l', 'y', 'r')
            if (b0 == 0xA9 && b1 == 'l'.code && b2 == 'y'.code && b3 == 'r'.code) {
                val payloadLen = atomEnd - (pos + headerLen)
                if (payloadLen in 1L..MAX_SCAN_BYTES.toLong()) {
                    val payload = ByteArray(payloadLen.toInt())
                    raf.seek(pos + headerLen)
                    raf.readFully(payload)
                    extractMp4DataAtomText(payload, 0, payload.size)?.let { return it }
                }
            }

            val name = String(header, 4, 4, StandardCharsets.ISO_8859_1)
            when (name) {
                "moov", "udta", "ilst" -> {
                    findMp4LyricsInRaf(raf, pos + headerLen, atomEnd, depth + 1)?.let { return it }
                }
                "meta" -> {
                    val contentStart = pos + headerLen
                    val fullBoxChildStart = contentStart + 4L
                    val isoFirst = fullBoxChildStart < atomEnd && isKnownMetaChildInRaf(raf, fullBoxChildStart, atomEnd)
                    val qtFirst = !isoFirst && isKnownMetaChildInRaf(raf, contentStart, atomEnd)
                    if (qtFirst) {
                        findMp4LyricsInRaf(raf, contentStart, atomEnd, depth + 1)?.let { return it }
                    } else {
                        if (fullBoxChildStart < atomEnd) {
                            findMp4LyricsInRaf(raf, fullBoxChildStart, atomEnd, depth + 1)?.let { return it }
                        }
                        if (!isoFirst) {
                            findMp4LyricsInRaf(raf, contentStart, atomEnd, depth + 1)?.let { return it }
                        }
                    }
                }
            }
            pos = atomEnd
        }
        return null
    }

    private fun isKnownMetaChildInRaf(raf: RandomAccessFile, offset: Long, end: Long): Boolean {
        if (8L > end - offset) return false
        val probe = ByteArray(8)
        raf.seek(offset)
        raf.readFully(probe)
        val childSize = readBigEndianUInt(probe, 0)
        val validSize = childSize == 0L || (childSize >= 8L && childSize <= end - offset) ||
            (childSize == 1L && 16L <= end - offset)
        if (!validSize) return false
        val childName = String(probe, 4, 4, StandardCharsets.ISO_8859_1)
        return childName in KNOWN_MP4_META_CHILDREN
    }

    private fun parseMp4LyricsAtom(data: ByteArray): String? {
        return findMp4LyricsRecursive(data, 0, data.size, depth = 0)
    }

    private fun findMp4LyricsRecursive(data: ByteArray, start: Int, end: Int, depth: Int): String? {
        if (depth > 8) return null
        var pos = start
        while (8 <= end - pos) {
            val rawSizeU = readBigEndianUInt(data, pos)
            val remaining = (end - pos).toLong()
            val headerLen: Int
            val atomSizeLong: Long
            when {
                rawSizeU == 0L -> {
                    headerLen = 8
                    atomSizeLong = remaining
                }
                rawSizeU == 1L -> {
                    if (remaining < 16L) break
                    val extSize = readBigEndianLong(data, pos + 8)
                    if (extSize < 16L) break
                    headerLen = 16
                    atomSizeLong = minOf(extSize, remaining)
                }
                rawSizeU >= 8L -> {
                    headerLen = 8
                    atomSizeLong = minOf(rawSizeU, remaining)
                }
                else -> break
            }
            val atomEnd = pos + atomSizeLong.toInt()
            if (atomEnd < pos + headerLen) break
            // Empty 8-byte boxes (e.g., `free` / `skip`) should be skipped, not abort traversal
            if (atomEnd == pos + headerLen) {
                pos = atomEnd
                continue
            }

            val b0 = data[pos + 4].toInt() and 0xFF
            val b1 = data[pos + 5].toInt() and 0xFF
            val b2 = data[pos + 6].toInt() and 0xFF
            val b3 = data[pos + 7].toInt() and 0xFF

            // Check for ©lyr (0xA9, 'l', 'y', 'r')
            if (b0 == 0xA9 && b1 == 'l'.code && b2 == 'y'.code && b3 == 'r'.code) {
                extractMp4DataAtomText(data, pos + headerLen, atomEnd)?.let { return it }
            }

            val name = String(data, pos + 4, 4, StandardCharsets.ISO_8859_1)
            when (name) {
                "moov", "udta", "ilst" -> {
                    findMp4LyricsRecursive(data, pos + headerLen, atomEnd, depth + 1)?.let { return it }
                }
                "meta" -> {
                    // ISO BMFF `meta` is a FullBox (+4 bytes version/flags); QuickTime `meta` has direct children
                    val contentStart = pos + headerLen
                    val fullBoxChildStart = contentStart + 4
                    val isoFirst = fullBoxChildStart < atomEnd && isKnownMetaChild(data, fullBoxChildStart, atomEnd)
                    val qtFirst = !isoFirst && isKnownMetaChild(data, contentStart, atomEnd)
                    if (qtFirst) {
                        findMp4LyricsRecursive(data, contentStart, atomEnd, depth + 1)?.let { return it }
                    } else {
                        if (fullBoxChildStart < atomEnd) {
                            findMp4LyricsRecursive(data, fullBoxChildStart, atomEnd, depth + 1)?.let { return it }
                        }
                        if (!isoFirst) {
                            findMp4LyricsRecursive(data, contentStart, atomEnd, depth + 1)?.let { return it }
                        }
                    }
                }
            }
            pos = atomEnd
        }
        return null
    }

    private fun isKnownMetaChild(data: ByteArray, offset: Int, end: Int): Boolean {
        if (8 > end - offset) return false
        val childSize = readBigEndianUInt(data, offset)
        val remaining = (end - offset).toLong()
        val validSize = childSize == 0L || (childSize >= 8L && childSize <= remaining) ||
            (childSize == 1L && remaining >= 16L)
        if (!validSize) return false
        val childName = String(data, offset + 4, 4, StandardCharsets.ISO_8859_1)
        return childName in KNOWN_MP4_META_CHILDREN
    }

    private fun extractMp4DataAtomText(data: ByteArray, start: Int, end: Int): String? {
        var pos = start
        while (8 <= end - pos) {
            val rawSizeU = readBigEndianUInt(data, pos)
            val remaining = (end - pos).toLong()
            val headerLen: Int
            val atomSizeLong: Long
            when {
                rawSizeU == 0L -> {
                    headerLen = 8
                    atomSizeLong = remaining
                }
                rawSizeU == 1L -> {
                    if (remaining < 16L) break
                    val extSize = readBigEndianLong(data, pos + 8)
                    if (extSize < 16L || extSize > remaining) break
                    headerLen = 16
                    atomSizeLong = extSize
                }
                rawSizeU >= 8L -> {
                    if (rawSizeU > remaining) break
                    headerLen = 8
                    atomSizeLong = rawSizeU
                }
                else -> break
            }
            val atomEnd = pos + atomSizeLong.toInt()
            if (atomEnd < pos + headerLen) break
            if (atomEnd == pos + headerLen) {
                pos = atomEnd
                continue
            }

            val type = String(data, pos + 4, 4, StandardCharsets.ISO_8859_1)
            if (type == "data" && 8 <= atomEnd - (pos + headerLen)) {
                val dataType = readBigEndianInt(data, pos + headerLen) and 0x00FFFFFF
                val textStart = pos + headerLen + 8 // header + 4-byte type indicator + 4-byte locale
                val textLen = atomEnd - textStart
                if (textLen > 0) {
                    val charset = if (dataType == 2) StandardCharsets.UTF_16BE else StandardCharsets.UTF_8
                    val text = String(data, textStart, textLen, charset).trim()
                    if (text.isNotEmpty()) return text
                }
            }
            pos = atomEnd
        }
        return null
    }

    private fun readSyncsafeInt(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0x7F) shl 21) or
            ((data[offset + 1].toInt() and 0x7F) shl 14) or
            ((data[offset + 2].toInt() and 0x7F) shl 7) or
            (data[offset + 3].toInt() and 0x7F)

    private fun readBigEndianInt(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 24) or
            ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or
            (data[offset + 3].toInt() and 0xFF)

    private fun readBigEndianUInt(data: ByteArray, offset: Int): Long =
        readBigEndianInt(data, offset).toLong() and 0xFFFFFFFFL

    private fun readBigEndianLong(data: ByteArray, offset: Int): Long {
        val hi = readBigEndianUInt(data, offset)
        val lo = readBigEndianUInt(data, offset + 4)
        return (hi shl 32) or lo
    }

    private fun readLittleEndianUInt(data: ByteArray, offset: Int): Long =
        ((data[offset].toLong() and 0xFFL)) or
            ((data[offset + 1].toLong() and 0xFFL) shl 8) or
            ((data[offset + 2].toLong() and 0xFFL) shl 16) or
            ((data[offset + 3].toLong() and 0xFFL) shl 24)
}
