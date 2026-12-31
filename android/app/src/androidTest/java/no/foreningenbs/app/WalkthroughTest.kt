package no.foreningenbs.app

import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Needs the test server and `adb reverse tcp:8787 tcp:8787`. */
class WalkthroughTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)

    @Test
    fun walkthrough() {
        setClock("2027-01-06T17:06", reset = true)
        launch()
        find(By.text("Tartiflett"))
        shot("1-i-dag")

        tab("Plan")
        find(By.text("Januar 2027"))
        find(By.text("Tartiflett"))
        shot("2-plan")

        tab("Vaskeri")
        logInIfNeeded()
        find(By.text("22.00")).click()
        find(By.text("Bestill 1 maskin"))
        shot("5-bestill")
        find(By.text("Bestill 1 maskin")).click()
        find(By.textContains("Din, tørk 23.00"))
        shot("6-bestilt")

        tab("I dag")
        find(By.text("Vasketid i dag 22.00"))
        shot("7-i-dag-med-vasketid")

        setClock("2027-01-06T22:02")
        post("expire")
        launch()
        find(By.text("Jeg er her"))
        shot("8-vasketiden-er-na")
        find(By.text("Jeg er her")).click()
        find(By.text("Vasker nå, til 23.00"))

        tab("Beboere")
        find(By.text("Bjørn Prøve"))
        shot("9-beboere")
        find(By.clazz("android.widget.EditText")).text = "uka"
        assertTrue(device.wait(Until.gone(By.text("Bjørn Prøve")), WAIT))
        find(By.text("Camilla Testesen")).click()
        find(By.text("Lagre som kontakt"))
        shot("10-beboer")
        find(By.text("Lagre som kontakt")).click()
        find(By.text("Camilla"))
        find(By.text("Testesen"))
        find(By.textContains("4700001003"))
        shot("11-ny-kontakt")
    }

    @Test
    fun reminder() {
        device.executeShellCommand("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS")
        device.executeShellCommand("appops set ${context.packageName} SCHEDULE_EXACT_ALARM allow")
        NotificationManagerCompat.from(context).cancelAll()
        ReminderKind.entries.forEach { it.isOn = it == ReminderKind.Closing }
        setClock("2027-01-06T16:59:40", reset = true)
        launch()
        find(By.text("Tartiflett"))
        device.openNotification()
        find(By.text("Middagen slutter 17.30"), 40_000)
        shot("13-paminnelse")
        device.pressBack()
        ReminderKind.entries.forEach { it.isOn = false }
    }

    private fun launch() {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(intent)
        assertTrue(device.wait(Until.hasObject(By.pkg(context.packageName).depth(0)), WAIT))
    }

    /** The tabs are at the bottom, and the title on the screen can have the same name. */
    private fun tab(title: String) {
        find(By.text(title))
        device.findObjects(By.text(title)).maxBy { it.visibleBounds.top }.click()
    }

    private fun logInIfNeeded() {
        val login = device.wait(Until.findObject(By.text("Logg inn")), 3_000) ?: return
        shot("3-logg-inn")
        login.click()
        find(By.text("Anna Eksempel"), 20_000)
        shot("4-testinnlogging")
        find(By.text("Anna Eksempel")).click()
    }

    private fun setClock(time: String, reset: Boolean = false) = post("clock", """{"time":"$time","reset":$reset}""")

    private fun post(path: String, body: String = "") {
        val connection = URL("${BuildConfig.API_URL}/test/$path").openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.outputStream.use { it.write(body.toByteArray()) }
        assertTrue(connection.responseCode in 200..299)
    }

    private fun find(selector: BySelector, wait: Long = WAIT): UiObject2 {
        val found = device.wait(Until.findObject(selector), wait)
        assertNotNull("$selector", found)
        return found
    }

    private fun shot(name: String) {
        val folder = File(context.getExternalFilesDir(null), "shots").apply { mkdirs() }
        device.waitForIdle()
        device.takeScreenshot(File(folder, "$name.png"))
    }

    private companion object {
        const val WAIT = 15_000L
    }
}
