package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.example.model.ManeuverType
import com.example.model.RoadSignType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

enum class VoiceEngineState {
  INITIALIZING,
  READY_VI,
  READY_FALLBACK,
  UNAVAILABLE,
}

data class VoiceStatus(
  val state: VoiceEngineState = VoiceEngineState.INITIALIZING,
  val label: String = "Đang khởi tạo giọng đọc...",
)

/**
 * On-device Vietnamese Text-to-Speech alert engine hosted inside HudRuntime so
 * spoken alerts keep playing through phone speakers, Bluetooth car audio, or
 * helmet intercoms even when the screen is locked or Google Maps is open.
 */
class VoiceAlertSpeaker(context: Context) : TextToSpeech.OnInitListener {
  private val appContext = context.applicationContext
  private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
  private var tts: TextToSpeech? = null

  @Volatile
  private var ready = false
  @Volatile
  private var muted = false

  private val _status = MutableStateFlow(VoiceStatus())
  val status: StateFlow<VoiceStatus> = _status.asStateFlow()

  private val speechAttrs: AudioAttributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
    .build()

  private var focusRequest: AudioFocusRequest? = null

  init {
    runCatching {
      tts = TextToSpeech(appContext, this)
    }.onFailure {
      _status.value = VoiceStatus(VoiceEngineState.UNAVAILABLE, "Máy chưa có dịch vụ đọc văn bản (TTS)")
    }
  }

  override fun onInit(initStatus: Int) {
    val engine = tts ?: return
    if (initStatus != TextToSpeech.SUCCESS) {
      ready = false
      _status.value = VoiceStatus(VoiceEngineState.UNAVAILABLE, "Không khởi tạo được loa đọc TTS")
      return
    }

    engine.setAudioAttributes(speechAttrs)
    engine.setSpeechRate(1.04f)
    engine.setPitch(1.0f)

    val viLocale = Locale.forLanguageTag("vi-VN")
    val langRes = engine.setLanguage(viLocale)
    val viReady = langRes != TextToSpeech.LANG_MISSING_DATA && langRes != TextToSpeech.LANG_NOT_SUPPORTED
    if (!viReady) {
      // Fallback to system default so alerts still play even if vi-VN pack is missing
      engine.setLanguage(Locale.getDefault())
      _status.value = VoiceStatus(
        VoiceEngineState.READY_FALLBACK,
        "Sẵn sàng (nên tải gói giọng Tiếng Việt trong Cài đặt TTS)",
      )
    } else {
      _status.value = VoiceStatus(VoiceEngineState.READY_VI, "Loa Tiếng Việt sẵn sàng")
    }

    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
      override fun onStart(utteranceId: String?) = Unit
      override fun onDone(utteranceId: String?) {
        abandonAudioFocus()
      }
      @Deprecated("Deprecated in Java")
      override fun onError(utteranceId: String?) {
        abandonAudioFocus()
      }
      override fun onError(utteranceId: String?, errorCode: Int) {
        abandonAudioFocus()
      }
    })

    ready = true
  }

  fun setMuted(isMuted: Boolean) {
    muted = isMuted
    if (isMuted) {
      stop()
    }
  }

  fun speak(text: String, interrupt: Boolean = false) {
    if (muted || text.isBlank() || !ready) return
    val engine = tts ?: return
    requestAudioFocus()
    val queueMode = if (interrupt) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
    val utteranceId = UUID.randomUUID().toString()
    val params = Bundle().apply {
      putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
    }
    runCatching {
      engine.speak(text, queueMode, params, utteranceId)
    }.onFailure {
      abandonAudioFocus()
    }
  }

  fun testSpeak() {
    val wasMuted = muted
    muted = false
    speak("Cảnh báo bằng giọng nói đã sẵn sàng. Phía trước có camera phạt nguội cách 350 mét.", interrupt = true)
    muted = wasMuted
  }

  fun stop() {
    runCatching { tts?.stop() }
    abandonAudioFocus()
  }

  fun shutdown() {
    stop()
    runCatching { tts?.shutdown() }
    tts = null
    ready = false
  }

  private fun requestAudioFocus() {
    val am = audioManager ?: return
    runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
          .setAudioAttributes(speechAttrs)
          .setAcceptsDelayedFocusGain(false)
          .setOnAudioFocusChangeListener {}
          .build()
          .also { focusRequest = it }
        am.requestAudioFocus(req)
      } else {
        @Suppress("DEPRECATION")
        am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
      }
    }
  }

  private fun abandonAudioFocus() {
    val am = audioManager ?: return
    runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        focusRequest?.let { am.abandonAudioFocusRequest(it) }
      } else {
        @Suppress("DEPRECATION")
        am.abandonAudioFocus(null)
      }
    }
  }

  companion object {
    private fun formatDistVi(meters: Int): String {
      return when {
        meters <= 0 -> ""
        meters >= 1000 -> {
          val km = meters / 1000
          val rem = (meters % 1000) / 100
          if (rem > 0) " cách $km phẩy $rem kilômét" else " cách $km kilômét"
        }
        else -> " cách $meters mét"
      }
    }

    fun buildSpeedLimitPhrase(limit: Int, speedUnit: String): String {
      val unitVi = if (speedUnit == "mph") "dặm trên giờ" else "kilômét trên giờ"
      return "Tốc độ tối đa $limit $unitVi"
    }

    fun buildOverspeedPhrase(limit: Int): String =
      "Chú ý, vượt quá tốc độ tối đa $limit"

    fun buildCameraPhrase(alert: RoadSignType, distanceMeters: Int): String? {
      val distText = formatDistVi(distanceMeters)
      return when (alert) {
        RoadSignType.SPEED_CAM -> "Phía trước có camera phạt nguội$distText"
        RoadSignType.RED_LIGHT_CAM -> "Phía trước có camera đèn đỏ$distText"
        else -> null
      }
    }

    fun buildRoadSignPhrase(sign: RoadSignType, distanceMeters: Int): String? {
      val distText = formatDistVi(distanceMeters)
      return when (sign) {
        RoadSignType.RESIDENTIAL_IN -> "Sắp vào khu dân cư$distText"
        RoadSignType.RESIDENTIAL_OUT -> "Hết khu dân cư$distText"
        RoadSignType.NO_OVERTAKE -> "Chú ý biển cấm vượt$distText"
        RoadSignType.END_NO_OVERTAKE -> "Hết cấm vượt"
        RoadSignType.SHARP_TURN -> "Phía trước có khúc cua gấp$distText"
        RoadSignType.SCHOOL_ZONE -> "Chú ý khu vực trường học$distText"
        RoadSignType.END_SPEED_LIMIT -> "Hết giới hạn tốc độ"
        RoadSignType.END_ALL_RESTRICTIONS -> "Hết mọi lệnh cấm"
        RoadSignType.NO_ENTRY -> "Chú ý đường cấm đi vào$distText"
        RoadSignType.NO_LEFT_TURN -> "Cấm rẽ trái$distText"
        RoadSignType.NO_RIGHT_TURN -> "Cấm rẽ phải$distText"
        RoadSignType.NO_UTURN -> "Cấm quay đầu$distText"
        RoadSignType.NO_PARKING -> "Cấm đỗ xe"
        else -> null
      }
    }

    fun buildTurnPhrase(maneuver: ManeuverType, distValue: Int, distUnit: String): String {
      val unitVi = when (distUnit) {
        "km" -> "kilômét"
        "mi" -> "dặm"
        "ft" -> "bộ"
        else -> "mét"
      }
      val distClause = if (distValue > 0) " sau $distValue $unitVi" else ""
      return when (maneuver) {
        ManeuverType.STRAIGHT -> "Tiếp tục đi thẳng$distClause"
        ManeuverType.SLIGHT_LEFT -> "Đi chếch sang trái$distClause"
        ManeuverType.LEFT -> "Rẽ trái$distClause"
        ManeuverType.SHARP_LEFT -> "Rẽ gắt sang trái$distClause"
        ManeuverType.SLIGHT_RIGHT -> "Đi chếch sang phải$distClause"
        ManeuverType.RIGHT -> "Rẽ phải$distClause"
        ManeuverType.SHARP_RIGHT -> "Rẽ gắt sang phải$distClause"
        ManeuverType.UTURN -> "Quay đầu xe$distClause"
        ManeuverType.ROUNDABOUT -> "Đi vào vòng xuyến$distClause"
        ManeuverType.ARRIVE -> "Sắp đến nơi$distClause"
      }
    }
  }
}
