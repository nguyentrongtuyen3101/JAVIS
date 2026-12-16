package com.jarvis.app

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call

/** STANDBY: chế độ rảnh tay, đang chờ gọi tên. LISTENING: đang nghe lệnh, không cần gọi tên. */
enum class Phase { IDLE, STANDBY, LISTENING, THINKING, SPEAKING }

class JarvisViewModel(private val app: Application) : AndroidViewModel(app) {
    val settings = Settings(app)

    var phase by mutableStateOf(Phase.IDLE)
        private set
    var heard by mutableStateOf("")
        private set
    var answer by mutableStateOf("")
        private set
    var isError by mutableStateOf(false)
        private set
    var ttsMissing by mutableStateOf(false)
        private set
    var handsFree by mutableStateOf(settings.handsFree)
        private set

    /** Câu vừa nghe được khi chờ gọi tên, hiện ra để người dùng biết máy ghi "Jarvis" thành chữ gì. */
    var overheard by mutableStateOf("")
        private set
    var showSettings by mutableStateOf(settings.token.isEmpty())

    private val api = JarvisApi()
    private var sessionId: String? = null
    private var call: Call? = null
    private var visible = false
    private var waking = false // máy nghe đang chờ từ gọi, không phải nghe lệnh
    private var wakeRetry: Job? = null
    private var wakeFailures = 0

    private val muter = Muter(app)
    private val listener = Listener(app, ::onPartial, ::onHeard, ::onHearError)
    private val speaker = Speaker(
        app,
        onDone = {
            when {
                phase == Phase.SPEAKING -> afterSpeech()
                phase == Phase.THINKING && handsFree -> startWake() // vừa đọc xong câu nhận việc
            }
        },
        onUnavailable = { ttsMissing = true },
    )

    /** Nút lớn: bấm để nói, bấm lần nữa để gửi ngay, huỷ chờ hoặc ngừng đọc. */
    fun onMainButton() = when (phase) {
        Phase.IDLE, Phase.STANDBY -> listenCommand()
        Phase.LISTENING -> listener.finish()
        Phase.THINKING -> {
            cancelAsk()
            speaker.stop()
            rest()
        }
        Phase.SPEAKING -> {
            speaker.stop()
            rest()
        }
    }

    fun changeHandsFree(on: Boolean) {
        handsFree = on
        settings.handsFree = on
        when {
            phase == Phase.IDLE || phase == Phase.STANDBY -> rest()
            phase == Phase.THINKING -> if (on) startWake() else stopHearing()
        }
    }

    /** Về trạng thái nghỉ: chờ gọi tên nếu đang rảnh tay. */
    private fun rest() {
        stopHearing()
        overheard = ""
        val hasMic = ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (handsFree && visible && hasMic) {
            phase = Phase.STANDBY
            startWake()
        } else {
            phase = Phase.IDLE
        }
    }

    private fun startWake() {
        if (!visible) return
        waking = true
        muter.set(true)
        listener.start()
    }

    private fun retryWake(waitMs: Long) {
        wakeRetry?.cancel()
        wakeRetry = viewModelScope.launch {
            delay(waitMs)
            if (waking && handsFree) startWake()
        }
    }

    private fun stopHearing() {
        wakeRetry?.cancel()
        waking = false
        listener.cancel()
        muter.set(false)
    }

    private fun listenCommand() {
        stopHearing()
        heard = ""
        isError = false
        phase = Phase.LISTENING
        listener.start()
    }

    /** Rảnh tay thì đọc xong nghe tiếp một câu, để hỏi thêm hoặc nói "đồng ý" mà không cần gọi tên. */
    private fun afterSpeech() = if (handsFree && visible) listenCommand() else rest()

    private fun onPartial(text: String) {
        if (waking) overheard = text else heard = text
    }

    private fun onHeard(text: String) {
        if (!waking) {
            ask(text)
            return
        }
        wakeFailures = 0
        overheard = text
        val command = WakeWord.command(text, settings.wakeWords)
        when {
            command == null -> retryWake(WAKE_GAP_MS)
            phase == Phase.THINKING ->
                if (WakeWord.isStop(command)) {
                    cancelAsk()
                    say("Tôi dừng rồi.", error = false)
                } else {
                    retryWake(WAKE_GAP_MS)
                }
            command.isEmpty() -> say("Dạ.", error = false)
            else -> ask(command)
        }
    }

    private fun onHearError(kind: HearError, message: String) {
        if (kind == HearError.NOT_ALLOWED) {
            handsFree = false
            settings.handsFree = false
            if (phase == Phase.THINKING) stopHearing() else say(message, error = true)
            return
        }
        if (waking) {
            wakeFailures = if (kind == HearError.NOT_HEARD) 0 else wakeFailures + 1
            retryWake(if (wakeFailures == 0) WAKE_GAP_MS else minOf(10_000L, 1_000L * wakeFailures))
            return
        }
        if (handsFree) {
            // Không đọc lỗi thành tiếng, để không lặp lại mãi khi người dùng chỉ đơn giản là im lặng.
            if (kind != HearError.NOT_HEARD) {
                answer = message
                isError = true
            }
            rest()
        } else {
            say(message, error = true)
        }
    }

    fun ask(text: String) {
        stopHearing()
        speaker.stop()
        heard = text
        answer = ""
        isError = false
        val newCall = api.newCall(settings.server, settings.token, text, sessionId)
        if (newCall == null) {
            say("Địa chỉ server hoặc token chưa đúng, bạn mở Cài đặt để sửa nhé.", error = true)
            return
        }
        call = newCall
        phase = Phase.THINKING
        // Đáp lại ngay để người dùng biết đã nghe. Đọc xong mới nghe "Jarvis dừng lại", để micro không thu tiếng của chính máy.
        if (!speaker.speak(ACKS.random()) && handsFree) startWake()
        viewModelScope.launch {
            val reply = withContext(Dispatchers.IO) { api.execute(newCall) }
            if (call !== newCall) return@launch // đã huỷ hoặc có câu mới
            call = null
            if (reply.ok) sessionId = reply.sessionId
            say(reply.say, error = !reply.ok)
        }
    }

    /** Ngắt kết nối thì server cũng dừng Claude. */
    private fun cancelAsk() {
        val c = call
        call = null
        viewModelScope.launch(Dispatchers.IO) { c?.cancel() }
    }

    private fun say(text: String, error: Boolean) {
        stopHearing()
        answer = text
        isError = error
        if (speaker.speak(text)) phase = Phase.SPEAKING else afterSpeech()
    }

    fun newConversation() {
        if (phase == Phase.THINKING) cancelAsk()
        speaker.stop()
        sessionId = null
        heard = ""
        answer = ""
        isError = false
        rest()
    }

    fun onMicDenied() = say("Bạn cần cho phép dùng micro, hoặc gõ chữ bên dưới.", error = true)

    fun onVisible() {
        if (visible) return
        visible = true
        when (phase) {
            Phase.IDLE -> rest()
            Phase.THINKING -> if (handsFree) startWake()
            else -> Unit
        }
    }

    /** Không thu âm khi app bị ẩn. */
    fun onHidden() {
        visible = false
        stopHearing()
        if (phase == Phase.LISTENING || phase == Phase.STANDBY) phase = Phase.IDLE
    }

    override fun onCleared() {
        stopHearing()
        speaker.release()
        call?.let { c -> Thread { c.cancel() }.start() }
    }

    private companion object {
        const val WAKE_GAP_MS = 250L
        val ACKS = listOf("Dạ, để tôi làm ngay.", "Vâng, chờ tôi một chút nhé.", "Dạ, tôi nghe rồi, để tôi xử lý.")
    }
}
