package com.droidhost.babymonitor.net

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.Surface
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class RecordingItem(
  val id: Long,
  val uri: Uri,
  val displayName: String,
  val durationMs: Long,
  val sizeBytes: Long,
  val dateAddedSec: Long,
)

class NurseryVideoRecorder(
  private val ctx: Context,
  private val sampleRate: Int = 16_000,
) {
  private val active = AtomicBoolean(false)
  private val inFlight = AtomicInteger(0)
  private val executor = Executors.newSingleThreadExecutor()

  private var videoCodec: MediaCodec? = null
  private var audioCodec: MediaCodec? = null
  private var inputSurface: Surface? = null
  private var muxer: MediaMuxer? = null
  private var tmpFile: File? = null

  private var videoTrack = -1
  private var audioTrack = -1
  private var videoFormat: MediaFormat? = null
  private var audioFormat: MediaFormat? = null
  private var muxerStarted = false

  private var outW = 640
  private var outH = 480
  private var rotationDeg = 0
  private var mirrored = false
  private var startNano = 0L
  private var audioSamples = 0L
  private var videoFramesWritten = 0
  private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

  private data class PendingPacket(
    val isVideo: Boolean,
    val data: ByteArray,
    val info: MediaCodec.BufferInfo,
  )

  private val preStartQueue = mutableListOf<PendingPacket>()

  fun isRecording(): Boolean = active.get()

  fun updateDisplayTransform(rotDeg: Int, mirror: Boolean) {
    rotationDeg = rotDeg
    mirrored = mirror
  }

  fun start(initialBmp: Bitmap, rotDeg: Int, mirror: Boolean): Boolean {
    if (active.get()) return true
    rotationDeg = rotDeg
    mirrored = mirror

    val sideways = (rotDeg % 180 != 0)
    val rawW = if (sideways) initialBmp.height else initialBmp.width
    val rawH = if (sideways) initialBmp.width else initialBmp.height
    outW = ((rawW.coerceIn(320, 1280) + 15) / 16) * 16
    outH = ((rawH.coerceIn(320, 1280) + 15) / 16) * 16

    return runCatching {
      val file = File(ctx.cacheDir, "nido_rec_${System.currentTimeMillis()}.mp4")
      tmpFile = file

      val vFmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, outW, outH).apply {
        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        setInteger(MediaFormat.KEY_BIT_RATE, 1_800_000)
        setInteger(MediaFormat.KEY_FRAME_RATE, 15)
        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
      }
      val vCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
      vCodec.configure(vFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
      val surf = vCodec.createInputSurface()
      vCodec.start()

      val aFmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        setInteger(MediaFormat.KEY_BIT_RATE, 64_000)
        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
      }
      val aCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
      aCodec.configure(aFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
      aCodec.start()

      videoCodec = vCodec
      audioCodec = aCodec
      inputSurface = surf
      muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      videoTrack = -1
      audioTrack = -1
      videoFormat = null
      audioFormat = null
      muxerStarted = false
      preStartQueue.clear()
      startNano = System.nanoTime()
      audioSamples = 0L
      videoFramesWritten = 0
      active.set(true)

      onVideoFrame(initialBmp)
      true
    }.getOrElse {
      cleanupInternal()
      false
    }
  }

  fun onVideoFrame(bmp: Bitmap) {
    if (!active.get()) return
    if (inFlight.get() >= 2) return
    inFlight.incrementAndGet()
    executor.execute {
      try {
        if (!active.get()) return@execute
        val surf = inputSurface ?: return@execute
        val canvas: Canvas = surf.lockCanvas(null)
        try {
          drawTransformedBitmap(canvas, bmp)
        } finally {
          surf.unlockCanvasAndPost(canvas)
        }
        videoFramesWritten++
        drainEncoder(videoCodec, isVideo = true, endOfStream = false)
      } catch (_: Throwable) {
      } finally {
        inFlight.decrementAndGet()
      }
    }
  }

  fun onAudioPcm(pcm: ByteArray) {
    if (!active.get() || pcm.isEmpty()) return
    val copy = pcm.copyOf()
    executor.execute {
      try {
        if (!active.get()) return@execute
        val aCodec = audioCodec ?: return@execute
        var offset = 0
        while (offset < copy.size) {
          val inIdx = aCodec.dequeueInputBuffer(0)
          if (inIdx < 0) break
          val buf = aCodec.getInputBuffer(inIdx) ?: break
          buf.clear()
          val toWrite = minOf(buf.remaining(), copy.size - offset)
          buf.put(copy, offset, toWrite)
          val ptsUs = (audioSamples * 1_000_000L) / sampleRate
          audioSamples += (toWrite / 2)
          aCodec.queueInputBuffer(inIdx, 0, toWrite, ptsUs, 0)
          offset += toWrite
        }
        drainEncoder(aCodec, isVideo = false, endOfStream = false)
      } catch (_: Throwable) {
      }
    }
  }

  fun stopAndSaveToGallery(): RecordingItem? {
    if (!active.compareAndSet(true, false)) return null
    val future = executor.submit<File?> {
      try {
        runCatching { videoCodec?.signalEndOfInputStream() }
        drainEncoder(videoCodec, isVideo = true, endOfStream = true)

        audioCodec?.let { aCodec ->
          val inIdx = runCatching { aCodec.dequeueInputBuffer(5_000) }.getOrDefault(-1)
          if (inIdx >= 0) {
            val ptsUs = (audioSamples * 1_000_000L) / sampleRate
            runCatching { aCodec.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM) }
          }
          drainEncoder(aCodec, isVideo = false, endOfStream = true)
        }

        flushQueuedPacketsIfNeeded(forceStart = true)
        if (muxerStarted) {
          runCatching { muxer?.stop() }
        }
      } catch (_: Throwable) {
      }
      val outFile = tmpFile
      val valid = muxerStarted && outFile != null && outFile.exists() && outFile.length() > 1024 && videoFramesWritten >= 2
      cleanupInternal(keepTmpFile = valid)
      if (valid) outFile else {
        runCatching { outFile?.delete() }
        null
      }
    }

    val mp4File = runCatching { future.get(8, TimeUnit.SECONDS) }.getOrNull() ?: return null
    val published = publishToGallery(mp4File)
    runCatching { mp4File.delete() }
    return published
  }

  private fun drawTransformedBitmap(canvas: Canvas, bmp: Bitmap) {
    canvas.drawColor(android.graphics.Color.BLACK)
    val matrix = Matrix()
    val cx = bmp.width / 2f
    val cy = bmp.height / 2f
    matrix.postTranslate(-cx, -cy)
    if (rotationDeg != 0) matrix.postRotate(rotationDeg.toFloat())
    if (mirrored) matrix.postScale(-1f, 1f)
    val sideways = (rotationDeg % 180 != 0)
    val srcW = (if (sideways) bmp.height else bmp.width).toFloat().coerceAtLeast(1f)
    val srcH = (if (sideways) bmp.width else bmp.height).toFloat().coerceAtLeast(1f)
    val scale = minOf(outW / srcW, outH / srcH)
    matrix.postScale(scale, scale)
    matrix.postTranslate(outW / 2f, outH / 2f)
    canvas.drawBitmap(bmp, matrix, paint)
  }

  private fun drainEncoder(codec: MediaCodec?, isVideo: Boolean, endOfStream: Boolean) {
    codec ?: return
    val info = MediaCodec.BufferInfo()
    val deadline = System.currentTimeMillis() + if (endOfStream) 1500 else 50
    while (true) {
      val idx = codec.dequeueOutputBuffer(info, if (endOfStream) 10_000 else 0)
      when {
        idx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
          if (!endOfStream || System.currentTimeMillis() > deadline) break
        }
        idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
          if (isVideo) {
            videoFormat = codec.outputFormat
          } else {
            audioFormat = codec.outputFormat
          }
          flushQueuedPacketsIfNeeded(forceStart = false)
        }
        idx >= 0 -> {
          val buf = codec.getOutputBuffer(idx)
          if (buf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
            buf.position(info.offset)
            buf.limit(info.offset + info.size)
            val cloned = ByteArray(info.size)
            buf.get(cloned)
            val pktInfo = MediaCodec.BufferInfo().apply {
              set(0, cloned.size, info.presentationTimeUs, info.flags)
            }
            if (muxerStarted) {
              val track = if (isVideo) videoTrack else audioTrack
              if (track >= 0) {
                muxer?.writeSampleData(track, java.nio.ByteBuffer.wrap(cloned), pktInfo)
              }
            } else {
              if (preStartQueue.size < 200) {
                preStartQueue.add(PendingPacket(isVideo, cloned, pktInfo))
              }
              flushQueuedPacketsIfNeeded(forceStart = false)
            }
          }
          codec.releaseOutputBuffer(idx, false)
          if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
        }
      }
    }
  }

  private fun flushQueuedPacketsIfNeeded(forceStart: Boolean) {
    if (muxerStarted) return
    val m = muxer ?: return
    val elapsedMs = (System.nanoTime() - startNano) / 1_000_000L
    val ready = videoFormat != null && (audioFormat != null || forceStart || elapsedMs > 350L)
    if (!ready) return
    videoFormat?.let { videoTrack = m.addTrack(it) }
    audioFormat?.let { audioTrack = m.addTrack(it) }
    if (videoTrack >= 0) {
      m.start()
      muxerStarted = true
      for (p in preStartQueue) {
        val tr = if (p.isVideo) videoTrack else audioTrack
        if (tr >= 0) {
          runCatching { m.writeSampleData(tr, java.nio.ByteBuffer.wrap(p.data), p.info) }
        }
      }
      preStartQueue.clear()
    }
  }

  private fun publishToGallery(srcFile: File): RecordingItem? {
    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    val filename = "Nido_$stamp.mp4"
    val resolver = ctx.contentResolver

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, filename)
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/NidoMonitor")
        put(MediaStore.Video.Media.IS_PENDING, 1)
      }
      val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
      val wrote = runCatching {
        resolver.openOutputStream(uri)?.use { out ->
          srcFile.inputStream().use { inp -> inp.copyTo(out) }
        } ?: error("Cannot open gallery stream")
      }.isSuccess
      if (!wrote) {
        runCatching { resolver.delete(uri, null, null) }
        return null
      }
      values.clear()
      values.put(MediaStore.Video.Media.IS_PENDING, 0)
      runCatching { resolver.update(uri, values, null, null) }
      val durMs = ((System.nanoTime() - startNano) / 1_000_000L).coerceAtLeast(1000L)
      return RecordingItem(
        id = ContentUris.parseId(uri),
        uri = uri,
        displayName = filename,
        durationMs = durMs,
        sizeBytes = srcFile.length(),
        dateAddedSec = System.currentTimeMillis() / 1000L,
      )
    } else {
      @Suppress("DEPRECATION")
      val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "NidoMonitor").apply { mkdirs() }
      val dest = File(dir, filename)
      srcFile.copyTo(dest, overwrite = true)
      MediaScannerConnection.scanFile(ctx, arrayOf(dest.absolutePath), arrayOf("video/mp4"), null)
      val durMs = ((System.nanoTime() - startNano) / 1_000_000L).coerceAtLeast(1000L)
      return RecordingItem(
        id = dest.name.hashCode().toLong(),
        uri = Uri.fromFile(dest),
        displayName = filename,
        durationMs = durMs,
        sizeBytes = dest.length(),
        dateAddedSec = System.currentTimeMillis() / 1000L,
      )
    }
  }

  private fun cleanupInternal(keepTmpFile: Boolean = false) {
    runCatching { videoCodec?.stop() }
    runCatching { videoCodec?.release() }
    runCatching { audioCodec?.stop() }
    runCatching { audioCodec?.release() }
    runCatching { inputSurface?.release() }
    runCatching { muxer?.release() }
    videoCodec = null
    audioCodec = null
    inputSurface = null
    muxer = null
    muxerStarted = false
    preStartQueue.clear()
    if (!keepTmpFile) {
      runCatching { tmpFile?.delete() }
    }
    tmpFile = null
  }

  fun release() {
    active.set(false)
    executor.execute { cleanupInternal(keepTmpFile = false) }
    executor.shutdown()
  }

  companion object {
    fun listSavedRecordings(ctx: Context): List<RecordingItem> {
      val out = mutableListOf<RecordingItem>()
      val proj = arrayOf(
        MediaStore.Video.Media._ID,
        MediaStore.Video.Media.DISPLAY_NAME,
        MediaStore.Video.Media.DURATION,
        MediaStore.Video.Media.SIZE,
        MediaStore.Video.Media.DATE_ADDED,
      )
      val sel = "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?"
      val args = arrayOf("Nido_%")
      val sort = "${MediaStore.Video.Media.DATE_ADDED} DESC"
      runCatching {
        ctx.contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, proj, sel, args, sort)?.use { c ->
          val idCol = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
          val nameCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
          val durCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
          val sizeCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
          val dateCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
          while (c.moveToNext()) {
            val id = c.getLong(idCol)
            out.add(
              RecordingItem(
                id = id,
                uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id),
                displayName = c.getString(nameCol) ?: "Nido Video.mp4",
                durationMs = c.getLong(durCol),
                sizeBytes = c.getLong(sizeCol),
                dateAddedSec = c.getLong(dateCol),
              ),
            )
          }
        }
      }
      return out
    }

    fun deleteRecording(ctx: Context, uri: Uri): Boolean =
      runCatching { ctx.contentResolver.delete(uri, null, null) > 0 }.getOrDefault(false)
  }
}
