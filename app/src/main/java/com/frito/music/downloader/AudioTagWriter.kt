package com.frito.music.downloader

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Escritor ligero y sin dependencias externas de metadatos reales en archivos de audio:
 * - MP3: etiquetas ID3v2.3 (TIT2, TPE1, TALB, TRCK y carátula APIC front-cover).
 * - FLAC: bloques nativos VORBIS_COMMENT y PICTURE (type 3 front-cover).
 * Opera de forma atómica vía archivo temporal para nunca corromper la pista si falla I/O.
 */
object AudioTagWriter {

    data class AudioTags(
        val title: String,
        val artist: String,
        val album: String? = null,
        val trackNumber: Int? = null,
        val coverBytes: ByteArray? = null,
        val coverMimeType: String = "image/jpeg"
    )

    fun writeTags(file: File, tags: AudioTags): Boolean {
        if (!file.exists() || !file.canRead() || !file.canWrite()) return false
        val ext = file.extension.lowercase(Locale.ROOT)
        return runCatching {
            when (ext) {
                "mp3" -> writeMp3Id3v23(file, tags)
                "flac" -> writeFlacTags(file, tags)
                else -> false
            }
        }.getOrDefault(false)
    }

    internal fun writeMp3Id3v23(file: File, tags: AudioTags): Boolean {
        val framesOut = ByteArrayOutputStream()
        fun writeTextFrame(frameId: String, value: String?) {
            val clean = value?.trim().orEmpty()
            if (clean.isEmpty()) return
            val utf16Bytes = clean.toByteArray(StandardCharsets.UTF_16) // incluye BOM FE FF
            val payload = ByteArray(1 + utf16Bytes.size)
            payload[0] = 0x01 // UTF-16 con BOM
            System.arraycopy(utf16Bytes, 0, payload, 1, utf16Bytes.size)
            writeId3v23Frame(framesOut, frameId, payload)
        }

        writeTextFrame("TIT2", tags.title)
        writeTextFrame("TPE1", tags.artist)
        writeTextFrame("TALB", tags.album)
        tags.trackNumber?.takeIf { it > 0 }?.let { writeTextFrame("TRCK", it.toString()) }

        val cover = tags.coverBytes
        if (cover != null && cover.isNotEmpty()) {
            val mimeBytes = tags.coverMimeType.toByteArray(StandardCharsets.ISO_8859_1)
            val apic = ByteArrayOutputStream()
            apic.write(0x00) // ISO-8859-1 description encoding
            apic.write(mimeBytes)
            apic.write(0x00) // MIME terminator
            apic.write(0x03) // Picture type: Cover (front)
            apic.write(0x00) // Empty description terminator
            apic.write(cover)
            writeId3v23Frame(framesOut, "APIC", apic.toByteArray())
        }

        val framesBytes = framesOut.toByteArray()
        val id3Header = ByteArray(10)
        id3Header[0] = 'I'.code.toByte()
        id3Header[1] = 'D'.code.toByte()
        id3Header[2] = '3'.code.toByte()
        id3Header[3] = 0x03 // v2.3
        id3Header[4] = 0x00
        id3Header[5] = 0x00
        encodeSyncSafeInt(framesBytes.size, id3Header, 6)

        val tempFile = File(file.parentFile, "${file.name}.tagtmp")
        try {
            FileInputStream(file).use { input ->
                val prefix = ByteArray(10)
                val readHeader = input.read(prefix)
                var audioStartOffset = 0L
                if (readHeader == 10 &&
                    prefix[0] == 'I'.code.toByte() &&
                    prefix[1] == 'D'.code.toByte() &&
                    prefix[2] == '3'.code.toByte()
                ) {
                    val existingTagSize = decodeSyncSafeInt(prefix, 6)
                    val hasFooter = (prefix[5].toInt() and 0x10) != 0
                    audioStartOffset = 10L + existingTagSize + (if (hasFooter) 10L else 0L)
                }

                FileOutputStream(tempFile).use { out ->
                    out.write(id3Header)
                    out.write(framesBytes)
                    FileInputStream(file).use { rawIn ->
                        if (audioStartOffset > 0L) {
                            skipFully(rawIn, audioStartOffset)
                        }
                        rawIn.copyTo(out, 16 * 1024)
                    }
                }
            }
            return replaceAtomically(tempFile, file)
        } catch (e: Exception) {
            tempFile.delete()
            return false
        }
    }

    internal fun writeFlacTags(file: File, tags: AudioTags): Boolean {
        val tempFile = File(file.parentFile, "${file.name}.tagtmp")
        try {
            FileInputStream(file).use { input ->
                val magic = ByteArray(4)
                if (input.read(magic) != 4 || String(magic, StandardCharsets.US_ASCII) != "fLaC") {
                    return false
                }

                // Leer todos los bloques de metadatos existentes preservando los que no son VORBIS_COMMENT (4) ni PICTURE (6)
                val keptBlocks = mutableListOf<Pair<Int, ByteArray>>()
                var isLast = false
                while (!isLast) {
                    val bHeader = ByteArray(4)
                    if (input.read(bHeader) != 4) return false
                    val first = bHeader[0].toInt() and 0xFF
                    isLast = (first and 0x80) != 0
                    val blockType = first and 0x7F
                    val blockLen = ((bHeader[1].toInt() and 0xFF) shl 16) or
                        ((bHeader[2].toInt() and 0xFF) shl 8) or
                        (bHeader[3].toInt() and 0xFF)
                    val data = ByteArray(blockLen)
                    if (readFully(input, data) != blockLen) return false
                    if (blockType != 4 && blockType != 6) {
                        keptBlocks.add(blockType to data)
                    }
                }

                // Construir VORBIS_COMMENT (type 4)
                val comments = mutableListOf<String>()
                if (tags.title.isNotBlank()) comments.add("TITLE=${tags.title.trim()}")
                if (tags.artist.isNotBlank()) comments.add("ARTIST=${tags.artist.trim()}")
                if (!tags.album.isNullOrBlank()) comments.add("ALBUM=${tags.album.trim()}")
                tags.trackNumber?.takeIf { it > 0 }?.let { comments.add("TRACKNUMBER=$it") }

                val vorbisOut = ByteArrayOutputStream()
                val vendor = "FritoMusic".toByteArray(StandardCharsets.UTF_8)
                writeIntLE(vorbisOut, vendor.size)
                vorbisOut.write(vendor)
                writeIntLE(vorbisOut, comments.size)
                for (c in comments) {
                    val cb = c.toByteArray(StandardCharsets.UTF_8)
                    writeIntLE(vorbisOut, cb.size)
                    vorbisOut.write(cb)
                }
                keptBlocks.add(4 to vorbisOut.toByteArray())

                // Construir PICTURE (type 6) si hay carátula
                val cover = tags.coverBytes
                if (cover != null && cover.isNotEmpty() && cover.size < 12 * 1024 * 1024) {
                    val picOut = ByteArrayOutputStream()
                    val mime = tags.coverMimeType.toByteArray(StandardCharsets.US_ASCII)
                    writeIntBE(picOut, 3) // Front cover
                    writeIntBE(picOut, mime.size)
                    picOut.write(mime)
                    writeIntBE(picOut, 0) // Description length
                    writeIntBE(picOut, 0) // Width
                    writeIntBE(picOut, 0) // Height
                    writeIntBE(picOut, 0) // Depth
                    writeIntBE(picOut, 0) // Colors
                    writeIntBE(picOut, cover.size)
                    picOut.write(cover)
                    keptBlocks.add(6 to picOut.toByteArray())
                }

                FileOutputStream(tempFile).use { out ->
                    out.write(magic)
                    keptBlocks.forEachIndexed { idx, (type, blockData) ->
                        val lastFlag = if (idx == keptBlocks.lastIndex) 0x80 else 0x00
                        out.write(lastFlag or (type and 0x7F))
                        val len = blockData.size
                        out.write((len shr 16) and 0xFF)
                        out.write((len shr 8) and 0xFF)
                        out.write(len and 0xFF)
                        out.write(blockData)
                    }
                    // Copiar todos los frames de audio restantes intactos
                    input.copyTo(out, 16 * 1024)
                }
            }
            return replaceAtomically(tempFile, file)
        } catch (e: Exception) {
            tempFile.delete()
            return false
        }
    }

    private fun writeId3v23Frame(out: ByteArrayOutputStream, id: String, payload: ByteArray) {
        out.write(id.toByteArray(StandardCharsets.ISO_8859_1), 0, 4)
        writeIntBE(out, payload.size)
        out.write(0x00)
        out.write(0x00)
        out.write(payload)
    }

    private fun encodeSyncSafeInt(value: Int, dst: ByteArray, offset: Int) {
        dst[offset] = ((value shr 21) and 0x7F).toByte()
        dst[offset + 1] = ((value shr 14) and 0x7F).toByte()
        dst[offset + 2] = ((value shr 7) and 0x7F).toByte()
        dst[offset + 3] = (value and 0x7F).toByte()
    }

    private fun decodeSyncSafeInt(src: ByteArray, offset: Int): Int {
        return ((src[offset].toInt() and 0x7F) shl 21) or
            ((src[offset + 1].toInt() and 0x7F) shl 14) or
            ((src[offset + 2].toInt() and 0x7F) shl 7) or
            (src[offset + 3].toInt() and 0x7F)
    }

    private fun writeIntBE(out: ByteArrayOutputStream, v: Int) {
        out.write((v shr 24) and 0xFF)
        out.write((v shr 16) and 0xFF)
        out.write((v shr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    private fun writeIntLE(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v shr 8) and 0xFF)
        out.write((v shr 16) and 0xFF)
        out.write((v shr 24) and 0xFF)
    }

    private fun readFully(input: FileInputStream, dst: ByteArray): Int {
        var total = 0
        while (total < dst.size) {
            val r = input.read(dst, total, dst.size - total)
            if (r <= 0) break
            total += r
        }
        return total
    }

    private fun skipFully(input: FileInputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped <= 0L) {
                if (input.read() == -1) break
                remaining--
            } else {
                remaining -= skipped
            }
        }
    }

    private fun replaceAtomically(tempFile: File, targetFile: File): Boolean {
        if (!tempFile.exists() || tempFile.length() == 0L) {
            tempFile.delete()
            return false
        }
        if (targetFile.delete() && tempFile.renameTo(targetFile)) {
            return true
        }
        return runCatching {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
            true
        }.getOrElse {
            tempFile.delete()
            false
        }
    }
}
