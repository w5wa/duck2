package com.example.data

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Low-latency 16kHz 16-bit mono PCM VoIP audio engine for two-way LAN / Wi-Fi Direct voice calls.
 * Captures real microphone frames (20ms = 640 bytes) and plays incoming remote frames via AudioTrack.
 */
class VoipAudioEngine(private val context: Context) {

  companion object {
    const val SAMPLE_RATE = 16_000
    const val SAMPLES_PER_FRAME = 320 // 20 ms
    const val FRAME_BYTES = SAMPLES_PER_FRAME * 2 // 640 bytes (16-bit mono PCM)
  }

  private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  private val running = AtomicBoolean(false)
  private val muted = AtomicBoolean(false)
  private var captureJob: Job? = null

  private var audioRecord: AudioRecord? = null
  private var audioTrack: AudioTrack? = null
  private var echoCanceler: AcousticEchoCanceler? = null
  private var noiseSuppressor: NoiseSuppressor? = null

  @Volatile private var previousAudioMode: Int = AudioManager.MODE_NORMAL
  @Volatile private var speakerEnabled: Boolean = true

  fun isRunning(): Boolean = running.get()

  fun setMuted(isMuted: Boolean) {
    muted.set(isMuted)
  }

  @Suppress("DEPRECATION")
  fun setSpeakerphone(enabled: Boolean) {
    speakerEnabled = enabled
    val mgr = audioManager ?: return
    runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (enabled) {
          val speaker =
            mgr.availableCommunicationDevices.firstOrNull {
              it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            }
          if (speaker != null) {
            mgr.setCommunicationDevice(speaker)
          }
        } else {
          val earpiece =
            mgr.availableCommunicationDevices.firstOrNull {
              it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
            }
          if (earpiece != null) {
            mgr.setCommunicationDevice(earpiece)
          } else {
            mgr.clearCommunicationDevice()
          }
        }
      } else {
        mgr.isSpeakerphoneOn = enabled
      }
    }
  }

  @SuppressLint("MissingPermission")
  fun start(
    speakerOn: Boolean,
    hasMicPermission: Boolean,
    onOutgoingFrame: (pcmBytes: ByteArray, level: Float) -> Unit,
    onMicStatusChanged: (available: Boolean, statusNote: String) -> Unit,
  ) {
    if (running.getAndSet(true)) return

    speakerEnabled = speakerOn
    runCatching {
      audioManager?.let { mgr ->
        previousAudioMode = mgr.mode
        mgr.mode = AudioManager.MODE_IN_COMMUNICATION
        setSpeakerphone(speakerOn)
      }
    }

    // Start playback AudioTrack for incoming remote PCM frames
    runCatching {
      val minPlayBuf =
        AudioTrack.getMinBufferSize(
          SAMPLE_RATE,
          AudioFormat.CHANNEL_OUT_MONO,
          AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(FRAME_BYTES * 4)

      val track =
        AudioTrack.Builder()
          .setAudioAttributes(
            AudioAttributes.Builder()
              .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
              .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
              .build()
          )
          .setAudioFormat(
            AudioFormat.Builder()
              .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
              .setSampleRate(SAMPLE_RATE)
              .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
              .build()
          )
          .setBufferSizeInBytes(minPlayBuf)
          .setTransferMode(AudioTrack.MODE_STREAM)
          .build()

      track.play()
      audioTrack = track
    }

    // Start capture AudioRecord if permission granted
    if (!hasMicPermission) {
      onMicStatusChanged(false, "MIC PERMISSION OFF — LISTEN ONLY")
      return
    }

    captureJob =
      scope.launch {
        val minRecBuf =
          AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
          )
        if (minRecBuf <= 0) {
          onMicStatusChanged(false, "MIC UNAVAILABLE — LISTEN ONLY")
          return@launch
        }

        val recorder =
          try {
            AudioRecord(
              MediaRecorder.AudioSource.VOICE_COMMUNICATION,
              SAMPLE_RATE,
              AudioFormat.CHANNEL_IN_MONO,
              AudioFormat.ENCODING_PCM_16BIT,
              minRecBuf.coerceAtLeast(FRAME_BYTES * 4),
            )
          } catch (_: Exception) {
            null
          }

        if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
          runCatching { recorder?.release() }
          onMicStatusChanged(false, "NO MIC HARDWARE — LISTEN ONLY")
          return@launch
        }

        audioRecord = recorder
        val sessionId = recorder.audioSessionId
        runCatching {
          if (AcousticEchoCanceler.isAvailable()) {
            echoCanceler = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
          }
          if (NoiseSuppressor.isAvailable()) {
            noiseSuppressor = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
          }
        }

        runCatching {
          recorder.startRecording()
          onMicStatusChanged(true, "PCM 16kHz · ECHO CANCEL")
        }.onFailure {
          onMicStatusChanged(false, "MIC START FAILED")
          return@launch
        }

        val frameBuffer = ByteArray(FRAME_BYTES)
        while (isActive && running.get()) {
          val read =
            try {
              recorder.read(frameBuffer, 0, frameBuffer.size)
            } catch (_: Exception) {
              break
            }
          if (read <= 0) {
            delay(10)
            continue
          }
          if (muted.get()) {
            onOutgoingFrame(ByteArray(0), 0f)
            delay(18)
            continue
          }
          val frameCopy = if (read == frameBuffer.size) frameBuffer.copyOf() else frameBuffer.copyOf(read)
          val level = computeRmsLevel(frameCopy)
          onOutgoingFrame(frameCopy, level)
        }
      }
  }

  /** Plays an incoming PCM 16-bit frame and returns its normalized RMS level (0..1). */
  fun playIncomingFrame(pcmBytes: ByteArray): Float {
    if (!running.get() || pcmBytes.isEmpty()) return 0f
    val level = computeRmsLevel(pcmBytes)
    runCatching {
      audioTrack?.write(pcmBytes, 0, pcmBytes.size, AudioTrack.WRITE_NON_BLOCKING)
    }
    return level
  }

  @Suppress("DEPRECATION")
  fun stop() {
    if (!running.getAndSet(false)) return
    captureJob?.cancel()
    captureJob = null

    runCatching { echoCanceler?.release() }
    echoCanceler = null
    runCatching { noiseSuppressor?.release() }
    noiseSuppressor = null

    runCatching {
      audioRecord?.stop()
      audioRecord?.release()
    }
    audioRecord = null

    runCatching {
      audioTrack?.pause()
      audioTrack?.flush()
      audioTrack?.release()
    }
    audioTrack = null

    runCatching {
      audioManager?.let { mgr ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
          mgr.clearCommunicationDevice()
        } else {
          mgr.isSpeakerphoneOn = false
        }
        mgr.mode = previousAudioMode
      }
    }
  }

  fun computeRmsLevel(pcm16Le: ByteArray): Float {
    if (pcm16Le.size < 2) return 0f
    var sum = 0.0
    var count = 0
    var i = 0
    while (i + 1 < pcm16Le.size) {
      val sample = ((pcm16Le[i + 1].toInt() shl 8) or (pcm16Le[i].toInt() and 0xFF)).toShort().toDouble()
      val norm = sample / 32768.0
      sum += norm * norm
      count++
      i += 2
    }
    if (count == 0) return 0f
    return (sqrt(sum / count) * 3.8).toFloat().coerceIn(0f, 1f)
  }
}
