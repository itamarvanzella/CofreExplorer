package com.cofre.explorer.vault

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import com.cofre.explorer.security.VaultRandomAccessReader
import java.io.IOException
import kotlin.math.min

/**
 * Media3 ExoPlayer DataSource streaming directly from AES-256-GCM chunks in RAM
 * with O(1) random-access seeking and zero decrypted temp files on disk.
 */
@OptIn(UnstableApi::class)
class VaultExoDataSource(
    private val readerFactory: () -> VaultRandomAccessReader
) : BaseDataSource(/* isNetwork = */ false) {

    private var reader: VaultRandomAccessReader? = null
    private var currentUri: Uri? = null
    private var position: Long = 0L
    private var bytesRemaining: Long = C.LENGTH_UNSET.toLong()
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        try {
            currentUri = dataSpec.uri
            transferInitializing(dataSpec)

            val activeReader = readerFactory()
            reader = activeReader

            val totalSize = activeReader.plaintextSize
            if (dataSpec.position > totalSize) {
                throw IOException("Requested position ${dataSpec.position} exceeds file size $totalSize")
            }

            position = dataSpec.position
            bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                min(dataSpec.length, totalSize - position)
            } else {
                totalSize - position
            }

            opened = true
            transferStarted(dataSpec)
            return bytesRemaining
        } catch (e: IOException) {
            close()
            throw e
        } catch (t: Throwable) {
            close()
            throw IOException("Failed to open encrypted vault media stream", t)
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT

        val activeReader = reader ?: throw IOException("VaultExoDataSource is not open")
        val bytesToRead = if (bytesRemaining == C.LENGTH_UNSET.toLong()) {
            length
        } else {
            min(bytesRemaining, length.toLong()).toInt()
        }

        val readCount = try {
            activeReader.readAt(position, buffer, offset, bytesToRead)
        } catch (t: Throwable) {
            throw IOException("Failed to decrypt media chunk at position $position", t)
        }

        if (readCount == -1) {
            return C.RESULT_END_OF_INPUT
        }

        position += readCount
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            bytesRemaining -= readCount
        }
        bytesTransferred(readCount)
        return readCount
    }

    override fun getUri(): Uri? = currentUri

    override fun close() {
        currentUri = null
        val r = reader
        reader = null
        try {
            r?.close()
        } finally {
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }
}
