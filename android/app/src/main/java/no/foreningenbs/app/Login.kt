package no.foreningenbs.app

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.edit
import java.security.MessageDigest
import java.security.SecureRandom

/** The pending login is stored, since Android can stop the app while the browser is open. */
object Login {
    data class Pending(val verifier: String, val state: String)

    fun start(context: Context) {
        val login = Pending(random(), random())
        Store.prefs.edit {
            putString("loginVerifier", login.verifier)
            putString("loginState", login.state)
        }
        val challenge = encode(MessageDigest.getInstance("SHA-256").digest(login.verifier.toByteArray()))
        val url = "${BuildConfig.API_URL}/login?code_challenge=$challenge&state=${login.state}"
        context.open(CustomTabsIntent.Builder().build().intent.setData(Uri.parse(url)))
    }

    fun pending(): Pending? {
        val verifier = Store.prefs.getString("loginVerifier", null) ?: return null
        val state = Store.prefs.getString("loginState", null) ?: return null
        return Pending(verifier, state)
    }

    fun forget() = Store.prefs.edit {
        remove("loginVerifier")
        remove("loginState")
    }

    private fun random() = encode(ByteArray(32).also { SecureRandom().nextBytes(it) })
    private fun encode(bytes: ByteArray) =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
}
