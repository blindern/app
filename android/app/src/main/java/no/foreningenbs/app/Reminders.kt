package no.foreningenbs.app

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import java.time.DayOfWeek
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

enum class ReminderKind(val title: String, val detail: String) {
    Closing("Middagen slutter snart", "30 minutter før, mandag til fredag"),
    Dinner("Dagens middag", "Klokka 14 når det er middag"),
    Event("Arrangement i dag", "Klokka 12 samme dag, eller en time før hvis det starter tidlig"),
    Laundry("Vasketid", "Kvelden før, 30 minutter før, når timen starter og når vasken er ferdig");

    var isOn: Boolean
        get() = Store.prefs.getBoolean("reminder.$name", false)
        set(value) = Store.prefs.edit { putBoolean("reminder.$name", value) }
}

data class Reminder(
    val id: String,
    val at: LocalDateTime,
    val title: String,
    val body: String,
    val booking: String? = null,
    val canCheckIn: Boolean = false,
) {
    /** An alarm can be late, and a wash can only be started during the first ten minutes. */
    val expires: LocalDateTime get() = at.plusMinutes(if (canCheckIn) 10 else 30)
}

fun planReminders(
    plan: Plan?,
    bookings: List<Booking>,
    now: LocalDateTime,
    kinds: Set<ReminderKind>,
): List<Reminder> = buildList {
    fun add(id: String, at: LocalDateTime, title: String, body: String, booking: String? = null, canCheckIn: Boolean = false) {
        val reminder = Reminder(id, at, title, body, booking, canCheckIn)
        if (reminder.expires > now) add(reminder)
    }
    for (day in plan?.days.orEmpty()) {
        val dinner = day.dinner
        if (dinner != null && ReminderKind.Closing in kinds && day.day.dayOfWeek < DayOfWeek.SATURDAY) {
            add("closing/${day.date}", day.time(dinner.to).minusMinutes(30), "Middagen slutter vanligvis ${dinner.to.asClock}", day.dish)
        }
        if (dinner != null && ReminderKind.Dinner in kinds && day.dishes.isNotEmpty()) {
            add("dinner/${day.date}", day.time("14:00"), "Middag: ${day.dish}", "Vanligvis ${dinner.hours}")
        }
        if (ReminderKind.Event in kinds) {
            for (event in day.events.filter { it.from == day.date }) {
                val time = if (event.time == null) "I dag" else "I dag ${event.time.asClock}"
                val noon = day.time("12:00")
                val hourBefore = event.time?.let { day.time(it).minusHours(1) } ?: noon
                add("event/${day.date}/${event.title}", minOf(noon, hourBefore), event.title, listOfNotNull(time, event.place).joinToString())
            }
        }
    }
    if (ReminderKind.Laundry in kinds) {
        for (booking in bookings) {
            val start = booking.time
            val what = "${booking.roomName}, ${machines(booking.machines)}"
            if (booking.checkedIn) {
                val dryers = if (booking.dryers > 0) " Tørketrommel til ${start.plusHours(2).clock}." else ""
                add("laundry/done/${booking.id}", start.plusHours(1), "Vasken er ferdig", "${booking.roomName}.$dryers")
                continue
            }
            val evening = start.toLocalDate().minusDays(1).atTime(20, 0)
            add("laundry/before/${booking.id}", evening, "Vasketid i morgen ${start.clock}", "$what. Rekker du den?", booking.id)
            add("laundry/soon/${booking.id}", start.minusMinutes(30), "Vasketid ${start.clock}", what, booking.id)
            add(
                "laundry/now/${booking.id}", start, "Vasketiden din er nå",
                "$what. Si at du er her innen fem over, ellers kan andre kapre maskinene.", booking.id, canCheckIn = true,
            )
        }
    }
}.sortedBy { it.at }

fun machines(count: Int) = if (count == 1) "1 maskin" else "$count maskiner"

/** Only the next reminder has an alarm. When it goes off, the one after is set. */
object Reminders {
    private const val CHANNEL = "reminders"

    fun createChannel(context: Context) = context.getSystemService(NotificationManager::class.java)
        .createNotificationChannel(NotificationChannel(CHANNEL, "Påminnelser", NotificationManager.IMPORTANCE_HIGH))

    fun isAllowed(context: Context) = NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun isExact(context: Context) =
        Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    /** Shows what is due and sets the next alarm. What was not waiting before now came too late to be shown. */
    fun update(context: Context, plan: Plan?, bookings: List<Booking>) {
        val now = Clock.now()
        val kinds = ReminderKind.entries.filter { it.isOn }.toSet()
        val (due, later) = planReminders(plan, bookings, now, kinds).partition { it.at <= now }
        val waiting = Store.prefs.getStringSet("waiting", null).orEmpty()
        Store.prefs.edit { putStringSet("waiting", later.map { it.id }.toSet()) }
        setAlarm(context, later.firstOrNull())
        if (isAllowed(context)) due.filter { it.id in waiting }.forEach { show(context, it) }
    }

    private fun setAlarm(context: Context, next: Reminder?) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = PendingIntent.getBroadcast(
            context, 0, Intent(context, ReminderReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (next == null) return alarms.cancel(intent)
        val time = Clock.onPhone(next.at)
        if (isExact(context)) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, intent)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, intent)
        }
    }

    @Suppress("MissingPermission")
    private fun show(context: Context, reminder: Reminder) {
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(if (reminder.booking == null) R.drawable.ic_restaurant else R.drawable.ic_local_laundry_service)
            .setColor(0xFFB3202C.toInt())
            .setContentTitle(reminder.title)
            .setContentText(reminder.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reminder.body))
            .setContentIntent(open)
            .setAutoCancel(true)
        if (reminder.canCheckIn) notification.addAction(0, "Jeg er her", action(context, reminder, "check-in"))
        if (reminder.booking != null) notification.addAction(0, "Gi fra meg tiden", action(context, reminder, "release"))
        NotificationManagerCompat.from(context).notify(reminder.id, 0, notification.build())
    }

    /** The buttons on them would act for whoever logs in next. */
    fun removeShown(context: Context) = NotificationManagerCompat.from(context).cancelAll()

    /** The answer came from a notification, so a message in the app would be seen too late. */
    fun showFailure(context: Context) {
        val body = AppModel.error ?: "Åpne appen og prøv igjen."
        AppModel.error = null
        if (isAllowed(context)) show(context, Reminder("failure", Clock.now(), "Vaskeriet fikk ikke svaret ditt", body))
    }

    private fun action(context: Context, reminder: Reminder, action: String): PendingIntent {
        val intent = Intent(context, ActionReceiver::class.java).setAction(action)
            .putExtra("booking", reminder.booking).putExtra("reminder", reminder.id)
        return PendingIntent.getBroadcast(
            context, "$action/${reminder.id}".hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AppModel.load()
        AppModel.updateReminders(context)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AppModel.load()
        AppModel.updateReminders(context)
    }
}

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val booking = intent.getStringExtra("booking") ?: return
        NotificationManagerCompat.from(context).cancel(intent.getStringExtra("reminder"), 0)
        val result = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            try {
                AppModel.load()
                val done = if (intent.action == "release") AppModel.release(context, booking) else AppModel.checkIn(context, booking)
                if (!done) Reminders.showFailure(context)
            } finally {
                result.finish()
            }
        }
    }
}
