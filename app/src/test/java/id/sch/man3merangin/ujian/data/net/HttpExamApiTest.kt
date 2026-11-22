package id.sch.man3merangin.ujian.data.net

import androidx.test.core.app.ApplicationProvider
import id.sch.man3merangin.ujian.data.AnswerRepository
import id.sch.man3merangin.ujian.data.ViolationRepository
import id.sch.man3merangin.ujian.data.db.AppDatabase
import id.sch.man3merangin.ujian.violation.Detected
import id.sch.man3merangin.ujian.violation.ViolationCategory
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HttpExamApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: HttpExamApi

    @Before fun setUp() {
        server = MockWebServer().also { it.start() }
        api = HttpExamApi(server.url("/").toString(), { "sess-1" }, { "dev-uuid" })
    }

    @After fun tearDown() { server.shutdown() }

    @Test fun loginPostsJsonAndParses() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"sessionToken":"t","nisn":"123","name":"Budi"}"""))
        val r = api.login("123", "pw")
        assertEquals(LoginResult("t", "123", "Budi"), r)
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/auth/login", req.path)
        assertTrue(req.getHeader("Content-Type")!!.startsWith("application/json"))
        assertEquals("""{"nisn":"123","password":"pw"}""", req.body.readUtf8())
    }

    @Test fun syncSendsBearerAndBatch() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"acceptedIds":["a"]}"""))
        val r = api.sync(listOf(SyncItem("a", "ANSWER", "{}")), "owner-tok")
        assertEquals(listOf("a"), r.acceptedIds)
        val req = server.takeRequest()
        assertEquals("/sync", req.path)
        assertEquals("Bearer owner-tok", req.getHeader("Authorization"))
        assertEquals("""{"items":[{"id":"a","kind":"ANSWER","payloadJson":"{}"}]}""", req.body.readUtf8())
    }

    @Test fun serverErrorThrowsApiException() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500))
        try { api.listExams(); fail() } catch (e: ApiException) { assertEquals(500, e.code) }
    }

    @Test fun sendsDeviceIdHeader() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"serverNowMs":5}"""))
        assertEquals(5L, api.serverTime())
        assertEquals("dev-uuid", server.takeRequest().getHeader("X-Device-Id"))
    }

    @Test fun status409ThrowsDeviceMismatch() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"error":"DEVICE_MISMATCH"}"""))
        try { api.sync(emptyList(), "t"); fail() } catch (_: DeviceMismatchException) {}
    }

    @Test fun otherConflictIsGenericApiException() = runBlocking {
        for (body in listOf("", """{"error":"OTHER"}""", "not json")) {
            server.enqueue(MockResponse().setResponseCode(409).setBody(body))
            try { api.listExams(); fail() } catch (e: ApiException) { assertEquals(409, e.code) }
        }
    }

    @Test fun listExamsParsesContractShape() = runBlocking {
        server.enqueue(MockResponse().setBody("""[{"examId":"e1","version":2,"startAt":10,"endAt":20}]"""))
        assertEquals(listOf(ExamSummary("e1", version = 2, startAt = 10, endAt = 20)), api.listExams())
    }

    @Test fun readyPostsVersion() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(204))
        api.ready("e1", 3)
        val req = server.takeRequest()
        assertEquals("/exams/e1/ready", req.path)
        assertEquals("""{"version":3}""", req.body.readUtf8())
    }

    @Test fun heartbeatPostsCountAndParsesServerNow() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"serverNowMs":99}"""))
        assertEquals(99L, api.heartbeat("e1", 4))
        val req = server.takeRequest()
        assertEquals("/exams/e1/heartbeat", req.path)
        assertEquals("""{"answeredCount":4}""", req.body.readUtf8())
    }

    @Test fun myAnswersParsesContractShape() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"answers":[{"questionId":"q","selected":["a"],"answeredAt":7}],"submittedAt":null}"""))
        assertEquals(RemoteAnswers(listOf(RemoteAnswer("q", listOf("a"), 7)), null), api.myAnswers("e1"))
    }

    // Same fixture the server (backend fixtures/sync_batch.json) parses; payloadJson strings are compared as JSON.
    @Test fun syncItemSerializationMatchesServerFixture() = runBlocking {
        val fixture = checkNotNull(javaClass.classLoader!!.getResource("sync_batch.json")).readText()
        val exam = "11111111-1111-4111-8111-111111111111"
        val ids = ArrayDeque(listOf("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1", "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa3"))
        var now = 1795136400000L
        val db = AppDatabase.inMemory(ApplicationProvider.getApplicationContext())
        try {
            val answers = AnswerRepository(db, { now }, { ids.removeFirst() })
            answers.save(exam, "N", "22222222-2222-4222-8222-222222222222", setOf("33333333-3333-4333-8333-333333333331"))
            ViolationRepository(db) { "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa2" }
                .record(exam, "N", Detected(ViolationCategory.APP_EXIT, 1795136700000L, 4200L), 1)
            now = 1795138200000L
            answers.submit(exam, "N")
            val items = db.outboxDao().pending(10).sortedBy { it.id }.map { SyncItem(it.id, it.kind, it.payloadJson) }
            server.enqueue(MockResponse().setBody("""{"acceptedIds":[]}"""))
            api.sync(items, "t")
        } finally { db.close() }
        assertEquals(normalize(Json.parseToJsonElement(fixture)), normalize(Json.parseToJsonElement(server.takeRequest().body.readUtf8())))
    }

    private fun normalize(e: JsonElement): JsonElement = when (e) {
        is JsonObject -> JsonObject(e.mapValues { (k, v) ->
            if (k == "payloadJson") Json.parseToJsonElement(v.jsonPrimitive.content) else normalize(v)
        })
        is JsonArray -> JsonArray(e.map(::normalize))
        else -> e
    }
}
