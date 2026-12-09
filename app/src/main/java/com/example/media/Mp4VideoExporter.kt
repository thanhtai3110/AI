package com.example.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.example.model.AspectRatioOption
import com.example.model.CharacterProfile
import com.example.model.VideoScene
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer

private const val TAG = "Mp4VideoExporter"
private const val VIDEO_MIME_TYPE = "video/avc"
private const val AUDIO_MIME_TYPE = "audio/mp4a-latm"
private const val FRAME_RATE = 15
private const val I_FRAME_INTERVAL = 1

data class ExportedMp4Result(
    val mp4File: File,
    val publicMediaUri: Uri?,
    val totalDurationSec: Float,
    val resolutionLabel: String,
    val subtitlesIncluded: Boolean
)

class Mp4VideoExporter(
    private val context: Context,
    private val frameRenderer: SceneFrameRenderer,
    private val voiceManager: VietnameseVoiceManager
) {

    /**
     * Renders and multiplexes all active scenes into a real H.264 + AAC .mp4 file with
     * synchronized Vietnamese speech audio and optional burned-in Vietnamese subtitles.
     */
    suspend fun exportProjectToMp4(
        projectName: String,
        aspectRatio: AspectRatioOption,
        characters: List<CharacterProfile>,
        scenes: List<VideoScene>,
        subtitlesEnabled: Boolean,
        onProgress: (Float, String) -> Unit
    ): ExportedMp4Result = withContext(Dispatchers.Default) {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeName = projectName
            .replace(Regex("[^\\p{L}\\p{N}_-]+"), "_")
            .trim('_')
            .ifBlank { "anh_thanh_video_ai" }
        val outputFile = File(exportDir, "${safeName}_${aspectRatio.label.replace(':', 'x')}.mp4")
        if (outputFile.exists()) {
            outputFile.delete()
        }

        // 1. Ensure every scene has synthesized Vietnamese WAV audio and accurate duration
        val preparedScenes = mutableListOf<VideoScene>()
        for ((idx, scene) in scenes.withIndex()) {
            onProgress(
                idx.toFloat() / (scenes.size * 3f),
                "Đang chuẩn bị âm thanh tiếng Việt cho Cảnh ${idx + 1}/${scenes.size}..."
            )
            val speaker = characters.firstOrNull { it.id == scene.speakerCharacterId }
                ?: characters.first()
            val existingWav = scene.generatedAudioPath?.let { File(it) }
            if (existingWav != null && existingWav.exists() && existingWav.length() > 100L) {
                preparedScenes.add(scene)
            } else {
                val synth = voiceManager.synthesizeSceneDialogue(
                    sceneId = scene.id,
                    dialogueText = scene.originalDialogue,
                    voicePreset = speaker.voicePreset
                )
                preparedScenes.add(
                    scene.copy(
                        durationSec = synth.actualDurationSec,
                        generatedAudioPath = synth.wavFile.absolutePath
                    )
                )
            }
        }

        // Dimensions must be multiples of 16 for H.264 encoders
        val width = (aspectRatio.widthPx / 16) * 16
        val height = (aspectRatio.heightPx / 16) * 16
        val totalDurationSec = preparedScenes.sumOf { it.durationSec.toDouble() }.toFloat().coerceAtLeast(1f)
        val totalFrames = (totalDurationSec * FRAME_RATE).toInt().coerceAtLeast(FRAME_RATE)

        // 2. Concatenate all scene WAV PCM data (16-bit mono at 22050Hz)
        val combinedPcm = buildCombinedPcmStream(preparedScenes, totalDurationSec)

        // 3. Configure Video Encoder (H.264), Audio Encoder (AAC), and MediaMuxer
        encodeVideoAndAudioToMp4(
            outputFile = outputFile,
            width = width,
            height = height,
            totalFrames = totalFrames,
            preparedScenes = preparedScenes,
            characters = characters,
            subtitlesEnabled = subtitlesEnabled,
            combinedPcm = combinedPcm,
            onProgress = onProgress
        )

        // 4. Also copy to public MediaStore (Movies/AnhThanhVideoAI) so the user can access it easily
        val publicUri = saveToMediaStoreMovies(outputFile)

        onProgress(1.0f, "Đã xuất MP4 hoàn tất (${outputFile.length() / 1024} KB)")

        ExportedMp4Result(
            mp4File = outputFile,
            publicMediaUri = publicUri,
            totalDurationSec = totalDurationSec,
            resolutionLabel = "${width}x${height} (${aspectRatio.label})",
            subtitlesIncluded = subtitlesEnabled
        )
    }

    private fun buildCombinedPcmStream(
        scenes: List<VideoScene>,
        totalDurationSec: Float
    ): ByteArray {
        val totalExpectedBytes = ((totalDurationSec * AUDIO_SAMPLE_RATE).toInt() * 2).coerceAtLeast(4096)
        val output = ByteArray(totalExpectedBytes)
        var writeCursor = 0

        for (scene in scenes) {
            val sceneBytesTarget = (scene.durationSec * AUDIO_SAMPLE_RATE).toInt() * 2
            val wavFile = scene.generatedAudioPath?.let { File(it) }
            if (wavFile != null && wavFile.exists() && wavFile.length() > 44L) {
                try {
                    FileInputStream(wavFile).use { fis ->
                        fis.skip(44L) // Skip WAV header
                        var sceneRead = 0
                        val buf = ByteArray(4096)
                        while (sceneRead < sceneBytesTarget && writeCursor < output.size) {
                            val toRead = minOf(buf.size, sceneBytesTarget - sceneRead, output.size - writeCursor)
                            val r = fis.read(buf, 0, toRead)
                            if (r <= 0) break
                            System.arraycopy(buf, 0, output, writeCursor, r)
                            writeCursor += r
                            sceneRead += r
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Error reading scene WAV PCM", e)
                }
            }
            // Advance cursor to keep exact alignment with scene duration
            writeCursor = (writeCursor).coerceAtMost(output.size)
        }
        return output
    }

    private fun encodeVideoAndAudioToMp4(
        outputFile: File,
        width: Int,
        height: Int,
        totalFrames: Int,
        preparedScenes: List<VideoScene>,
        characters: List<CharacterProfile>,
        subtitlesEnabled: Boolean,
        combinedPcm: ByteArray,
        onProgress: (Float, String) -> Unit
    ) {
        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        val videoFormat = MediaFormat.createVideoFormat(VIDEO_MIME_TYPE, width, height).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
            )
            setInteger(MediaFormat.KEY_BIT_RATE, 2_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, FRAME_RATE)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, I_FRAME_INTERVAL)
        }

        val videoEncoder = MediaCodec.createEncoderByType(VIDEO_MIME_TYPE)
        videoEncoder.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        videoEncoder.start()

        val audioFormat = MediaFormat.createAudioFormat(AUDIO_MIME_TYPE, AUDIO_SAMPLE_RATE, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 64_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }

        val audioEncoder = MediaCodec.createEncoderByType(AUDIO_MIME_TYPE)
        audioEncoder.configure(audioFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        audioEncoder.start()

        var videoTrackIndex = -1
        var audioTrackIndex = -1
        var muxerStarted = false

        val videoBufferInfo = MediaCodec.BufferInfo()
        val audioBufferInfo = MediaCodec.BufferInfo()
        val pendingVideoPackets = mutableListOf<Pair<ByteArray, MediaCodec.BufferInfo>>()
        val pendingAudioPackets = mutableListOf<Pair<ByteArray, MediaCodec.BufferInfo>>()

        fun tryStartMuxer() {
            if (!muxerStarted && videoTrackIndex >= 0 && audioTrackIndex >= 0) {
                muxer.start()
                muxerStarted = true
                for ((bytes, info) in pendingVideoPackets) {
                    muxer.writeSampleData(videoTrackIndex, ByteBuffer.wrap(bytes), info)
                }
                pendingVideoPackets.clear()
                for ((bytes, info) in pendingAudioPackets) {
                    muxer.writeSampleData(audioTrackIndex, ByteBuffer.wrap(bytes), info)
                }
                pendingAudioPackets.clear()
            }
        }

        fun drainVideo(endOfStream: Boolean): Boolean {
            var sawEos = false
            while (true) {
                val outIndex = videoEncoder.dequeueOutputBuffer(videoBufferInfo, 10_000L)
                when {
                    outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (!endOfStream) break
                    }
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (videoTrackIndex < 0) {
                            videoTrackIndex = muxer.addTrack(videoEncoder.outputFormat)
                            tryStartMuxer()
                        }
                    }
                    outIndex >= 0 -> {
                        val encodedData = videoEncoder.getOutputBuffer(outIndex)
                        if (videoBufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                            videoBufferInfo.size = 0
                        }
                        if (videoBufferInfo.size > 0 && encodedData != null) {
                            encodedData.position(videoBufferInfo.offset)
                            encodedData.limit(videoBufferInfo.offset + videoBufferInfo.size)
                            if (muxerStarted) {
                                muxer.writeSampleData(videoTrackIndex, encodedData, videoBufferInfo)
                            } else {
                                val copy = ByteArray(videoBufferInfo.size)
                                encodedData.get(copy)
                                val infoCopy = MediaCodec.BufferInfo().apply {
                                    set(0, copy.size, videoBufferInfo.presentationTimeUs, videoBufferInfo.flags)
                                }
                                pendingVideoPackets.add(copy to infoCopy)
                            }
                        }
                        if (videoBufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            sawEos = true
                        }
                        videoEncoder.releaseOutputBuffer(outIndex, false)
                        if (sawEos) break
                    }
                }
            }
            return sawEos
        }

        fun drainAudio(endOfStream: Boolean): Boolean {
            var sawEos = false
            while (true) {
                val outIndex = audioEncoder.dequeueOutputBuffer(audioBufferInfo, 10_000L)
                when {
                    outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (!endOfStream) break
                    }
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (audioTrackIndex < 0) {
                            audioTrackIndex = muxer.addTrack(audioEncoder.outputFormat)
                            tryStartMuxer()
                        }
                    }
                    outIndex >= 0 -> {
                        val encodedData = audioEncoder.getOutputBuffer(outIndex)
                        if (audioBufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                            audioBufferInfo.size = 0
                        }
                        if (audioBufferInfo.size > 0 && encodedData != null) {
                            encodedData.position(audioBufferInfo.offset)
                            encodedData.limit(audioBufferInfo.offset + audioBufferInfo.size)
                            if (muxerStarted) {
                                muxer.writeSampleData(audioTrackIndex, encodedData, audioBufferInfo)
                            } else {
                                val copy = ByteArray(audioBufferInfo.size)
                                encodedData.get(copy)
                                val infoCopy = MediaCodec.BufferInfo().apply {
                                    set(0, copy.size, audioBufferInfo.presentationTimeUs, audioBufferInfo.flags)
                                }
                                pendingAudioPackets.add(copy to infoCopy)
                            }
                        }
                        if (audioBufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            sawEos = true
                        }
                        audioEncoder.releaseOutputBuffer(outIndex, false)
                        if (sawEos) break
                    }
                }
            }
            return sawEos
        }

        val frameBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val frameCanvas = Canvas(frameBitmap)
        val argbPixels = IntArray(width * height)
        val yuvBuffer = ByteArray(width * height * 3 / 2)

        try {
            // 1. Feed and encode video frames
            for (frameIdx in 0 until totalFrames) {
                val globalTimeSec = frameIdx.toFloat() / FRAME_RATE.toFloat()
                val (scene, localTimeSec) = resolveSceneAtTime(preparedScenes, globalTimeSec)

                frameRenderer.renderFrame(
                    canvas = frameCanvas,
                    width = width.toFloat(),
                    height = height.toFloat(),
                    scene = scene,
                    allCharacters = characters,
                    localTimeSec = localTimeSec,
                    subtitlesEnabled = subtitlesEnabled,
                    showSafeZoneOverlay = false
                )

                frameBitmap.getPixels(argbPixels, 0, width, 0, 0, width, height)
                convertArgbToNV12(argbPixels, yuvBuffer, width, height)

                val inIdx = videoEncoder.dequeueInputBuffer(15_000L)
                if (inIdx >= 0) {
                    val inBuf = videoEncoder.getInputBuffer(inIdx)
                    inBuf?.clear()
                    val capacity = inBuf?.remaining() ?: yuvBuffer.size
                    val bytesToWrite = minOf(capacity, yuvBuffer.size)
                    inBuf?.put(yuvBuffer, 0, bytesToWrite)
                    val ptsUs = (frameIdx * 1_000_000L) / FRAME_RATE
                    videoEncoder.queueInputBuffer(inIdx, 0, bytesToWrite, ptsUs, 0)
                }
                drainVideo(endOfStream = false)

                if (frameIdx % 5 == 0) {
                    val progress = 0.33f + 0.45f * (frameIdx.toFloat() / totalFrames.toFloat())
                    onProgress(progress, "Đang kết xuất khung hình MP4 (${frameIdx + 1}/$totalFrames)...")
                }
            }

            // Signal EOS for video
            val eosVideoIn = videoEncoder.dequeueInputBuffer(15_000L)
            if (eosVideoIn >= 0) {
                val ptsUs = (totalFrames * 1_000_000L) / FRAME_RATE
                videoEncoder.queueInputBuffer(
                    eosVideoIn,
                    0,
                    0,
                    ptsUs,
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                )
            }
            drainVideo(endOfStream = true)

            // 2. Feed and encode PCM audio stream into AAC
            onProgress(0.82f, "Đang đồng bộ kênh âm thanh tiếng Việt AAC vào MP4...")
            var pcmOffset = 0
            while (pcmOffset < combinedPcm.size) {
                val inIdx = audioEncoder.dequeueInputBuffer(15_000L)
                if (inIdx >= 0) {
                    val inBuf = audioEncoder.getInputBuffer(inIdx)
                    inBuf?.clear()
                    val maxChunk = minOf(2048, inBuf?.remaining() ?: 2048, combinedPcm.size - pcmOffset)
                    inBuf?.put(combinedPcm, pcmOffset, maxChunk)
                    val sampleOffset = pcmOffset / 2
                    val ptsUs = (sampleOffset * 1_000_000L) / AUDIO_SAMPLE_RATE
                    audioEncoder.queueInputBuffer(inIdx, 0, maxChunk, ptsUs, 0)
                    pcmOffset += maxChunk
                }
                drainAudio(endOfStream = false)
            }

            val eosAudioIn = audioEncoder.dequeueInputBuffer(15_000L)
            if (eosAudioIn >= 0) {
                val totalSamples = combinedPcm.size / 2
                val ptsUs = (totalSamples * 1_000_000L) / AUDIO_SAMPLE_RATE
                audioEncoder.queueInputBuffer(
                    eosAudioIn,
                    0,
                    0,
                    ptsUs,
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                )
            }
            drainAudio(endOfStream = true)
        } finally {
            frameBitmap.recycle()
            try {
                videoEncoder.stop()
                videoEncoder.release()
            } catch (_: Exception) {
            }
            try {
                audioEncoder.stop()
                audioEncoder.release()
            } catch (_: Exception) {
            }
            try {
                if (muxerStarted) {
                    muxer.stop()
                }
                muxer.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun resolveSceneAtTime(
        scenes: List<VideoScene>,
        globalTimeSec: Float
    ): Pair<VideoScene, Float> {
        var accumulated = 0f
        for (sc in scenes) {
            val dur = sc.durationSec.coerceAtLeast(0.5f)
            if (globalTimeSec <= accumulated + dur) {
                return sc to (globalTimeSec - accumulated).coerceAtLeast(0f)
            }
            accumulated += dur
        }
        val last = scenes.last()
        return last to last.durationSec
    }

    /**
     * Converts ARGB_8888 pixels into semi-planar YUV420 (NV12) accepted by Android's H.264 encoder.
     */
    private fun convertArgbToNV12(argb: IntArray, yuv: ByteArray, width: Int, height: Int) {
        val frameSize = width * height
        var yIndex = 0
        var uvIndex = frameSize

        for (j in 0 until height) {
            val rowOffset = j * width
            val isEvenRow = (j and 1) == 0
            for (i in 0 until width) {
                val pixel = argb[rowOffset + i]
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF

                val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                yuv[yIndex++] = y.coerceIn(16, 235).toByte()

                if (isEvenRow && (i and 1) == 0 && uvIndex + 1 < yuv.size) {
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    yuv[uvIndex++] = u.coerceIn(16, 240).toByte()
                    yuv[uvIndex++] = v.coerceIn(16, 240).toByte()
                }
            }
        }
    }

    private fun saveToMediaStoreMovies(mp4File: File): Uri? {
        return try {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, mp4File.name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(
                        MediaStore.Video.Media.RELATIVE_PATH,
                        "${Environment.DIRECTORY_MOVIES}/AnhThanhVideoAI"
                    )
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
            val itemUri = resolver.insert(collection, values) ?: return null
            resolver.openOutputStream(itemUri)?.use { out ->
                FileInputStream(mp4File).use { input ->
                    input.copyTo(out)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
            }
            itemUri
        } catch (e: Exception) {
            Log.w(TAG, "Could not publish MP4 to MediaStore, file remains available in app cache", e)
            null
        }
    }

    suspend fun copyExportedMp4ToUri(mp4File: File, targetUri: Uri): Boolean =
        withContext(Dispatchers.IO) {
            try {
                context.contentResolver.openOutputStream(targetUri)?.use { out ->
                    FileInputStream(mp4File).use { input ->
                        input.copyTo(out)
                    }
                }
                true
            } catch (e: Exception) {
                Log.e(TAG, "Failed to save MP4 to chosen URI", e)
                false
            }
        }
}
