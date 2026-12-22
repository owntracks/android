package org.owntracks.android.services

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import timber.log.Timber

/**
 * Sound on the sender's own phone during an SOS. A manual SOS is silent (it may be sent with someone
 * dangerous nearby); the person can choose "Sound alarm" to draw attention. An SOS sent because a crash
 * or fall went unanswered chirps every [BEACON_EVERY_MS], so people nearby can find someone who can't
 * answer. Both use the alarm stream, which plays in silent mode, and force its volume to maximum while
 * they play (put back afterwards): this is for being heard across a forest, not for comfort. The siren
 * is generated, not the user's alarm tone, which may be a gentle tune. Everything stops when the SOS ends.
 */
@Singleton
class SosSiren @Inject constructor(@param:ApplicationContext private val context: Context) {
  private val handler = Handler(Looper.getMainLooper())
  private val mutableSounding = MutableStateFlow(false)
  private var siren: AudioTrack? = null
  private var savedAlarmVolume: Int? = null
  private val audio by lazy { context.getSystemService(AudioManager::class.java) }
  private val camera by lazy { context.getSystemService(CameraManager::class.java) }
  private val torchId: String? by lazy {
    try {
      camera?.cameraIdList?.firstOrNull {
        camera.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
      }
    } catch (e: Exception) {
      Timber.w(e, "No torch")
      null
    }
  }
  private var strobeStep = 0

  /** S O S in Morse on the torch, over and over, while the siren plays: seen at night where sound gets lost */
  private val strobe =
      object : Runnable {
        override fun run() {
          val (on, ms) = SOS_MORSE[strobeStep % SOS_MORSE.size]
          strobeStep++
          torch(on)
          handler.postDelayed(this, ms)
        }
      }

  private fun torch(on: Boolean) {
    val id = torchId ?: return
    try {
      camera?.setTorchMode(id, on)
    } catch (e: Exception) {
      Timber.w(e, "Torch unavailable (camera in use?)") // keep going: the siren still sounds
    }
  }
  private var beaconOn = false
  private var wakeLock: PowerManager.WakeLock? = null

  /** The "Sound alarm" siren is playing */
  val sounding: StateFlow<Boolean>
    get() = mutableSounding

  private val chirp =
      object : Runnable {
        override fun run() {
          maxVolume()
          try {
            ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME).run {
              startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 900)
              handler.postDelayed({ release() }, 1_200)
            }
          } catch (e: RuntimeException) {
            Timber.w(e, "Beacon tone failed")
          }
          handler.postDelayed(this, BEACON_EVERY_MS)
        }
      }

  /** Called by the service whenever the SOS state changes */
  fun onSosChanged(reason: SosReason?) =
      handler.post {
        val beacon = reason == SosReason.CRASH || reason == SosReason.FALL
        if (beacon && !beaconOn) {
          beaconOn = true
          // Keep chirping with the screen off; the SOS already keeps location running
          wakeLock =
              context
                  .getSystemService(PowerManager::class.java)
                  .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "trailkeep:sosbeacon")
                  .apply { acquire(BEACON_MAX_MS) }
          handler.post(chirp)
        } else if (!beacon && beaconOn) {
          stopBeacon()
        }
        if (reason == null) {
          stopSiren()
          restoreVolume()
        }
      }

  fun toggleSiren() = handler.post { if (siren == null) startSiren() else stopSiren() }

  private fun startSiren() {
    maxVolume()
    try {
      val samples = sirenWail(SAMPLE_RATE)
      siren =
          AudioTrack.Builder()
              .setAudioAttributes(
                  AudioAttributes.Builder()
                      .setUsage(AudioAttributes.USAGE_ALARM)
                      .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                      .build(),
              )
              .setAudioFormat(
                  AudioFormat.Builder()
                      .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                      .setSampleRate(SAMPLE_RATE)
                      .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                      .build(),
              )
              .setTransferMode(AudioTrack.MODE_STATIC)
              .setBufferSizeInBytes(samples.size * 2)
              .build()
              .apply {
                write(samples, 0, samples.size)
                setLoopPoints(0, samples.size, -1) // loop until stopped
                setVolume(AudioTrack.getMaxVolume())
                play()
              }
      mutableSounding.value = true
      strobeStep = 0
      handler.post(strobe)
    } catch (e: Exception) {
      Timber.e(e, "Could not play the SOS siren")
      siren = null
    }
  }

  private fun stopSiren() {
    handler.removeCallbacks(strobe)
    torch(false)
    siren?.run {
      try {
        stop()
      } catch (_: IllegalStateException) {}
      release()
    }
    siren = null
    mutableSounding.value = false
    if (!beaconOn) restoreVolume()
  }

  /** Alarm stream to full; remembers the user's level once so it can be put back */
  private fun maxVolume() {
    try {
      if (savedAlarmVolume == null) savedAlarmVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
      audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
    } catch (e: SecurityException) {
      Timber.w(e, "Not allowed to raise the alarm volume (Do Not Disturb?)")
    }
  }

  private fun restoreVolume() {
    val saved = savedAlarmVolume ?: return
    savedAlarmVolume = null
    try {
      audio.setStreamVolume(AudioManager.STREAM_ALARM, saved, 0)
    } catch (e: SecurityException) {
      Timber.w(e, "Could not restore the alarm volume")
    }
  }

  private fun stopBeacon() {
    beaconOn = false
    handler.removeCallbacks(chirp)
    wakeLock?.takeIf { it.isHeld }?.release()
    wakeLock = null
    if (siren == null) restoreVolume()
  }

  companion object {
    const val SAMPLE_RATE = 44_100

    /** Morse unit for the torch; 250 ms reads clearly from a distance */
    private const val UNIT_MS = 250L

    /** (torch on, duration): dot 1 unit, dash 3, gap 1 inside a letter, 3 between letters, 7 between words */
    val SOS_MORSE: List<Pair<Boolean, Long>> = buildList {
      fun letter(vararg units: Int) =
          units.forEachIndexed { i, u ->
            add(true to u * UNIT_MS)
            add(false to (if (i == units.lastIndex) 3 else 1) * UNIT_MS)
          }
      letter(1, 1, 1)
      letter(3, 3, 3)
      letter(1, 1, 1)
      add(false to 4 * UNIT_MS) // 3 already after the last letter: 7 in all
    }
    const val BEACON_EVERY_MS = 15_000L

    /**
     * One second of siren: a wail from [LOW_HZ] up to [HIGH_HZ] and back, where hearing is most
     * sensitive and phone speakers are loudest. The sine is driven into clipping, close to a square
     * wave: harsher, with harmonics that carry, and louder at the same peak level.
     */
    fun sirenWail(rate: Int): ShortArray {
      val n = rate // one second
      var phase = 0.0
      return ShortArray(n) { i ->
        val t = i.toDouble() / n
        val sweep = if (t < 0.5) t * 2 else (1 - t) * 2 // 0 → 1 → 0
        val hz = LOW_HZ + (HIGH_HZ - LOW_HZ) * sweep
        phase += 2 * Math.PI * hz / rate
        val v = (kotlin.math.sin(phase) * 4).coerceIn(-1.0, 1.0)
        (v * Short.MAX_VALUE).toInt().toShort()
      }
    }

    private const val LOW_HZ = 1_000.0
    private const val HIGH_HZ = 3_200.0
    /** shortcut: the beacon's wake lock lapses after 6 h; re-acquire it if SOSes outlast that */
    const val BEACON_MAX_MS = 6 * 60 * 60_000L
  }
}
