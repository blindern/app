package no.foreningenbs.app

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Duration
import java.time.LocalDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

@Serializable
data class Resident(val username: String, val name: String, val phone: String?, val groups: List<String>)

@Serializable
data class Booking(val room: String, val start: String, val machines: List<Int>) {
    val id get() = "$room/$start"
    val time: LocalDateTime get() = LocalDateTime.parse("$start:00")
    val roomName get() = if (room == "vestfloy") "Vestfløy" else "Nordfløy"
    val washed: LocalDateTime get() = time.plusHours(1)

    /** You have the dryers in the hour after, unless the laundry room closes. */
    val dried: LocalDateTime? get() = if (time.hour == 23) null else time.plusHours(2)

    /** Machines may only be started during the first ten minutes. */
    fun canRelease(now: LocalDateTime) = now < time.plusMinutes(10)

    fun isDone(now: LocalDateTime) = now >= (dried ?: washed)
}

@Serializable
data class Laundry(val notice: String?, val rooms: List<LaundryRoom>)

@Serializable
data class Machine(val number: Int, val fault: String?)

@Serializable
data class SlotBooking(val machine: Int, val name: String, val mine: Boolean)

@Serializable
data class Slot(val start: String, val open: Boolean, val bookings: List<SlotBooking>) {
    val time: LocalDateTime get() = LocalDateTime.parse("$start:00")
    val hours: String get() = "%02d–%02d".format(time.hour, time.hour + 1)
    val mine: List<Int> get() = bookings.filter { it.mine }.map { it.machine }
}

@Serializable
data class LaundryRoom(
    val id: String, val name: String, val washers: List<Machine>, val dryers: List<Machine>, val slots: List<Slot>,
) {
    /** Those you have or can take. */
    fun available(slot: Slot): List<Int> = washers
        .filter { washer -> slot.bookings.find { it.machine == washer.number }?.mine ?: (washer.fault == null) }
        .map { it.number }
}

/** "1–3 og 5" */
fun ranges(machines: List<Int>): String {
    val runs = mutableListOf<IntRange>()
    for (machine in machines.sorted()) {
        if (runs.lastOrNull()?.last == machine - 1) runs[runs.lastIndex] = runs.last().first..machine else runs += machine..machine
    }
    val parts = runs.flatMap { if (it.count() > 2) listOf("${it.first}–${it.last}") else it.map(Int::toString) }
    return if (parts.size < 2) parts.joinToString() else "${parts.dropLast(1).joinToString()} og ${parts.last()}"
}

@Serializable
private data class ErrorBody(val code: String, val message: String)

class ApiException(val code: String, message: String) : IOException(message)

object Api {
    val json = Json { ignoreUnknownKeys = true }

    @Serializable private data class Residents(val residents: List<Resident>)
    @Serializable private data class Bookings(val bookings: List<Booking>)
    @Serializable private data class Time(val time: String)

    /** The last plan we got is kept in a file, so the app and the widgets work offline. */
    suspend fun refreshPlan(): Plan {
        if (BuildConfig.DEBUG) syncClock()
        val today = Clock.now().toLocalDate()
        val text = send("GET", "plan?from=$today&to=${today.plusDays(180)}", needsLogin = false)
        val plan = decode<Plan>(text)
        withContext(Dispatchers.IO) { Store.savePlan(text) }
        return plan
    }

    /** Only the test server has a clock. */
    private suspend fun syncClock() {
        val reply = try {
            send("GET", "test/clock", needsLogin = false)
        } catch (_: ApiException) {
            return
        }
        val offset = Duration.between(LocalDateTime.now(oslo), LocalDateTime.parse(decode<Time>(reply).time))
        Clock.offset = if (offset.abs().seconds < 5) Duration.ZERO else offset
    }

    fun savedPlan(): Plan? = Store.loadPlan()?.let { runCatching { json.decodeFromString<Plan>(it) }.getOrNull() }

    suspend fun me() = decode<Resident>(send("GET", "me"))
    suspend fun residents() = decode<Residents>(send("GET", "residents")).residents
    suspend fun laundry() = decode<Laundry>(send("GET", "laundry/rooms"))
    suspend fun bookings() = decode<Bookings>(send("GET", "laundry/mine")).bookings
    suspend fun book(id: String, machines: List<Int>) =
        decode<Bookings>(send("PUT", "laundry/$id/booking", """{"machines":$machines}""")).bookings
    suspend fun release(id: String) = decode<Bookings>(send("DELETE", "laundry/$id/booking")).bookings

    private inline fun <reified T> decode(text: String): T = try {
        json.decodeFromString(text)
    } catch (e: SerializationException) {
        throw IOException(e)
    }

    private suspend fun send(method: String, path: String, body: String? = null, needsLogin: Boolean = true): String {
        val tokens = if (needsLogin) Store.tokens else null
        var (status, text) = load(method, path, body, tokens?.access)
        if (status == 401 && tokens != null) {
            val reply = load(method, path, body, Login.refresh(tokens))
            status = reply.first
            text = reply.second
        }
        if (status in 200..299) return text
        val error = runCatching { json.decodeFromString<ErrorBody>(text) }.getOrNull()
        throw ApiException(error?.code ?: "error", error?.message ?: "Noe gikk galt.")
    }

    private suspend fun load(method: String, path: String, body: String?, token: String?) = withContext(Dispatchers.IO) {
        val connection = URL("${BuildConfig.API_URL}/$path").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            status to stream?.use { it.reader().readText() }.orEmpty()
        } finally {
            connection.disconnect()
        }
    }
}
