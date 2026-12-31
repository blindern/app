package no.foreningenbs.app

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.edit
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** `login` is the same until the user logs out. */
@Serializable
data class Tokens(val login: String, val access: String, val refresh: String)

/** The login at foreningenbs.no. The access token lasts an hour, and the refresh token works once. */
object Login {
    data class Pending(val verifier: String, val state: String)

    @Serializable
    private data class Reply(
        @SerialName("access_token") val access: String? = null,
        @SerialName("refresh_token") val refresh: String? = null,
        val error: String? = null,
    )

    private val client = mapOf("client_id" to "blindern-app", "redirect_uri" to "no.foreningenbs.app://login")
    private val refreshing = Mutex()

    /** The pending login is stored, since Android can stop the app while the browser is open. */
    fun start(context: Context) {
        val login = Pending(random(), random())
        Store.prefs.edit {
            putString("loginVerifier", login.verifier)
            putString("loginState", login.state)
        }
        val query = encode(client + mapOf(
            "response_type" to "code", "scope" to "openid offline_access", "state" to login.state,
            "code_challenge" to base64(MessageDigest.getInstance("SHA-256").digest(login.verifier.toByteArray())),
            "code_challenge_method" to "S256",
        ))
        val url = Uri.parse("${BuildConfig.AUTH_URL}/authorization?$query")
        context.open(CustomTabsIntent.Builder().build().intent.setData(url))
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

    suspend fun finish(code: String, verifier: String) {
        val form = mapOf("grant_type" to "authorization_code", "code" to code, "code_verifier" to verifier)
        Store.tokens = request(form, UUID.randomUUID().toString())
    }

    /**
     * Gives a new access token in place of one that was refused, for the same login.
     * Runs to the end, since the old refresh token is used up.
     */
    suspend fun refresh(refused: Tokens): String = withContext(NonCancellable) {
        refreshing.withLock {
            val tokens = Store.tokens
            if (tokens?.login != refused.login) throw loggedOut()
            if (tokens.access != refused.access) return@withLock tokens.access
            val new = request(mapOf("grant_type" to "refresh_token", "refresh_token" to tokens.refresh), tokens.login)
            // The user can log out while the request is on its way.
            if (Store.tokens?.login == tokens.login) Store.tokens = new
            new.access
        }
    }

    private fun loggedOut() = ApiException("unauthorized", "Du må logge inn på nytt.")

    private suspend fun request(form: Map<String, String>, login: String): Tokens = withContext(Dispatchers.IO) {
        val connection = URL("${BuildConfig.AUTH_URL}/token").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.doOutput = true
            connection.outputStream.use { it.write(encode(client + form).toByteArray()) }
            val stream = if (connection.responseCode == 200) connection.inputStream else connection.errorStream
            val text = stream?.use { it.reader().readText() }.orEmpty()
            val reply = runCatching { Api.json.decodeFromString<Reply>(text) }.getOrNull()
            when {
                reply?.access != null && reply.refresh != null -> Tokens(login, reply.access, reply.refresh)
                reply?.error == "invalid_grant" -> throw loggedOut()
                else -> throw ApiException("error", "Noe gikk galt.")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun encode(values: Map<String, String>) =
        values.entries.joinToString("&") { (name, value) -> "$name=${URLEncoder.encode(value, "UTF-8")}" }

    private fun random() = base64(ByteArray(32).also { SecureRandom().nextBytes(it) })
    private fun base64(bytes: ByteArray) =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
}
