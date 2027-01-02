package app.lawnchair.update

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream

internal object BsdiffPatcher {
    fun apply(oldFile: File, patchFile: File, outputFile: File) {
        val patch = patchFile.readBytes()
        if (patch.size < 32 ||
            !patch.copyOfRange(0, 8).contentEquals("BSDIFF40".toByteArray())
        ) {
            throw IOException("Invalid BSDIFF4 patch")
        }

        val ctrlLength = readSigned64(patch, 8)
        val diffLength = readSigned64(patch, 16)
        val newLength = readSigned64(patch, 24)
        if (ctrlLength < 0 || diffLength < 0 || newLength < 0 ||
            32L + ctrlLength + diffLength > patch.size.toLong()
        ) {
            throw IOException("Invalid BSDIFF4 lengths")
        }

        val ctrlStart = 32L
        val diffStart = ctrlStart + ctrlLength
        val extraStart = diffStart + diffLength
        val old = oldFile.readBytes()
        val control = readBZip2(patch.copyOfRange(ctrlStart.toInt(), diffStart.toInt()))
        val diff = readBZip2(patch.copyOfRange(diffStart.toInt(), extraStart.toInt()))
        val extra = readBZip2(patch.copyOfRange(extraStart.toInt(), patch.size))

        val controlInput = DataInputStream(ByteArrayInputStream(control))
        val diffInput = ByteArrayInputStream(diff)
        val extraInput = ByteArrayInputStream(extra)
        val output = ByteArrayOutputStream(newLength.toInt())
        var oldPosition = 0L
        var diffPosition = 0L

        while (controlInput.available() > 0) {
            val diffCount = controlInput.readLongLittleEndian()
            val extraCount = controlInput.readLongLittleEndian()
            val oldSeek = controlInput.readLongLittleEndian()

            if (diffCount < 0 || extraCount < 0 ||
                diffPosition + diffCount > diff.size.toLong()
            ) {
                throw IOException("Invalid BSDIFF4 control data")
            }

            var i = 0L
            while (i < diffCount) {
                val oldByte = if (oldPosition >= 0 && oldPosition < old.size) {
                    old[oldPosition.toInt()].toInt() and 0xff
                } else {
                    0
                }
                val diffByte = diffInput.read().takeIf { it >= 0 } ?: throw IOException("Truncated diff stream")
                val newByte = (oldByte + diffByte) and 0xff
                output.write(newByte)
                oldPosition++
                diffPosition++
                i++
            }

            if (extraCount > Int.MAX_VALUE ||
                extraInput.available() < extraCount.toInt()
            ) {
                throw IOException("Truncated extra stream")
            }
            val extraBytes = extraInput.readNBytes(extraCount.toInt())
            output.write(extraBytes)
            oldPosition += oldSeek
        }

        if (output.size() != newLength.toInt()) {
            throw IOException("Patched APK size does not match the release manifest")
        }
        val temp = File(outputFile.parentFile, "${outputFile.name}.tmp")
        temp.writeBytes(output.toByteArray())
        if (!temp.renameTo(outputFile)) {
            temp.copyTo(outputFile, overwrite = true)
            temp.delete()
        }
    }

    private fun readBZip2(bytes: ByteArray): ByteArray {
        ByteArrayInputStream(bytes).use { input ->
            BZip2CompressorInputStream(input).use { bz2 ->
                return bz2.readBytes()
            }
        }
    }

    private fun readSigned64(bytes: ByteArray, offset: Int): Long =
        ByteBuffer.wrap(bytes, offset, 8)
            .order(ByteOrder.LITTLE_ENDIAN)
            .long

    private fun DataInputStream.readLongLittleEndian(): Long =
        ByteBuffer.allocate(8)
            .order(ByteOrder.LITTLE_ENDIAN)
            .put(readNBytes(8))
            .getLong(0)
}
