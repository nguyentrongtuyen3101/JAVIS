package com.jarvis.app

import java.io.IOException
import java.io.InterruptedIOException
import java.net.UnknownServiceException
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject

/** Câu trả lời của server. [ok] là false khi có lỗi, lúc đó [say] là câu báo lỗi. */
data class Reply(val ok: Boolean, val say: String, val sessionId: String?)

class JarvisApi {
    // Phải dài hơn CLAUDE_TIMEOUT (5 phút) của server.
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(330, TimeUnit.SECONDS)
        .callTimeout(340, TimeUnit.SECONDS)
        .build()

    /** Trả về null nếu địa chỉ hoặc token không hợp lệ. */
    fun newCall(server: String, token: String, text: String, sessionId: String?): Call? {
        val url = server.trim().toHttpUrlOrNull()?.newBuilder()?.encodedPath("/ask")?.build() ?: return null
        val cleanToken = token.trim()
        if (cleanToken.isEmpty() || cleanToken.any { it !in '!'..'~' }) return null
        val body = JSONObject().put("text", text).put("session_id", sessionId.orEmpty())
        return client.newCall(
            Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $cleanToken")
                .post(body.toString().toRequestBody(JSON))
                .build(),
        )
    }

    /** Chạy trên luồng nền. */
    fun execute(call: Call): Reply = try {
        call.execute().use { response ->
            val json = JSONObject(response.body?.string().orEmpty())
            val say = json.optString("say")
            if (say.isBlank()) {
                Reply(false, "Server trả lời không đúng dạng.", null)
            } else {
                Reply(response.isSuccessful, say, json.optString("session_id").ifBlank { null })
            }
        }
    } catch (e: JSONException) {
        Reply(false, "Server trả lời không đúng dạng.", null)
    } catch (e: UnknownServiceException) {
        Reply(false, "Địa chỉ này chưa được phép trong app. Hãy dùng IP Tailscale của máy tính.", null)
    } catch (e: InterruptedIOException) {
        Reply(false, "Máy tính không trả lời kịp. Bạn kiểm tra Tailscale và server nhé.", null)
    } catch (e: IOException) {
        Reply(false, "Không kết nối được tới máy tính. Bạn kiểm tra Tailscale và server nhé.", null)
    }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
