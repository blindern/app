package no.foreningenbs.app

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.io.File
import java.time.Duration
import kotlinx.serialization.json.Json

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        Reminders.createChannel(this)
    }
}

object Store {
    lateinit var prefs: SharedPreferences
        private set
    private lateinit var planFile: File

    fun init(context: Context) {
        prefs = context.getSharedPreferences("app", Context.MODE_PRIVATE)
        planFile = File(context.filesDir, "plan.json")
    }

    var tokens: Tokens?
        get() = prefs.getString("tokens", null)?.let { runCatching { Json.decodeFromString<Tokens>(it) }.getOrNull() }
        set(value) = prefs.edit { putString("tokens", value?.let { Json.encodeToString(it) }) }

    var bookings: List<Booking>
        get() = prefs.getString("bookings", null)
            ?.let { runCatching { Json.decodeFromString<List<Booking>>(it) }.getOrNull() }.orEmpty()
        set(value) = prefs.edit { putString("bookings", Json.encodeToString(value)) }

    val planAge: Duration get() = Duration.ofMillis(System.currentTimeMillis() - planFile.lastModified())

    fun loadPlan(): String? = planFile.takeIf { it.exists() }?.readText()

    @Synchronized
    fun savePlan(text: String) {
        val next = File(planFile.path + ".new")
        next.writeText(text)
        next.renameTo(planFile)
    }
}
