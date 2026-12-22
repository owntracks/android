package org.owntracks.android.net.trailkeep

import java.io.IOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable data class GroupMember(val username: String, val name: String)

@Serializable data class TrailkeepGroup(val id: Long, val name: String, val members: List<GroupMember>)

/**
 * The Trailkeep server's member API (groups, invites), signed in with this phone's own username
 * and password. Blocking calls: run them off the main thread.
 */
class TrailkeepApi(
    private val client: OkHttpClient,
    publishUrl: String,
    private val username: String,
    private val password: String,
) {
  private val base = serverBase(publishUrl)
  private val json = Json { ignoreUnknownKeys = true }

  fun myGroups(): List<TrailkeepGroup> = json.decodeFromString(call("GET", "/api/groups", null))

  fun createGroup(name: String): Long =
      Json.parseToJsonElement(call("POST", "/api/groups", jsonBody("name" to name)))
          .jsonObject["id"]!!
          .jsonPrimitive
          .content
          .toLong()

  fun leaveGroup(id: Long) {
    call("POST", "/api/groups/$id/leave", "{}")
  }

  /** One-time invite link into the group (null: the server picks your first group). */
  fun createInvite(groupId: Long?): String =
      Json.parseToJsonElement(
              call("POST", "/api/invites", if (groupId != null) """{"groupId":$groupId}""" else "{}"),
          )
          .jsonObject["url"]!!
          .jsonPrimitive
          .content

  /** Joins the invite's group with this account; returns the group's name. */
  fun joinInvite(code: String): String =
      Json.parseToJsonElement(call("POST", "/api/invites/$code/join", "{}"))
          .jsonObject["name"]!!
          .jsonPrimitive
          .content

  private fun jsonBody(vararg pairs: Pair<String, String>): String =
      pairs.joinToString(",", "{", "}") { (k, v) -> "\"$k\":${Json.encodeToString(v)}" }

  private fun call(method: String, path: String, body: String?): String {
    val request =
        Request.Builder()
            .url(base + path)
            .header("Authorization", Credentials.basic(username, password))
            .method(method, body?.toRequestBody("application/json".toMediaType()))
            .build()
    client.newCall(request).execute().use { response ->
      val text = response.body.string()
      if (!response.isSuccessful) {
        // The server answers with a plain sentence ("Wrong username or password.", ...): show it as-is
        throw IOException(text.trim().ifEmpty { "Your server answered ${response.code}." })
      }
      return text
    }
  }

  companion object {
    /** The phone's publish URL is <server>/pub; the API lives at <server>/api/... */
    fun serverBase(publishUrl: String): String = publishUrl.trimEnd('/').removeSuffix("/pub")

    /** The code from an invite link (<server>/join/<code>), or null if the text isn't one. */
    fun inviteCode(link: String): String? =
        Regex("""^https?://[^/?#]+(/[^?#]*)?/join/([A-Za-z0-9_-]{8,128})/?$""").find(link.trim())?.groupValues?.get(2)

    /** Whether the invite link points at the server this phone publishes to (same scheme, host and port). */
    fun sameServer(link: String, publishUrl: String): Boolean {
      val l = link.trim().toHttpUrlOrNull() ?: return false
      val p = publishUrl.trim().toHttpUrlOrNull() ?: return false
      return l.scheme == p.scheme && l.host.equals(p.host, ignoreCase = true) && l.port == p.port
    }

    /** Contact ids are base topics: owntracks/<username>/<device>. */
    fun usernameOf(contactId: String): String? = contactId.split('/').getOrNull(1)
  }
}
