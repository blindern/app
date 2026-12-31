package no.foreningenbs.app

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.time.Duration
import java.time.LocalDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val roof = ColorProvider(day = Color(0xFF271C18), night = Color(0xFF271C18))
private val sun = ColorProvider(day = Color(0xFFFBC957), night = Color(0xFFFBC957))
private val card = ColorProvider(day = Color(0xFFFFFDF7), night = Color(0xFF2B211C))
private val ink = ColorProvider(day = Color(0xFF271C18), night = Color(0xFFFFF4DA))
private val dim = ColorProvider(day = Color(0xFF75655A), night = Color(0xFFBFAE9F))

/** Glance can reuse a widget it has just drawn. Then only changed state, such as this and the plan, is drawn again. */
private var now by mutableStateOf(Clock.now())

class TodayWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(DpSize(140.dp, 90.dp), DpSize(250.dp, 90.dp)))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        AppModel.load()
        now = Clock.now()
        provideContent {
            val plan = AppModel.plan
            val kitchen = plan?.kitchen(now)
            if (kitchen == null) {
                Message("Åpne appen for å hente menyen.")
            } else {
                Row(frame().background(sun)) {
                    Food(kitchen, now, GlanceModifier.defaultWeight())
                    if (LocalSize.current.width >= 250.dp) {
                        Spacer(GlanceModifier.width(16.dp))
                        Column(GlanceModifier.defaultWeight()) {
                            for (event in plan.events(now).take(2)) {
                                Text(event.at(now), style = TextStyle(roof, 12.sp))
                                Text(event.title, style = TextStyle(roof, 14.sp, FontWeight.Medium), maxLines = 2)
                                Spacer(GlanceModifier.height(6.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Food(kitchen: Kitchen, now: LocalDateTime, modifier: GlanceModifier) {
    Column(modifier) {
        Text(kitchen.label, style = TextStyle(roof, 13.sp))
        Text(
            kitchen.dish, maxLines = 2,
            style = TextStyle(roof, 22.sp, FontWeight.Bold, fontFamily = FontFamily.Serif),
        )
        Text(kitchen.status, style = TextStyle(roof, 13.sp, FontWeight.Medium), maxLines = 2)
        Spacer(GlanceModifier.defaultWeight())
        if (kitchen.today.meals.isNotEmpty()) {
            Image(
                ImageProvider(dayBar(kitchen.today, now)), contentDescription = null,
                modifier = GlanceModifier.fillMaxWidth().height(18.dp), contentScale = ContentScale.FillBounds,
            )
        }
    }
}

private fun dayBar(day: Day, now: LocalDateTime): Bitmap {
    val bitmap = Bitmap.createBitmap(600, 72, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    fun field(from: Float, to: Float, color: Long, top: Float = 18f) {
        paint.color = color.toInt()
        canvas.drawRoundRect(from, top, to, 72 - top, 18f, 18f, paint)
    }
    field(0f, 600f, 0x22271C18)
    for (meal in day.meals.filter { it.isInHall }) {
        val color = if (meal.isDinner) 0xFFFFFFFF else 0xB3FFFFFF
        field(day.position(day.time(meal.from)) * 600, day.position(day.time(meal.to)) * 600, color)
    }
    val mark = day.position(now) * 588
    field(mark, mark + 12, 0xFFB3202C, top = 0f)
    return bitmap
}

class EventWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        AppModel.load()
        now = Clock.now()
        provideContent {
            val event = AppModel.plan?.events(now)?.firstOrNull()
            Column(frame().background(card)) {
                Text(event?.at(now) ?: "Neste arrangement", style = TextStyle(dim, 13.sp))
                Text(
                    event?.title ?: "Ingenting planlagt", maxLines = 4,
                    style = TextStyle(ink, 18.sp, FontWeight.Medium),
                )
                event?.place?.let { Text(it, style = TextStyle(dim, 13.sp), maxLines = 1) }
            }
        }
    }
}

@Composable
private fun Message(text: String) = Column(frame().background(sun)) { Text(text, style = TextStyle(roof, 14.sp)) }

private fun frame() = GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(24.dp).padding(16.dp)
    .clickable(actionStartActivity<MainActivity>())

class TodayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = TodayWidget()
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        RefreshWorker.start(context)
    }
}

class EventWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = EventWidget()
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        RefreshWorker.start(context)
    }
}

/** Keeps the plan fresh for reminders and widgets, and redraws the widgets when they need to change. */
class RefreshWorker(private val context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork() = withContext(Dispatchers.Main) {
        if (Store.planAge >= PLAN_AGE) AppModel.refresh(context) else AppModel.load()
        now = Clock.now()
        TodayWidget().updateAll(context)
        EventWidget().updateAll(context)
        val widgets = GlanceAppWidgetManager(context)
        val hasWidgets = widgets.getGlanceIds(TodayWidget::class.java).isNotEmpty() ||
            widgets.getGlanceIds(EventWidget::class.java).isNotEmpty()
        val change = AppModel.plan?.nextChange(now)?.let { Duration.between(now, it).plusSeconds(5) }
        val delay = if (hasWidgets) minOf(change ?: HALF_HOUR, HALF_HOUR) else PLAN_AGE
        if (hasWidgets || ReminderKind.entries.any { it.isOn }) enqueue(context, delay, ExistingWorkPolicy.APPEND_OR_REPLACE)
        Result.success()
    }

    companion object {
        private val HALF_HOUR: Duration = Duration.ofMinutes(30)
        private val PLAN_AGE: Duration = Duration.ofHours(6)

        fun start(context: Context) = enqueue(context, Duration.ZERO, ExistingWorkPolicy.REPLACE)

        private fun enqueue(context: Context, delay: Duration, policy: ExistingWorkPolicy) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "refresh", policy, OneTimeWorkRequestBuilder<RefreshWorker>().setInitialDelay(delay).build(),
            )
        }
    }
}
