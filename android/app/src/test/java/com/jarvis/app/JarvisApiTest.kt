package com.jarvis.app

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class JarvisApiTest {
    private val api = JarvisApi()

    private fun ask(response: MockResponse, check: (MockWebServer, Reply) -> Unit) = MockWebServer().use { server ->
        server.enqueue(response)
        val call = api.newCall(server.url("/").toString(), " bimat ", "Xin chào", "s1")!!
        check(server, api.execute(call))
    }

    @Test
    fun sendsRequestAndReadsReply() =
        ask(MockResponse().setBody("""{"say":"Chào bạn","actions":[],"session_id":"s2"}""")) { server, reply ->
            assertEquals(Reply(true, "Chào bạn", "s2"), reply)
            val request = server.takeRequest()
            assertEquals("POST /ask HTTP/1.1", request.requestLine)
            assertEquals("Bearer bimat", request.getHeader("Authorization"))
            val body = JSONObject(request.body.readUtf8())
            assertEquals("Xin chào", body.getString("text"))
            assertEquals("s1", body.getString("session_id"))
        }

    @Test
    fun readsServerErrorMessage() =
        ask(MockResponse().setResponseCode(401).setBody("""{"say":"Sai token","session_id":""}""")) { _, reply ->
            assertEquals(Reply(false, "Sai token", null), reply)
        }

    @Test
    fun rejectsNonJson() = ask(MockResponse().setBody("<html>")) { _, reply -> assertFalse(reply.ok) }

    @Test
    fun rejectsBadSettings() {
        assertNull(api.newCall("100.1.1.1:8787", "t", "a", null))
        assertNull(api.newCall("http://100.1.1.1:8787", " ", "a", null))
        assertNull(api.newCall("http://100.1.1.1:8787", "mã\n", "a", null))
        assertNotNull(api.newCall("http://100.1.1.1:8787/", "t", "a", null))
    }

    /** Gọi server thật, chỉ chạy khi có biến môi trường JARVIS_TEST_URL và JARVIS_TEST_TOKEN. */
    @Test
    fun talksToRealServer() {
        val url = System.getenv("JARVIS_TEST_URL")
        val token = System.getenv("JARVIS_TEST_TOKEN")
        assumeTrue(url != null && token != null)
        val first = api.execute(api.newCall(url!!, token!!, "Số may mắn của tôi là 27, nhớ nhé", null)!!)
        assertTrue(first.say, first.ok)
        val second = api.execute(api.newCall(url, token, "Số may mắn của tôi là số mấy?", first.sessionId)!!)
        println("Câu 1: ${first.say}\nCâu 2: ${second.say}")
        assertTrue(second.say, second.ok)
    }
}
