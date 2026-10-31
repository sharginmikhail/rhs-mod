package com.mshar.rhstv

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Records the microphone (on Google TV: the remote's, bridged by the system) as 16 kHz mono
 * PCM for as long as asked. Unlike the system recognizer it never decides on its own that the
 * phrase is over: the viewer holds OK, and the recording lasts until they let go.
 */
class Recorder {
  /** Loudness of every 100 ms, from the recording thread. */
  var onLevel: (rms: Int) -> Unit = {}

  @Volatile private var running = false
  private var thread: Thread? = null
  private val pcm = ByteArrayOutputStream()

  /** Milliseconds recorded so far. */
  val durationMs: Long
    get() = (pcm.size() / BYTES_PER_MS).toLong()

  @SuppressLint("MissingPermission") // the caller asks for RECORD_AUDIO first
  fun start(): Boolean {
    if (running) return true
    val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
    val record =
        runCatching {
              AudioRecord(
                  MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                  AudioFormat.ENCODING_PCM_16BIT, maxOf(min, RATE * 2))
            }
            .getOrNull()
            ?.takeIf { it.state == AudioRecord.STATE_INITIALIZED } ?: return false
    pcm.reset()
    running = true
    record.startRecording()
    thread =
        Thread {
              val chunk = ShortArray(RATE / 10)
              val bytes = ByteBuffer.allocate(chunk.size * 2).order(ByteOrder.LITTLE_ENDIAN)
              try {
                while (running && pcm.size() < MAX_MS * BYTES_PER_MS) {
                  val n = record.read(chunk, 0, chunk.size)
                  if (n <= 0) break
                  bytes.clear()
                  var sum = 0.0
                  for (i in 0 until n) {
                    bytes.putShort(chunk[i])
                    sum += chunk[i].toDouble() * chunk[i]
                  }
                  synchronized(pcm) { pcm.write(bytes.array(), 0, n * 2) }
                  onLevel(sqrt(sum / n).toInt())
                }
              } finally {
                runCatching { record.stop() }
                record.release()
                running = false
              }
            }
            .apply {
              name = "RhsRecorder"
              start()
            }
    Log.d(TAG, "recording")
    return true
  }

  /** Stops and returns the recording as a WAV file. */
  fun stop(): ByteArray {
    running = false
    thread?.join(1000)
    thread = null
    val data = synchronized(pcm) { pcm.toByteArray() }
    Log.d(TAG, "recorded ${data.size / BYTES_PER_MS} ms")
    return wav(data)
  }

  fun cancel() {
    running = false
    thread = null
  }

  companion object {
    const val RATE = 16000
    private const val BYTES_PER_MS = RATE * 2 / 1000
    private const val MAX_MS = 20_000
    private const val TAG = "RhsRec"

    /** A 16-bit mono PCM WAV around [pcm]. */
    fun wav(pcm: ByteArray): ByteArray {
      val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
      header.put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVE".toByteArray())
      header.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
      header.put("data".toByteArray()).putInt(pcm.size)
      return header.array() + pcm
    }
  }
}
