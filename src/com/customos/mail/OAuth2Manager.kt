/*
 * SPDX-FileCopyrightText: 2026 CustomOS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.customos.mail

import android.accounts.Account
import android.accounts.AccountManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

enum class AuthMethod {
    PASSWORD,
    OAUTH2_MICROSOFT,
    OAUTH2_GOOGLE,
    SYSTEM_GOOGLE,
}

data class OAuthTokenResult(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMillis: Long,
)

data class PendingPkceSession(
    val method: AuthMethod,
    val clientId: String,
    val codeVerifier: String,
    val state: String,
)

object OAuth2Manager {
    const val REDIRECT_URI = "com.customos.mail:/oauth2redirect"
    private const val PREFS_NAME = "custom_mail_oauth_prefs"

    private const val MS_AUTH_ENDPOINT = "https://login.microsoftonline.com/common/oauth2/v2.0/authorize"
    private const val MS_TOKEN_ENDPOINT = "https://login.microsoftonline.com/common/oauth2/v2.0/token"
    private const val MS_SCOPE = "offline_access https://outlook.office.com/IMAP.AccessAsUser.All https://outlook.office.com/SMTP.Send"

    private const val GOOGLE_AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
    private const val GOOGLE_TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
    private const val GOOGLE_SCOPE = "https://mail.google.com/"

    private val _redirectEvents = MutableSharedFlow<Uri>(extraBufferCapacity = 4)
    val redirectEvents: SharedFlow<Uri> = _redirectEvents.asSharedFlow()

    @Volatile
    var pendingSession: PendingPkceSession? = null

    fun onRedirectUri(uri: Uri) {
        _redirectEvents.tryEmit(uri)
    }

    fun getSavedClientId(context: Context, method: AuthMethod): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString("client_id_${method.name}", "").orEmpty()
    }

    fun saveClientId(context: Context, method: AuthMethod, clientId: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString("client_id_${method.name}", clientId.trim()).apply()
    }

    fun startPkceAuth(method: AuthMethod, clientId: String, loginHint: String): Pair<Uri, PendingPkceSession> {
        val verifier = randomUrlSafe(48)
        val state = randomUrlSafe(24)
        val challenge = sha256Base64Url(verifier)
        val session = PendingPkceSession(
            method = method,
            clientId = clientId.trim(),
            codeVerifier = verifier,
            state = state,
        )
        pendingSession = session

        val baseUrl = when (method) {
            AuthMethod.OAUTH2_MICROSOFT -> MS_AUTH_ENDPOINT
            AuthMethod.OAUTH2_GOOGLE -> GOOGLE_AUTH_ENDPOINT
            AuthMethod.PASSWORD, AuthMethod.SYSTEM_GOOGLE -> throw IllegalArgumentException("Not an OAuth2 method")
        }
        val scope = when (method) {
            AuthMethod.OAUTH2_MICROSOFT -> MS_SCOPE
            AuthMethod.OAUTH2_GOOGLE -> GOOGLE_SCOPE
            AuthMethod.PASSWORD, AuthMethod.SYSTEM_GOOGLE -> ""
        }

        val builder = Uri.parse(baseUrl).buildUpon()
            .appendQueryParameter("client_id", session.clientId)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("scope", scope)
            .appendQueryParameter("state", state)
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "S256")

        if (loginHint.isNotBlank()) {
            builder.appendQueryParameter("login_hint", loginHint.trim())
        }
        if (method == AuthMethod.OAUTH2_GOOGLE) {
            builder.appendQueryParameter("access_type", "offline")
            builder.appendQueryParameter("prompt", "consent")
        } else if (method == AuthMethod.OAUTH2_MICROSOFT) {
            builder.appendQueryParameter("prompt", "select_account")
        }
        return builder.build() to session
    }

    fun exchangeCodeForTokens(session: PendingPkceSession, code: String): OAuthTokenResult {
        val endpoint = tokenEndpoint(session.method)
        val params = linkedMapOf(
            "grant_type" to "authorization_code",
            "client_id" to session.clientId,
            "code" to code,
            "redirect_uri" to REDIRECT_URI,
            "code_verifier" to session.codeVerifier,
        )
        if (session.method == AuthMethod.OAUTH2_MICROSOFT) {
            params["scope"] = MS_SCOPE
        }
        return postTokenRequest(endpoint, params, fallbackRefresh = "")
    }

    fun refreshAccessToken(account: MailAccount): OAuthTokenResult {
        if (account.refreshToken.isBlank()) {
            throw IllegalStateException("OAuth2 refresh token missing; please re-authenticate")
        }
        val endpoint = tokenEndpoint(account.authMethod)
        val params = linkedMapOf(
            "grant_type" to "refresh_token",
            "client_id" to account.oauthClientId,
            "refresh_token" to account.refreshToken,
        )
        if (account.authMethod == AuthMethod.OAUTH2_MICROSOFT) {
            params["scope"] = MS_SCOPE
        }
        return postTokenRequest(endpoint, params, fallbackRefresh = account.refreshToken)
    }

    fun buildXoauth2Sasl(email: String, accessToken: String): String {
        val raw = "user=${email.trim()}\u0001auth=Bearer $accessToken\u0001\u0001"
        return Base64.encodeToString(raw.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    }

    private fun tokenEndpoint(method: AuthMethod): String = when (method) {
        AuthMethod.OAUTH2_MICROSOFT -> MS_TOKEN_ENDPOINT
        AuthMethod.OAUTH2_GOOGLE -> GOOGLE_TOKEN_ENDPOINT
        AuthMethod.PASSWORD, AuthMethod.SYSTEM_GOOGLE -> throw IllegalArgumentException("Not an OAuth2 method")
    }

    private fun postTokenRequest(
        endpoint: String,
        params: Map<String, String>,
        fallbackRefresh: String,
    ): OAuthTokenResult {
        val body = params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 15_000
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            setRequestProperty("Accept", "application/json")
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText() }.orEmpty()
            if (code !in 200..299) {
                val errDesc = runCatching { JSONObject(text).optString("error_description") }.getOrDefault("")
                throw IllegalStateException("OAuth2 error ($code): ${errDesc.ifBlank { text.take(180) }}")
            }
            val json = JSONObject(text)
            val access = json.getString("access_token")
            val refresh = json.optString("refresh_token", "").ifBlank { fallbackRefresh }
            val expiresInSec = json.optLong("expires_in", 3600L)
            return OAuthTokenResult(
                accessToken = access,
                refreshToken = refresh,
                expiresAtMillis = System.currentTimeMillis() + (expiresInSec * 1000L),
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun randomUrlSafe(byteCount: Int): String {
        val bytes = ByteArray(byteCount)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun sha256Base64Url(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }
}


sealed class SystemTokenResult {
    data class Success(val email: String, val token: String) : SystemTokenResult()
    data class ConsentRequired(val email: String, val intent: Intent) : SystemTokenResult()
}

object SystemAccountAuth {
    private const val TAG = "CustomMailOAuth"
    private const val GOOGLE_TYPE = "com.google"
    private const val MAIL_SCOPE = "oauth2:https://mail.google.com/"

    fun listGoogleAccounts(context: Context): List<String> {
        val am = AccountManager.get(context)
        return runCatching { am.getAccountsByType(GOOGLE_TYPE).map { it.name } }.getOrDefault(emptyList())
    }

    fun invalidateGoogleToken(context: Context, token: String) {
        if (token.isBlank()) return
        runCatching {
            AccountManager.get(context).invalidateAuthToken(GOOGLE_TYPE, token)
        }.onFailure {
            Log.w(TAG, "invalidateAuthToken failed", it)
        }
    }

    private fun findGoogleAccount(am: AccountManager, email: String): Account {
        val normalized = email.trim()
        val byType = runCatching { am.getAccountsByType(GOOGLE_TYPE).toList() }
            .onFailure { Log.w(TAG, "getAccountsByType failed", it) }
            .getOrDefault(emptyList())
        val all = if (byType.isNotEmpty()) {
            byType
        } else {
            runCatching { am.accounts.filter { it.type == GOOGLE_TYPE } }
                .onFailure { Log.w(TAG, "am.accounts failed", it) }
                .getOrDefault(emptyList())
        }
        return all.firstOrNull { it.name.equals(normalized, ignoreCase = true) }
            ?: if (normalized.isNotBlank()) {
                Account(normalized, GOOGLE_TYPE)
            } else {
                throw IllegalStateException("No matching system Google account found")
            }
    }

    private fun extractConsentIntent(bundle: Bundle): Intent? {
        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            bundle.getParcelable(AccountManager.KEY_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            bundle.getParcelable(AccountManager.KEY_INTENT)
        } ?: return null
        return Intent(raw).apply {
            flags = flags and Intent.FLAG_ACTIVITY_NEW_TASK.inv()
        }
    }

    fun fetchGoogleTokenInteractive(context: Context, email: String): SystemTokenResult {
        val am = AccountManager.get(context)
        val account = findGoogleAccount(am, email)
        val bundle = am.getAuthToken(account, MAIL_SCOPE, null, false, null, null).result
            ?: throw IllegalStateException("AccountManager returned null")
        val token = bundle.getString(AccountManager.KEY_AUTHTOKEN).orEmpty()
        if (token.isNotBlank()) return SystemTokenResult.Success(account.name, token)
        val authIntent = extractConsentIntent(bundle)
        if (authIntent != null) return SystemTokenResult.ConsentRequired(account.name, authIntent)
        throw IllegalStateException("Empty auth token from AccountManager")
    }

    fun fetchGoogleTokenBlocking(
        context: Context,
        email: String,
        notifyAuthFailure: Boolean = true,
    ): Pair<String, String> {
        val am = AccountManager.get(context)
        val account = findGoogleAccount(am, email)
        val bundle = am.getAuthToken(account, MAIL_SCOPE, null, notifyAuthFailure, null, null).result
            ?: throw IllegalStateException("AccountManager returned null")
        val token = bundle.getString(AccountManager.KEY_AUTHTOKEN).orEmpty()
        if (token.isNotBlank()) return account.name to token
        val authIntent = extractConsentIntent(bundle)
        if (authIntent != null) throw IllegalStateException("Google account consent required")
        throw IllegalStateException("Empty auth token from AccountManager")
    }
}
