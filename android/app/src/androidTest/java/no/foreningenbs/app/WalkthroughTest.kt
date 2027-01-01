package no.foreningenbs.app

import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.regex.Pattern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
        find(By.text("Vanlige åpningstider")).click()
        find(By.text("Mandag til torsdag"))
        find(By.text("19.30–20.30"))
        shot("1b-apningstider")
        device.pressBack()

        tab("Plan")
        find(By.text("Januar 2027"))
        find(By.text("Tartiflett"))
        shot("2-plan")

        tab("Vaskeri")
        logInIfNeeded()
        find(By.desc("18–19, hele timen"))
        shot("4-vaskeri")
        find(By.desc("20–21, maskin 1–5, Bjørn Prøve")).click()
        find(By.text("Bestilt av"))
        find(By.text("Maskin 1–5"))
        assertNull(device.findObject(By.desc("Maskin 1")))
        shot("4b-bestilt-av")
        device.pressBack()
        assertTrue(device.wait(Until.gone(By.text("Bestilt av")), WAIT))

        find(By.desc("22–23, hele timen")).click()
        find(By.text("Bestill 5 maskiner"))
        find(By.desc("Maskin 4")).click()
        find(By.text("Bestill 4 maskiner"))
        shot("5-bestill")
        find(By.text("Bestill 4 maskiner")).click()
        find(By.desc("22–23, maskin 1–3, din"))
        shot("6-bestilt")
        find(By.desc("22–23, maskin 5, din")).click()
        find(By.text("Gi fra meg tiden"))
        find(By.desc("Maskin 5")).click()
        find(By.text("Endre til maskin 1–3"))
        shot("6b-endre")
        find(By.text("Endre til maskin 1–3")).click()
        find(By.desc("22–23, maskin 5, ledig"))
        find(By.text("Vestfløy")).click()
        find(By.text("Vaskemaskin 3 er ute av drift: Lekker"))
        shot("6c-vestfloy")
        find(By.text("Nordfløy")).click()

        tab("I dag")
        find(By.text("Vasketid i dag 22.00"))
        find(By.text("Nordfløy, maskin 1–3. Tørk fra 23.00"))
        shot("7-i-dag-med-vasketid")

        setClock("2027-01-06T22:12")
        post("expire")
        launch()
        find(By.text("Vask nå, til 23.00"))
        assertTrue(device.wait(Until.gone(By.text("Gi fra meg tiden")), WAIT))
        shot("8-vasketiden-er-na")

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

    /** At 17.06, today starts at 17.00 and the last day ends there. */
    @Test
    fun laundryKeepsHour() {
        setClock("2027-01-06T17:06", reset = true)
        launch()
        tab("Vaskeri")
        logInIfNeeded()
        find(By.text("Nordfløy")).click()
        position("20–21")
        day("fredag 8. januar")
        position("20–21")

        scroll(Direction.UP, 0.8f)
        val noon = position("12–13")
        val friday = rows()
        shot("L1-fredag")
        day("lørdag 9. januar")
        assertEquals(noon, position("12–13"), 3f)
        val nordfloy = rows()
        assertNotEquals(friday, nordfloy)
        find(By.text("Vestfløy")).click()
        assertEquals(noon, position("12–13"), 3f)
        assertNotEquals(nordfloy, rows())
        shot("L2-lordag-i-vestfloy")
        day("onsdag 6. januar")
        assertTrue(device.wait(Until.gone(By.text("12–13")), WAIT))
        find(By.text("Nordfløy")).click()
        day("fredag 8. januar")
        assertEquals(noon, position("12–13"), 3f)

        scroll(Direction.DOWN, 3f)
        val evening = position("22–23")
        day("onsdag 13. januar")
        assertTrue(device.wait(Until.gone(By.text("22–23")), WAIT))
        shot("L3-siste-dag")
        day("fredag 8. januar")
        assertEquals(evening, position("22–23"), 3f)

        val before = rows()
        swipe(Direction.LEFT)
        assertEquals(evening, position("22–23"), 3f)
        assertNotEquals(before, rows())
        swipe(Direction.RIGHT)
        assertEquals(evening, position("22–23"), 3f)
        assertEquals(before, rows())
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
        find(By.text("Middagen slutter vanligvis 17.30"), 40_000)
        shot("13-paminnelse")
        device.pressBack()
        ReminderKind.entries.forEach { it.isOn = false }
    }

    private fun day(name: String) = find(By.desc(name)).click()

    private fun scroll(direction: Direction, amount: Float) {
        find(By.scrollable(true)).scroll(direction, amount, 1500)
    }

    private fun swipe(direction: Direction) {
        device.findObjects(By.scrollable(true)).maxBy { it.visibleBounds.width() }.swipe(direction, 0.8f)
        Thread.sleep(1500)
    }

    private fun rows() = device.findObjects(By.desc(Pattern.compile(".*, maskin .*"))).map { it.contentDescription }

    private fun position(time: String): Float {
        find(By.text(time))
        Thread.sleep(1000)
        return find(By.text(time)).visibleBounds.top.toFloat()
    }

    private fun launch() {
        // The tests share a process.
        AppModel.tab = Tab.Today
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
