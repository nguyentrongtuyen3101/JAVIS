package com.jarvis.app

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

enum class HearError { NOT_HEARD, NOT_ALLOWED, OTHER }

/** Nghe tiếng Việt. Mọi hàm phải gọi trên luồng chính. */
class Listener(
    private val context: Context,
    private val onPartial: (String) -> Unit,
    private val onResult: (String) -> Unit,
    private val onError: (HearError, String) -> Unit,
) {
    private var recognizer: SpeechRecognizer? = null

    fun start() {
        cancel()
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError(HearError.NOT_ALLOWED, "Điện thoại chưa có dịch vụ nhận giọng nói. Bạn cài hoặc bật app Google, hoặc gõ chữ bên dưới.")
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        recognizer = SpeechRecognizer.createSpeechRecognizer(context).also {
            it.setRecognitionListener(Callbacks(it))
            it.startListening(intent)
        }
    }

    /** Ngừng thu và lấy câu đã nghe được. */
    fun finish() {
        recognizer?.stopListening()
    }

    fun cancel() {
        recognizer?.destroy()
        recognizer = null
    }

    private inner class Callbacks(private val owner: SpeechRecognizer) : RecognitionListener {
        private fun text(b: Bundle?) =
            b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()

        override fun onPartialResults(partialResults: Bundle?) {
            if (recognizer !== owner) return
            text(partialResults).let { if (it.isNotEmpty()) onPartial(it) }
        }

        override fun onResults(results: Bundle?) {
            if (recognizer !== owner) return
            cancel()
            text(results).let { if (it.isEmpty()) onError(HearError.NOT_HEARD, NOT_HEARD) else onResult(it) }
        }

        override fun onError(error: Int) {
            if (recognizer !== owner) return
            cancel()
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                    onError(HearError.NOT_HEARD, NOT_HEARD)
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                    onError(HearError.OTHER, "Nhận giọng nói cần có mạng, bạn kiểm tra lại nhé.")
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> onError(
                    HearError.NOT_ALLOWED,
                    "Dịch vụ nhận giọng nói chưa được dùng micro. Bạn cấp quyền micro cho Jarvis và app Google nhé.",
                )
                else -> onError(HearError.OTHER, "Nhận giọng nói bị lỗi (mã $error), bạn thử lại nhé.")
            }
        }

        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private companion object {
        const val NOT_HEARD = "Tôi chưa nghe rõ, bạn nói lại nhé."
    }
}

/** Tắt tiếng nhạc khi chờ gọi tên, để không nghe tiếng "bíp" mỗi lần máy bắt đầu nghe lại. */
class Muter(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var muted = false

    fun set(on: Boolean) {
        if (on == muted) return
        if (on && audio.isStreamMute(AudioManager.STREAM_MUSIC)) return // người dùng tự tắt tiếng từ trước
        val direction = if (on) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
        muted = on
    }
}

/** Đọc tiếng Việt thành tiếng. */
class Speaker(context: Context, private val onDone: () -> Unit, private val onUnavailable: () -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private var ready = false
    private var lastId = 0

    private val tts: TextToSpeech = TextToSpeech(context) { status -> main.post { init(status) } }

    private fun init(status: Int) {
        ready = status == TextToSpeech.SUCCESS &&
            tts.setLanguage(Locale.forLanguageTag("vi-VN")) >= TextToSpeech.LANG_AVAILABLE
        if (!ready) {
            onUnavailable()
            return
        }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) = finished(utteranceId)

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = finished(utteranceId)
            override fun onError(utteranceId: String?, errorCode: Int) = finished(utteranceId)
        })
    }

    private fun finished(id: String?) {
        main.post { if (id == lastId.toString()) onDone() }
    }

    /** Đọc nối sau câu đang đọc dở. Trả về false nếu máy không đọc được, khi đó [onDone] không được gọi. */
    fun speak(text: String): Boolean {
        if (!ready) return false
        lastId++
        return tts.speak(text, TextToSpeech.QUEUE_ADD, null, lastId.toString()) == TextToSpeech.SUCCESS
    }

    fun stop() {
        lastId++
        tts.stop()
    }

    fun release() = tts.shutdown()
}
