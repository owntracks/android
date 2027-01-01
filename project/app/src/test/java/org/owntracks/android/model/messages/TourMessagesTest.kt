package org.owntracks.android.model.messages

import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.owntracks.android.data.repos.TourCreation
import org.owntracks.android.data.repos.ToursRepo
import org.owntracks.android.model.CommandAction
import org.owntracks.android.model.Parser

class TourMessagesTest {
  private val parser = Parser(null)

  private fun json(message: MessageBase): JsonObject =
      Json.parseToJsonElement(parser.toJsonPlain(message)).jsonObject

  @Test
  fun `a request for a tour is as the Recorder expects`() {
    val request =
        MessageRequest.createTour(
            Tour.of(
                "Meeting",
                Instant.parse("2022-08-01T05:35:58.123Z"),
                Instant.parse("2022-08-02T15:00:58Z"),
            ),
        )

    val json = json(request)

    assertEquals("request", json["_type"]?.jsonPrimitive?.content)
    assertEquals("tour", json["request"]?.jsonPrimitive?.content)
    val tour = json["tour"]!!.jsonObject
    assertEquals("Meeting", tour["label"]?.jsonPrimitive?.content)
    assertEquals("2022-08-01T05:35:58Z", tour["from"]?.jsonPrimitive?.content)
    assertEquals("2022-08-02T15:00:58Z", tour["to"]?.jsonPrimitive?.content)
  }

  @Test
  fun `requests to list and delete tours are as the Recorder expects`() {
    assertEquals("tours", json(MessageRequest.listTours())["request"]?.jsonPrimitive?.content)

    val untour = json(MessageRequest.deleteTour("abc"))
    assertEquals("untour", untour["request"]?.jsonPrimitive?.content)
    assertEquals("abc", untour["uuid"]?.jsonPrimitive?.content)
    assertFalse(untour.containsKey("tour"))
  }

  @Test
  fun `the Recorder's response to a tour request can be read`() {
    val message =
        parser.fromJson(
            """
            |{"_type":"cmd","action":"response","request":"tour","status":200,
            |"tour":{"label":"Meeting","from":"2022-08-01T05:35:58","to":"2022-08-02T15:00:58",
            |"uuid":"8b3f","url":"https://example.com/view/8b3f"}}
            """
                .trimMargin(),
        )

    assertTrue(message is MessageCmd)
    message as MessageCmd
    assertEquals(CommandAction.RESPONSE, message.action)
    assertEquals("tour", message.request)
    assertEquals(200, message.status)
    assertEquals("https://example.com/view/8b3f", message.tour?.url)
    // Without a zone, as the booklet's example is: taken as UTC
    assertEquals(Instant.parse("2022-08-01T05:35:58Z"), message.tour?.fromInstant)
  }

  @Test
  fun `the Recorder's list of tours can be read, and is kept newest first`() {
    val message =
        parser.fromJson(
            """
            |{"_type":"cmd","action":"response","request":"tours","ntours":2,"tours":[
            |{"label":"Old","from":"2022-01-01T00:00:00Z","to":"2022-01-02T00:00:00Z","uuid":"1","url":"u1"},
            |{"label":"New","from":"2023-01-01T00:00:00Z","to":"2023-01-02T00:00:00Z","uuid":"2","url":"u2"}]}
            """
                .trimMargin(),
        ) as MessageCmd
    val repo = ToursRepo()

    repo.onResponse(message)

    assertEquals(listOf("New", "Old"), repo.tours.value?.map { it.label })
  }

  @Test
  fun `a made tour joins the list, and a refused one says why`() {
    val repo = ToursRepo()
    repo.onResponse(MessageCmd().apply { request = MessageRequest.TOURS })
    val created = mutableListOf<TourCreation>()
    val collector =
        CoroutineScope(Dispatchers.Unconfined).launch { repo.creations.collect { created.add(it) } }

    repo.onResponse(
        MessageCmd().apply {
          request = MessageRequest.TOUR
          status = 200
          tour =
              Tour(
                  label = "Trip",
                  from = "2026-01-01T00:00:00Z",
                  to = "2026-01-02T00:00:00Z",
                  uuid = "u",
                  url = "x",
              )
        },
    )
    repo.onResponse(
        MessageCmd().apply {
          request = MessageRequest.TOUR
          status = 400
          error = "to must be after from"
        },
    )
    collector.cancel()

    assertEquals(listOf("Trip"), repo.tours.value?.map { it.label })
    assertEquals(
        listOf(
            TourCreation.Created(repo.tours.value!!.single()),
            TourCreation.Failed(400, "to must be after from"),
        ),
        created,
    )

    repo.onDeleteRequested("u")
    assertEquals(emptyList<Tour>(), repo.tours.value)
  }

  @Test
  fun `a tour's time that isn't one is null`() {
    assertNull(Tour.parseTourTime("yesterday"))
  }
}
