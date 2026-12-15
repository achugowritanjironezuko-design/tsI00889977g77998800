package com.example.data.repository

import android.content.ContentValues
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.net.toUri
import com.example.data.local.DownloadedTrackEntity
import com.example.data.local.MeldDao
import com.example.data.local.SavedTrackEntity
import com.example.data.model.AudioTrackItem
import com.example.data.model.DownloadStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class DownloadProgressState(
    val uriString: String,
    val status: DownloadStatus,
    val progress: Float = 0f,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val errorMessage: String? = null
)

class TrackDownloadManager(
    private val context: Context,
    private val dao: MeldDao,
    baseHttpClient: OkHttpClient,
    private val streamResolver: suspend (Uri) -> Pair<Uri, Map<String, String>>,
    private val onResolveFailed: ((Uri) -> Unit)? = null
) {
    private class RetryableHttpException(val code: Int, message: String) : IOException(message)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val downloadClient: OkHttpClient = baseHttpClient.newBuilder()
        .connectTimeout(18, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val downloadsDir: File by lazy {
        File(context.filesDir, "meld_downloads").apply { mkdirs() }
    }

    private val completedFilesCache = ConcurrentHashMap<String, String>()
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val stateLock = Any()

    private val _downloadStates = MutableStateFlow<Map<String, DownloadProgressState>>(emptyMap())
    val downloadStates: StateFlow<Map<String, DownloadProgressState>> = _downloadStates.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events: SharedFlow<String> = _events.asSharedFlow()

    init {
        scope.launch {
            reconcileDownloadsOnDisk()
        }
    }

    fun getCompletedLocalFile(uriString: String): File? {
        val path = completedFilesCache[uriString] ?: return null
        val file = File(path)
        return if (file.exists() && file.length() > 0L) file else {
            completedFilesCache.remove(uriString)
            null
        }
    }

    suspend fun reconcileDownloadsOnDisk() {
        val list = dao.getDownloadedTracksOnce()
        val stateMap = HashMap<String, DownloadProgressState>()
        list.forEach { entity ->
            val f = File(entity.localFilePath)
            if (entity.status == "COMPLETED" && f.exists() && f.length() > 0L) {
                completedFilesCache[entity.uriString] = f.absolutePath
                stateMap[entity.uriString] = DownloadProgressState(
                    uriString = entity.uriString,
                    status = DownloadStatus.COMPLETED,
                    progress = 1f,
                    bytesDownloaded = f.length(),
                    totalBytes = f.length()
                )
            } else if (entity.status == "COMPLETED" && !f.exists()) {
                dao.deleteDownloadedTrack(entity.uriString)
                dao.getSavedTrackByUri(entity.uriString)?.let { saved ->
                    dao.upsertSavedTrack(saved.copy(isDownloaded = false, updatedAt = System.currentTimeMillis()))
                }
            } else if (entity.status == "FAILED") {
                stateMap[entity.uriString] = DownloadProgressState(
                    uriString = entity.uriString,
                    status = DownloadStatus.FAILED,
                    progress = 0f,
                    errorMessage = "Previous download failed"
                )
            }
        }
        synchronized(stateLock) {
            val merged = HashMap(_downloadStates.value)
            stateMap.forEach { (key, value) ->
                val cur = merged[key]
                if (cur == null ||
                    (cur.status != DownloadStatus.QUEUED && cur.status != DownloadStatus.DOWNLOADING)
                ) {
                    merged[key] = value
                }
            }
            _downloadStates.value = merged
        }
    }

    fun enqueueDownload(track: AudioTrackItem) {
        val uriKey = track.contentUri.toString()
        if (getCompletedLocalFile(uriKey) != null) {
            _events.tryEmit("\"${track.title}\" is already downloaded offline.")
            return
        }
        if (track.isLiveRadioStream) {
            _events.tryEmit("Live radio streams cannot be downloaded offline.")
            return
        }
        if (!track.isRemoteStream && (track.contentUri.scheme == "content" || track.contentUri.scheme == "file")) {
            _events.tryEmit("\"${track.title}\" is already stored locally on your device.")
            return
        }
        if (activeJobs[uriKey]?.isActive == true) {
            return
        }

        updateProgress(
            DownloadProgressState(
                uriString = uriKey,
                status = DownloadStatus.QUEUED,
                progress = 0f
            )
        )

        val job = scope.launch {
            executeDownload(track)
        }
        activeJobs[uriKey] = job
    }

    fun enqueueBatch(tracks: List<AudioTrackItem>) {
        val downloadable = tracks.filter { !it.isLiveRadioStream && it.isRemoteStream }
        if (downloadable.isEmpty()) {
            _events.tryEmit("No remote stream tracks to download in this selection.")
            return
        }
        val pending = downloadable.filter { track ->
            val key = track.contentUri.toString()
            getCompletedLocalFile(key) == null && activeJobs[key]?.isActive != true
        }
        if (pending.isEmpty()) {
            _events.tryEmit("All ${downloadable.size} tracks are already downloaded offline.")
            return
        }
        pending.forEach { enqueueDownload(it) }
        _events.tryEmit("Queued ${pending.size} track${if (pending.size == 1) "" else "s"} for offline download.")
    }

    fun cancelDownload(uriString: String) {
        activeJobs.remove(uriString)?.cancel()
        synchronized(stateLock) {
            val cur = _downloadStates.value.toMutableMap()
            cur.remove(uriString)
            _downloadStates.value = cur
        }
        scope.launch {
            dao.deleteDownloadedTrack(uriString)
            File(downloadsDir, "dl_${MusicLibraryRepository.sha256Short(uriString)}.part").delete()
        }
    }

    suspend fun deleteDownload(uriString: String) {
        activeJobs.remove(uriString)?.cancel()
        completedFilesCache.remove(uriString)
        val existing = dao.getDownloadedTrackByUri(uriString)
        existing?.let { entity ->
            runCatching { File(entity.localFilePath).delete() }
            entity.mediaStoreUriString?.let { msUri ->
                runCatching { context.contentResolver.delete(msUri.toUri(), null, null) }
            }
        }
        dao.deleteDownloadedTrack(uriString)
        dao.getSavedTrackByUri(uriString)?.let { saved ->
            if (!saved.isLiked && !saved.isUploaded && !dao.isTrackInAnyPlaylist(saved.trackId)) {
                dao.deleteSavedTrack(uriString)
            } else {
                dao.upsertSavedTrack(saved.copy(isDownloaded = false, updatedAt = System.currentTimeMillis()))
            }
        }
        synchronized(stateLock) {
            val cur = _downloadStates.value.toMutableMap()
            cur.remove(uriString)
            _downloadStates.value = cur
        }
    }

    suspend fun clearFailed() {
        dao.clearFailedDownloads()
        synchronized(stateLock) {
            val cur = _downloadStates.value.filterValues { it.status != DownloadStatus.FAILED }
            _downloadStates.value = cur
        }
    }

    private suspend fun executeDownload(track: AudioTrackItem) {
        val uriKey = track.contentUri.toString()
        val hash = MusicLibraryRepository.sha256Short(uriKey)
        val partFile = File(downloadsDir, "dl_$hash.part")
        val maxAttempts = 2

        try {
            updateProgress(
                DownloadProgressState(
                    uriString = uriKey,
                    status = DownloadStatus.DOWNLOADING,
                    progress = 0.02f
                )
            )

            var lastError: Throwable? = null
            for (attempt in 1..maxAttempts) {
                coroutineContext.ensureActive()
                if (partFile.exists()) partFile.delete()
                partFile.parentFile?.mkdirs()

                try {
                    val (resolvedUri, extraHeaders) = streamResolver(track.contentUri)
                    val resolvedUrl = resolvedUri.toString()
                    if (resolvedUrl.contains(".m3u8", ignoreCase = true) ||
                        resolvedUrl.contains(".pls", ignoreCase = true)
                    ) {
                        throw IOException("HLS/radio playlists cannot be downloaded directly.")
                    }

                    val scheme = resolvedUri.scheme.orEmpty().lowercase()
                    var detectedContentType = track.mimeType

                    when (scheme) {
                        "file" -> {
                            val srcPath = resolvedUri.path?.takeIf { it.isNotBlank() }
                                ?: throw IOException("Invalid local audio file path")
                            val srcFile = File(srcPath)
                            if (!srcFile.exists() || srcFile.length() <= 0L) {
                                throw IOException("Local source file missing")
                            }
                            copyStreamToPartFile(
                                uriKey = uriKey,
                                totalBytes = srcFile.length(),
                                input = FileInputStream(srcFile),
                                partFile = partFile
                            )
                        }
                        "content" -> {
                            val input = context.contentResolver.openInputStream(resolvedUri)
                                ?: throw IOException("Unable to read resolved content URI")
                            val mime = context.contentResolver.getType(resolvedUri)
                            if (!mime.isNullOrBlank()) detectedContentType = mime
                            copyStreamToPartFile(
                                uriKey = uriKey,
                                totalBytes = 0L,
                                input = input,
                                partFile = partFile
                            )
                        }
                        "http", "https" -> {
                            val reqBuilder = Request.Builder().url(resolvedUrl)
                            if (!extraHeaders.containsKey("User-Agent")) {
                                reqBuilder.header(
                                    "User-Agent",
                                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36"
                                )
                            }
                            extraHeaders.forEach { (k, v) -> reqBuilder.header(k, v) }

                            downloadClient.newCall(reqBuilder.build()).execute().use { response ->
                                if (!response.isSuccessful) {
                                    throw RetryableHttpException(
                                        response.code,
                                        "HTTP ${response.code} while downloading"
                                    )
                                }
                                val body = response.body ?: throw IOException("Empty audio response")
                                val contentType = response.header("Content-Type")
                                    ?: body.contentType()?.toString()
                                    ?: track.mimeType
                                if (contentType.contains("mpegurl", ignoreCase = true) ||
                                    contentType.contains("html", ignoreCase = true)
                                ) {
                                    throw IOException("Unsupported stream content type ($contentType)")
                                }
                                detectedContentType = contentType
                                val totalBytes = body.contentLength().takeIf { it > 0L } ?: 0L
                                copyStreamToPartFile(
                                    uriKey = uriKey,
                                    totalBytes = totalBytes,
                                    input = body.byteStream(),
                                    partFile = partFile
                                )
                            }
                        }
                        else -> throw IOException("Unsupported download URI scheme: ${scheme.ifBlank { "unknown" }}")
                    }

                    if (!partFile.exists() || partFile.length() < 4096L) {
                        throw IOException("Downloaded file is incomplete")
                    }

                    val ext = resolveExtension(detectedContentType, resolvedUrl, track.formatLabel)
                    val finalFile = File(downloadsDir, "dl_$hash.$ext")
                    if (finalFile.exists()) finalFile.delete()
                    if (!partFile.renameTo(finalFile)) {
                        partFile.copyTo(finalFile, overwrite = true)
                        partFile.delete()
                    }

                    val probed = probeLocalFile(finalFile, detectedContentType, track)
                    val mediaStoreUri = exportToPublicMusicFolder(finalFile, track, probed.mimeType, ext)
                    val now = System.currentTimeMillis()

                    dao.upsertDownloadedTrack(
                        DownloadedTrackEntity(
                            uriString = uriKey,
                            trackId = track.id,
                            localFilePath = finalFile.absolutePath,
                            mediaStoreUriString = mediaStoreUri?.toString(),
                            title = track.title,
                            artist = track.artist,
                            album = track.album,
                            albumArtUriString = track.albumArtUri?.toString(),
                            durationMs = probed.durationMs,
                            mimeType = probed.mimeType,
                            formatLabel = probed.formatLabel,
                            sampleRateHz = probed.sampleRateHz,
                            bitDepth = probed.bitDepth,
                            bitrateKbps = probed.bitrateKbps,
                            channels = probed.channels,
                            fileSizeBytes = finalFile.length(),
                            status = "COMPLETED",
                            downloadedAt = now
                        )
                    )

                    val existingSaved = dao.getSavedTrackByUri(uriKey)
                    dao.upsertSavedTrack(
                        SavedTrackEntity(
                            uriString = uriKey,
                            trackId = track.id,
                            title = track.title,
                            artist = track.artist,
                            album = track.album,
                            albumId = track.albumId,
                            albumArtUriString = track.albumArtUri?.toString() ?: existingSaved?.albumArtUriString,
                            folderPath = "Meld Downloads",
                            folderName = "Downloads",
                            durationMs = probed.durationMs,
                            mimeType = probed.mimeType,
                            formatLabel = probed.formatLabel,
                            sampleRateHz = probed.sampleRateHz,
                            bitDepth = probed.bitDepth,
                            bitrateKbps = probed.bitrateKbps,
                            channels = probed.channels,
                            fileSizeBytes = finalFile.length(),
                            dateAddedSec = now / 1000L,
                            isLiked = existingSaved?.isLiked ?: track.isFavorite,
                            isUploaded = existingSaved?.isUploaded ?: track.isUploaded,
                            isDownloaded = true,
                            isRemoteStream = track.isRemoteStream,
                            streamSourceLabel = track.streamSourceLabel ?: existingSaved?.streamSourceLabel,
                            updatedAt = now
                        )
                    )

                    completedFilesCache[uriKey] = finalFile.absolutePath
                    updateProgress(
                        DownloadProgressState(
                            uriString = uriKey,
                            status = DownloadStatus.COMPLETED,
                            progress = 1f,
                            bytesDownloaded = finalFile.length(),
                            totalBytes = finalFile.length()
                        )
                    )
                    _events.tryEmit("Downloaded \"${track.title}\" for offline playback")
                    lastError = null
                    break
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    lastError = t
                    val shouldRetry = attempt < maxAttempts && (
                        t is RetryableHttpException && (t.code == 403 || t.code == 404 || t.code == 410 || t.code == 429 || t.code >= 500) ||
                            t is IOException
                        )
                    if (shouldRetry) {
                        runCatching { onResolveFailed?.invoke(track.contentUri) }
                    } else {
                        break
                    }
                }
            }
            if (lastError != null) {
                throw lastError
            }
        } catch (ce: CancellationException) {
            partFile.delete()
            throw ce
        } catch (t: Throwable) {
            partFile.delete()
            val msg = t.localizedMessage ?: "Download failed"
            updateProgress(
                DownloadProgressState(
                    uriString = uriKey,
                    status = DownloadStatus.FAILED,
                    progress = 0f,
                    errorMessage = msg
                )
            )
            _events.tryEmit("Download failed for \"${track.title}\": $msg")
        } finally {
            val currentJob = coroutineContext[Job]
            if (currentJob != null) {
                activeJobs.remove(uriKey, currentJob)
            } else {
                activeJobs.remove(uriKey)
            }
        }
    }

    private suspend fun copyStreamToPartFile(
        uriKey: String,
        totalBytes: Long,
        input: java.io.InputStream,
        partFile: File
    ) {
        var downloadedBytes = 0L
        var lastEmitAt = 0L
        input.use { streamIn ->
            FileOutputStream(partFile).use { output ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    coroutineContext.ensureActive()
                    val read = streamIn.read(buffer)
                    if (read == -1) break
                    if (read > 0) {
                        output.write(buffer, 0, read)
                        downloadedBytes += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmitAt >= 150L) {
                            lastEmitAt = now
                            val frac = if (totalBytes > 0L) {
                                (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0.02f, 0.98f)
                            } else {
                                0.5f
                            }
                            updateProgress(
                                DownloadProgressState(
                                    uriString = uriKey,
                                    status = DownloadStatus.DOWNLOADING,
                                    progress = frac,
                                    bytesDownloaded = downloadedBytes,
                                    totalBytes = totalBytes
                                )
                            )
                        }
                    }
                }
                output.flush()
            }
        }
    }

    private fun updateProgress(state: DownloadProgressState) {
        synchronized(stateLock) {
            val next = HashMap(_downloadStates.value)
            next[state.uriString] = state
            _downloadStates.value = next
        }
    }

    private data class LocalAudioSpecs(
        val mimeType: String,
        val formatLabel: String,
        val sampleRateHz: Int,
        val bitDepth: Int,
        val bitrateKbps: Int,
        val channels: Int,
        val durationMs: Long
    )

    private fun probeLocalFile(file: File, httpMime: String, fallback: AudioTrackItem): LocalAudioSpecs {
        var sampleRate = fallback.sampleRateHz.takeIf { it > 0 } ?: 44100
        var bitDepth = fallback.bitDepth.takeIf { it > 0 } ?: 16
        var channels = fallback.channels.takeIf { it > 0 } ?: 2
        var bitrateKbps = fallback.bitrateKbps.takeIf { it > 0 } ?: 320
        var hasExtractedBitrate = false
        var durationMs = fallback.durationMs
        var detectedMime = httpMime.substringBefore(';').trim().ifBlank { fallback.mimeType }

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.takeIf { it > 0L }?.let { durationMs = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
                ?.takeIf { it.startsWith("audio/") }?.let { detectedMime = it }
        } catch (_: Throwable) {
        } finally {
            runCatching { retriever.release() }
        }

        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    detectedMime = mime
                    if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    if (fmt.containsKey(MediaFormat.KEY_BIT_RATE)) {
                        val bps = fmt.getInteger(MediaFormat.KEY_BIT_RATE)
                        if (bps > 0) {
                            bitrateKbps = bps / 1000
                            hasExtractedBitrate = true
                        }
                    }
                    if (fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        bitDepth = when (fmt.getInteger(MediaFormat.KEY_PCM_ENCODING)) {
                            android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                            android.media.AudioFormat.ENCODING_PCM_32BIT,
                            android.media.AudioFormat.ENCODING_PCM_FLOAT -> 32
                            else -> 16
                        }
                    }
                    break
                }
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { extractor.release() }
        }

        if (!hasExtractedBitrate && durationMs > 0L && file.length() > 0L) {
            bitrateKbps = ((file.length() * 8L) / durationMs).toInt().coerceAtLeast(64)
        }

        val label = when {
            detectedMime.contains("flac", true) || file.extension.equals("flac", true) -> "FLAC"
            detectedMime.contains("wav", true) || file.extension.equals("wav", true) -> "WAV"
            detectedMime.contains("opus", true) -> "OPUS"
            detectedMime.contains("ogg", true) -> "OGG"
            detectedMime.contains("mp4", true) || detectedMime.contains("aac", true) || file.extension.equals("m4a", true) -> "AAC"
            detectedMime.contains("mpeg", true) || file.extension.equals("mp3", true) -> "MP3"
            else -> fallback.formatLabel
        }

        return LocalAudioSpecs(
            mimeType = detectedMime,
            formatLabel = label,
            sampleRateHz = sampleRate,
            bitDepth = bitDepth,
            bitrateKbps = bitrateKbps,
            channels = channels,
            durationMs = durationMs
        )
    }

    private fun exportToPublicMusicFolder(
        sourceFile: File,
        track: AudioTrackItem,
        mimeType: String,
        ext: String
    ): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = context.contentResolver
        var insertedUri: Uri? = null
        return try {
            val safeTitle = track.title.replace(Regex("[^a-zA-Z0-9._ -]"), "_").take(64).ifBlank { "track" }
            val safeArtist = track.artist.replace(Regex("[^a-zA-Z0-9._ -]"), "_").take(40)
            val fileName = if (safeArtist.isNotBlank()) "$safeArtist - $safeTitle.$ext" else "$safeTitle.$ext"

            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.TITLE, track.title)
                put(MediaStore.Audio.Media.ARTIST, track.artist)
                put(MediaStore.Audio.Media.ALBUM, track.album)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType.ifBlank { "audio/mp4" })
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/USB Extension")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val inserted = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            insertedUri = inserted
            val outStream = resolver.openOutputStream(inserted)
                ?: throw IOException("Unable to open MediaStore output stream")
            outStream.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out)
                }
            }
            values.clear()
            values.put(MediaStore.Audio.Media.IS_PENDING, 0)
            resolver.update(inserted, values, null, null)
            inserted
        } catch (_: Throwable) {
            insertedUri?.let { orphan ->
                runCatching { resolver.delete(orphan, null, null) }
            }
            null
        }
    }

    private fun resolveExtension(contentType: String, url: String, formatLabel: String): String {
        val lower = "$contentType $url $formatLabel".lowercase()
        return when {
            lower.contains("flac") -> "flac"
            lower.contains("wav") -> "wav"
            lower.contains("opus") -> "opus"
            lower.contains("ogg") || lower.contains("vorbis") -> "ogg"
            lower.contains("mp4") || lower.contains("m4a") || lower.contains("aac") -> "m4a"
            lower.contains("mpeg") || lower.contains(".mp3") -> "mp3"
            else -> "m4a"
        }
    }
}
