package com.deeper.download.engine

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * The one place a download is written to while it runs. It is the final file itself (or the
 * pending entry of it), so nothing has to be copied when the download ends.
 *
 * Writes are positional and safe to call from several threads at once.
 */
interface DownloadTarget : Closeable {
    fun length(): Long

    /** Grows the file (new bytes read as zero) or cuts it. */
    fun setLength(size: Long)

    fun write(buf: ByteArray, count: Int, position: Long)

    /** Pushes written data to storage so a crash does not lose the recorded progress. */
    fun sync()
}

/** A [DownloadTarget] over a channel; used for plain files and for file descriptors from MediaStore. */
class ChannelTarget(
    private val channel: FileChannel,
    private val onClose: () -> Unit = {},
) : DownloadTarget {
    override fun length(): Long = channel.size()

    override fun setLength(size: Long) {
        val current = channel.size()
        when {
            size < current -> channel.truncate(size)
            size > current -> writeFully(ByteBuffer.wrap(ZERO), size - 1)
        }
    }

    override fun write(buf: ByteArray, count: Int, position: Long) {
        writeFully(ByteBuffer.wrap(buf, 0, count), position)
    }

    private fun writeFully(bb: ByteBuffer, position: Long) {
        var pos = position
        while (bb.hasRemaining()) {
            val n = channel.write(bb, pos)
            if (n <= 0) throw IOException("Write made no progress")
            pos += n
        }
    }

    override fun sync() {
        channel.force(false)
    }

    override fun close() {
        try {
            channel.close()
        } finally {
            onClose()
        }
    }

    private companion object {
        val ZERO = ByteArray(1)
    }
}

/** Opens (and creates when missing) a plain file for writing, without cutting what is already there. */
class FileTarget private constructor(private val inner: ChannelTarget) : DownloadTarget by inner {
    companion object {
        fun open(file: File): FileTarget {
            file.parentFile?.mkdirs()
            val raf = RandomAccessFile(file, "rw")
            return FileTarget(ChannelTarget(raf.channel) { raf.close() })
        }
    }
}
