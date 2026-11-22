package id.sch.man3merangin.ujian.data.net

import id.sch.man3merangin.ujian.data.crypto.Envelope
import id.sch.man3merangin.ujian.data.crypto.ExamContent
import id.sch.man3merangin.ujian.data.crypto.Option
import id.sch.man3merangin.ujian.data.crypto.PackageCrypto
import id.sch.man3merangin.ujian.data.crypto.Question
import id.sch.man3merangin.ujian.data.crypto.QuestionType

class FakeExamApi : ExamApi {
    var currentTimeMs: Long = System.currentTimeMillis()
    var shouldFailSync: Boolean = false
    var shouldThrow409: Boolean = false
    val receivedSyncItems = mutableListOf<SyncItem>()
    var readyCount = 0
    var failReady = false
    var failDownload = false
    var failHeartbeat = false
    var heartbeatCount = 0
    var mismatch = false // exam-scoped routes answer 409 DEVICE_MISMATCH
    var mismatchPackage = false // GET package answers 409 DEVICE_MISMATCH
    var remote = RemoteAnswers(emptyList(), null)
    var token = "MN3-9X4"
    var startAt: Long = System.currentTimeMillis() - 3600_000L
    var endAt: Long = System.currentTimeMillis() + 7200_000L
    var listed = true
    var shuffleQuestions = false

    val sampleContent = ExamContent(
        questions = listOf(
            Question(
                id = "q1",
                no = 1,
                text = "Perhatikan ekosistem rawa gambut di Muara Siau Merangin. Manakah faktor pembatas utama yang mempengaruhi laju dekomposisi bahan organik di lapisan anaerobik?",
                type = QuestionType.SINGLE,
                points = 2.5,
                options = listOf(
                    Option("a", "Tingkat keasaman (pH) rendah dan keterbatasan oksigen terlarut"),
                    Option("b", "Kandungan mineral nitrogen anorganik yang terlalu pekat"),
                    Option("c", "Intensitas radiasi ultraviolet gelombang pendek"),
                    Option("d", "Fluktuasi suhu permukaan akibat kanopi terbuka")
                )
            ),
            Question(
                id = "q2",
                no = 2,
                text = "Pilihlah dua atau lebih prinsip fikih lingkungan (Fiqh al-Bi'ah) yang relevan dalam konservasi hutan lindung di Kabupaten Merangin:",
                type = QuestionType.MULTI,
                options = listOf(
                    Option("a", "Hifzh al-bi'ah (pemeliharaan lingkungan hidup sebagai amanah khalifah)"),
                    Option("b", "La dharara wa la dhirar (larangan menimbulkan bahaya bagi diri sendiri dan ekosistem)"),
                    Option("c", "Eksploitasi sumber daya tambang tanpa batas untuk percepatan ekonomi lokal"),
                    Option("d", "Tawazun (menjaga keseimbangan ekologis yang telah diciptakan Allah)")
                )
            ),
            Question(
                id = "q3",
                no = 3,
                text = "Bagian sel tumbuhan manakah yang memiliki peran utama dalam turgiditas sel saat kondisi kadar air tanah mencukupi?",
                type = QuestionType.SINGLE,
                options = listOf(
                    Option("a", "Vakuola sentral"),
                    Option("b", "Mitokondria"),
                    Option("c", "Retikulum endoplasma kasar"),
                    Option("d", "Badan golgi")
                )
            )
        ),
        shuffleQuestions = false,
        shuffleOptions = false
    )

    private fun sampleEnvelope(): Envelope = PackageCrypto.seal(
        content = sampleContent.copy(shuffleQuestions = shuffleQuestions),
        examId = "exam-bio-fikih-01",
        title = "Biologi & Fikih Lingkungan",
        startAt = startAt,
        endAt = endAt,
        token = token,
        saltB64 = "c2FsdHNhbHRzYWx0MTIzNA==",
        iterations = 10_000
    )

    override suspend fun login(nisn: String, password: String): LoginResult {
        if (password == "wrong") throw ApiException(401, "Password salah")
        return LoginResult(
            sessionToken = "fake-token-$nisn",
            nisn = nisn,
            name = if (nisn == "212210045") "Ahmad Fauzan Al-Ghifari" else "Siswa MAN 3"
        )
    }

    override suspend fun listExams(): List<ExamSummary> =
        if (!listed) emptyList()
        else listOf(ExamSummary("exam-bio-fikih-01", "Biologi & Fikih Lingkungan", 1, startAt, endAt))

    override suspend fun downloadPackage(examId: String): Envelope {
        if (mismatchPackage) throw DeviceMismatchException()
        if (failDownload) throw ApiException(500)
        return sampleEnvelope()
    }

    override suspend fun sync(batch: List<SyncItem>, sessionToken: String): SyncResult {
        if (shouldThrow409) throw DeviceMismatchException()
        if (shouldFailSync) throw ApiException(500, "Server error")
        receivedSyncItems.addAll(batch)
        return SyncResult(acceptedIds = batch.map { it.id })
    }

    override suspend fun serverTime(): Long = currentTimeMs

    override suspend fun ready(examId: String, version: Int) {
        if (mismatch) throw DeviceMismatchException()
        if (failReady) throw ApiException(500)
        readyCount++
    }

    override suspend fun heartbeat(examId: String, answeredCount: Int): Long {
        heartbeatCount++
        if (mismatch) throw DeviceMismatchException()
        if (failHeartbeat) throw ApiException(500)
        return currentTimeMs
    }

    override suspend fun myAnswers(examId: String): RemoteAnswers {
        if (mismatch) throw DeviceMismatchException()
        return remote
    }
}
