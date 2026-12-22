package org.owntracks.android.net.trailkeep

import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TrailkeepApiTest {
  private val server = MockWebServer()

  @After fun tearDown() = server.shutdown()

  private fun api() = TrailkeepApi(OkHttpClient(), server.url("/pub").toString(), "test", "test")

  @Test
  fun `server base drops the publish path`() {
    assertEquals("http://192.168.0.240:8080", TrailkeepApi.serverBase("http://192.168.0.240:8080/pub"))
    assertEquals("https://tk.example", TrailkeepApi.serverBase("https://tk.example/pub/"))
  }

  @Test
  fun `username comes from the contact's topic`() {
    assertEquals("mila", TrailkeepApi.usernameOf("owntracks/mila/phone"))
    assertEquals(null, TrailkeepApi.usernameOf("NOID"))
  }

  @Test
  fun `invites into a group with the phone's login`() {
    server.enqueue(MockResponse().setBody("""{"url":"http://x/join/abc","expiresAt":1}"""))
    assertEquals("http://x/join/abc", api().createInvite(7))
    val request = server.takeRequest()
    assertEquals("POST", request.method)
    assertEquals("/api/invites", request.path)
    assertEquals("Basic dGVzdDp0ZXN0", request.getHeader("Authorization"))
    assertEquals("""{"groupId":7}""", request.body.readUtf8())
  }

  @Test
  fun `reads groups with their members, ignoring unknown fields`() {
    server.enqueue(
        MockResponse()
            .setBody("""[{"id":1,"name":"Family","extra":true,"members":[{"username":"mila","name":"Mila Petrova"}]}]"""),
    )
    val groups = api().myGroups()
    assertEquals("Family", groups.single().name)
    assertEquals("mila", groups.single().members.single().username)
  }

  @Test
  fun `group names are JSON-escaped`() {
    server.enqueue(MockResponse().setBody("""{"id":9,"name":"x"}"""))
    assertEquals(9L, api().createGroup("Mum's \"crew\""))
    assertEquals("""{"name":"Mum's \"crew\""}""", server.takeRequest().body.readUtf8())
  }

  @Test
  fun `shows the server's own explanation on failure`() {
    server.enqueue(MockResponse().setResponseCode(401).setBody("Wrong username or password.\n"))
    val e = assertThrows(IOException::class.java) { api().myGroups() }
    assertEquals("Wrong username or password.", e.message)
  }

  @Test
  fun `reads invite codes from scanned links`() {
    val code = "a".repeat(32)
    assertEquals(code, TrailkeepApi.inviteCode("http://192.168.0.240:8080/join/$code"))
    assertEquals(code, TrailkeepApi.inviteCode(" https://tk.example.org/sub/join/$code/ "))
    assertEquals(null, TrailkeepApi.inviteCode("https://tk.example.org/join/"))
    assertEquals(null, TrailkeepApi.inviteCode("owntracks:///config?inline=abc"))
    assertEquals(null, TrailkeepApi.inviteCode("https://evil.example/x?u=https://tk/join/$code"))
  }

  @Test
  fun `matches the invite's server to the phone's`() {
    val pub = "http://192.168.0.240:8080/pub"
    assertEquals(true, TrailkeepApi.sameServer("http://192.168.0.240:8080/join/x", pub))
    assertEquals(false, TrailkeepApi.sameServer("http://192.168.0.240:9090/join/x", pub))
    assertEquals(false, TrailkeepApi.sameServer("https://192.168.0.240:8080/join/x", pub))
    assertEquals(false, TrailkeepApi.sameServer("http://other:8080/join/x", pub))
  }

  @Test
  fun `joins with an invite and returns the group's name`() {
    server.enqueue(MockResponse().setBody("""{"id":3,"name":"Climbing"}"""))
    assertEquals("Climbing", api().joinInvite("abc"))
    assertEquals("/api/invites/abc/join", server.takeRequest().path)
  }
}
