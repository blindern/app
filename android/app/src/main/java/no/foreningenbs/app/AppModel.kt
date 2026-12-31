package no.foreningenbs.app

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

enum class Tab(val title: String, val icon: Int) {
    Today("I dag", R.drawable.ic_restaurant),
    Plan("Plan", R.drawable.ic_calendar_month),
    Laundry("Vaskeri", R.drawable.ic_local_laundry_service),
    Residents("Beboere", R.drawable.ic_group),
}

/** Shared by the screens and by answers to notifications, which can come while the app is open. */
object AppModel {
    var tab by mutableStateOf(Tab.Today)
    var error by mutableStateOf<String?>(null)
    var plan by mutableStateOf<Plan?>(null)
        private set
    var offline by mutableStateOf(false)
        private set
    var me by mutableStateOf<Resident?>(null)
        private set
    var bookings by mutableStateOf<List<Booking>>(emptyList())
        private set
    var isLoggedIn by mutableStateOf(false)
        private set
    private var bookingsVersion = 0

    fun load() {
        if (plan == null) {
            plan = Api.savedPlan()
            bookings = Store.bookings
        }
        isLoggedIn = Store.token != null
    }

    suspend fun refresh(context: Context) {
        load()
        try {
            plan = Api.refreshPlan()
            offline = false
        } catch (_: IOException) {
            offline = true
        }
        if (isLoggedIn) attempt(context, silent = true) {
            val token = Store.token
            val user = Api.me()
            if (Store.token == token) me = user
            loadBookings()
        }
        updateReminders(context)
    }

    fun updateReminders(context: Context) {
        Reminders.update(context, plan, bookings)
    }

    suspend fun finishLogin(context: Context, callback: Uri) {
        val login = Login.pending() ?: return
        val code = callback.getQueryParameter("code")
        if (callback.getQueryParameter("state") != login.state || code == null) {
            error = "Innloggingen feilet. Prøv igjen."
            return
        }
        Login.forget()
        val done = attempt(context) {
            Store.token = Api.token(code, login.verifier)
            isLoggedIn = true
        }
        if (done) refresh(context)
    }

    suspend fun logout(context: Context) {
        val token = Store.token
        forgetUser(context)
        try {
            Api.logout(token)
        } catch (_: IOException) {
        }
    }

    suspend fun book(context: Context, id: String, machines: Int) = changeLaundry(context) { Api.book(id, machines) }
    suspend fun release(context: Context, id: String) = changeLaundry(context) { Api.release(id) }
    suspend fun checkIn(context: Context, id: String) = changeLaundry(context) { Api.checkIn(id) }

    /** Shows what went wrong, and logs out when the server no longer knows us. */
    suspend fun attempt(context: Context, silent: Boolean = false, work: suspend () -> Unit): Boolean {
        val token = Store.token
        try {
            work()
            return true
        } catch (e: ApiException) {
            val isLoggedOut = e.code in listOf("unauthorized", "not_resident")
            // The user can log out, and in again, while the request is on its way.
            if (isLoggedOut && Store.token != token) return false
            if (isLoggedOut) forgetUser(context)
            if (isLoggedOut || !silent) error = e.message
        } catch (_: IOException) {
            if (!silent) error = "Får ikke kontakt. Sjekk nettet og prøv igjen."
        }
        return false
    }

    /** The answer is old if the bookings changed while it was on its way. */
    private suspend fun loadBookings() {
        val version = bookingsVersion
        val loaded = Api.bookings()
        if (version == bookingsVersion) saveBookings(loaded)
    }

    /** Kept between launches, since the laundry rooms are in the basement. */
    private fun saveBookings(bookings: List<Booking>) {
        bookingsVersion++
        this.bookings = bookings
        Store.bookings = bookings
    }

    /** Leaving the screen must not stop it halfway, with old bookings and reminders. */
    private suspend fun changeLaundry(context: Context, change: suspend () -> List<Booking>) = withContext(NonCancellable) {
        val token = Store.token
        val done = attempt(context) {
            val changed = change()
            if (Store.token == token) saveBookings(changed)
        }
        // Someone else may have taken the machines.
        if (!done && isLoggedIn) attempt(context, silent = true) { loadBookings() }
        updateReminders(context)
        done
    }

    private fun forgetUser(context: Context) {
        Store.token = null
        isLoggedIn = false
        me = null
        saveBookings(emptyList())
        updateReminders(context)
        Reminders.removeShown(context)
    }
}
