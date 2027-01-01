/*
 * SPDX-FileCopyrightText: 2026 CustomOS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.customos.mail

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class MailProviderPreset(
    val label: String,
    val imapHost: String,
    val imapPort: Int,
    val smtpHost: String,
    val smtpPort: Int,
    val smtpStartTls: Boolean,
    val defaultAuth: AuthMethod,
) {
    GMAIL("Gmail", "imap.gmail.com", 993, "smtp.gmail.com", 465, false, AuthMethod.SYSTEM_GOOGLE),
    OUTLOOK("Outlook", "outlook.office365.com", 993, "smtp.office365.com", 587, true, AuthMethod.OAUTH2_MICROSOFT),
    YAHOO("Yahoo", "imap.mail.yahoo.com", 993, "smtp.mail.yahoo.com", 465, false, AuthMethod.PASSWORD),
    ICLOUD("iCloud", "imap.mail.me.com", 993, "smtp.mail.me.com", 587, true, AuthMethod.PASSWORD),
    CUSTOM("IMAP/SMTP", "", 993, "", 465, false, AuthMethod.PASSWORD),
}

data class MailAccount(
    val id: String = UUID.randomUUID().toString(),
    val displayName: String,
    val email: String,
    val password: String = "",
    val imapHost: String,
    val imapPort: Int = 993,
    val smtpHost: String,
    val smtpPort: Int = 465,
    val smtpStartTls: Boolean = false,
    val authMethod: AuthMethod = AuthMethod.PASSWORD,
    val oauthClientId: String = "",
    val accessToken: String = "",
    val refreshToken: String = "",
    val tokenExpiresAt: Long = 0L,
)

data class MailHeader(
    val uid: Long,
    val from: String,
    val to: String,
    val subject: String,
    val date: String,
    val seen: Boolean,
    val flagged: Boolean,
)

data class MailAttachment(
    val filename: String,
    val mimeType: String,
    val data: ByteArray,
) {
    val sizeBytes: Int get() = data.size

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MailAttachment) return false
        return filename == other.filename && mimeType == other.mimeType && data.contentEquals(other.data)
    }

    override fun hashCode(): Int {
        var result = filename.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + data.contentHashCode()
        return result
    }
}

data class MailBody(
    val plainText: String,
    val html: String?,
    val attachments: List<MailAttachment> = emptyList(),
)

data class ComposeDraft(
    val to: String = "",
    val cc: String = "",
    val bcc: String = "",
    val subject: String = "",
    val body: String = "",
) {
    fun isBlank(): Boolean =
        to.isBlank() && cc.isBlank() && bcc.isBlank() && subject.isBlank() && body.isBlank()
}

object MailCrypto {
    private const val KEY_ALIAS = "CustomMailAesKey"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val enc = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val out = ByteArray(1 + iv.size + enc.size)
        out[0] = iv.size.toByte()
        System.arraycopy(iv, 0, out, 1, iv.size)
        System.arraycopy(enc, 0, out, 1 + iv.size, enc.size)
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    fun decrypt(encoded: String): String {
        if (encoded.isEmpty()) return ""
        val raw = Base64.decode(encoded, Base64.NO_WRAP)
        if (raw.size < 14) return ""
        val ivLen = raw[0].toInt() and 0xFF
        val iv = raw.copyOfRange(1, 1 + ivLen)
        val body = raw.copyOfRange(1 + ivLen, raw.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(body), Charsets.UTF_8)
    }
}

object MailAccountStore {
    private const val ACCOUNTS_FILE = "mail_accounts.json"
    private const val SYNC_PREFS = "custom_mail_sync_prefs"
    private const val MAX_CACHED_BODIES = 50
    private const val MAX_CACHED_ATTACHMENT_BYTES = 4 * 1024 * 1024

    private fun accountsFile(context: Context): File = File(context.filesDir, ACCOUNTS_FILE)

    fun loadAccounts(context: Context): List<MailAccount> {
        val f = accountsFile(context)
        if (!f.exists()) return emptyList()
        val list = mutableListOf<MailAccount>()
        runCatching {
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val pass = runCatching { MailCrypto.decrypt(o.optString("encPassword", "")) }.getOrDefault("")
                val access = runCatching { MailCrypto.decrypt(o.optString("encAccessToken", "")) }.getOrDefault("")
                val refresh = runCatching { MailCrypto.decrypt(o.optString("encRefreshToken", "")) }.getOrDefault("")
                val authMethod = runCatching {
                    AuthMethod.valueOf(o.optString("authMethod", AuthMethod.PASSWORD.name))
                }.getOrDefault(AuthMethod.PASSWORD)
                list.add(
                    MailAccount(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        displayName = o.optString("displayName", ""),
                        email = o.optString("email", ""),
                        password = pass,
                        imapHost = o.optString("imapHost", ""),
                        imapPort = o.optInt("imapPort", 993),
                        smtpHost = o.optString("smtpHost", ""),
                        smtpPort = o.optInt("smtpPort", 465),
                        smtpStartTls = o.optBoolean("smtpStartTls", false),
                        authMethod = authMethod,
                        oauthClientId = o.optString("oauthClientId", ""),
                        accessToken = access,
                        refreshToken = refresh,
                        tokenExpiresAt = o.optLong("tokenExpiresAt", 0L),
                    ),
                )
            }
        }
        return list
    }

    fun saveAccounts(context: Context, accounts: List<MailAccount>) {
        val arr = JSONArray()
        accounts.forEach { a ->
            arr.put(
                JSONObject().apply {
                    put("id", a.id)
                    put("displayName", a.displayName)
                    put("email", a.email)
                    put("encPassword", runCatching { MailCrypto.encrypt(a.password) }.getOrDefault(""))
                    put("imapHost", a.imapHost)
                    put("imapPort", a.imapPort)
                    put("smtpHost", a.smtpHost)
                    put("smtpPort", a.smtpPort)
                    put("smtpStartTls", a.smtpStartTls)
                    put("authMethod", a.authMethod.name)
                    put("oauthClientId", a.oauthClientId)
                    put("encAccessToken", runCatching { MailCrypto.encrypt(a.accessToken) }.getOrDefault(""))
                    put("encRefreshToken", runCatching { MailCrypto.encrypt(a.refreshToken) }.getOrDefault(""))
                    put("tokenExpiresAt", a.tokenExpiresAt)
                },
            )
        }
        runCatching { accountsFile(context).writeText(arr.toString()) }
    }

    fun updateAccountTokens(context: Context, updatedAccount: MailAccount) {
        val current = loadAccounts(context)
        if (current.none { it.id == updatedAccount.id }) return
        val next = current.map { if (it.id == updatedAccount.id) updatedAccount else it }
        saveAccounts(context, next)
    }

    private fun cacheFile(context: Context, accountId: String, folderKey: String): File {
        val safe = (accountId + "_" + folderKey).replace(Regex("[^A-Za-z0-9_-]"), "_")
        return File(context.filesDir, "cache_$safe.json")
    }

    fun loadCachedHeaders(context: Context, accountId: String, folderKey: String): List<MailHeader> {
        val f = cacheFile(context, accountId, folderKey)
        if (!f.exists()) return emptyList()
        val list = mutableListOf<MailHeader>()
        runCatching {
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    MailHeader(
                        uid = o.optLong("uid"),
                        from = o.optString("from"),
                        to = o.optString("to"),
                        subject = o.optString("subject"),
                        date = o.optString("date"),
                        seen = o.optBoolean("seen"),
                        flagged = o.optBoolean("flagged"),
                    ),
                )
            }
        }
        return list
    }

    fun saveCachedHeaders(context: Context, accountId: String, folderKey: String, headers: List<MailHeader>) {
        val arr = JSONArray()
        headers.forEach { h ->
            arr.put(
                JSONObject().apply {
                    put("uid", h.uid)
                    put("from", h.from)
                    put("to", h.to)
                    put("subject", h.subject)
                    put("date", h.date)
                    put("seen", h.seen)
                    put("flagged", h.flagged)
                },
            )
        }
        runCatching { cacheFile(context, accountId, folderKey).writeText(arr.toString()) }
    }

    private fun bodyCacheDir(context: Context): File =
        File(context.cacheDir, "mail_bodies").apply { if (!exists()) mkdirs() }

    private fun bodyCacheFile(context: Context, accountId: String, folderKey: String, uid: Long): File {
        val safe = (accountId + "_" + folderKey).replace(Regex("[^A-Za-z0-9_-]"), "_")
        return File(bodyCacheDir(context), "body_${safe}_$uid.json")
    }

    fun loadCachedBody(context: Context, accountId: String, folderKey: String, uid: Long): MailBody? {
        val f = bodyCacheFile(context, accountId, folderKey, uid)
        if (!f.exists()) return null
        return runCatching {
            val o = JSONObject(f.readText())
            val plain = o.optString("plainText", "")
            val html = if (o.has("html") && !o.isNull("html")) o.getString("html") else null
            val atts = mutableListOf<MailAttachment>()
            val attArr = o.optJSONArray("attachments")
            if (attArr != null) {
                for (i in 0 until attArr.length()) {
                    val ao = attArr.getJSONObject(i)
                    val b64 = ao.optString("dataBase64", "")
                    val bytes = if (b64.isNotEmpty()) Base64.decode(b64, Base64.DEFAULT) else ByteArray(0)
                    atts.add(
                        MailAttachment(
                            filename = ao.optString("filename", "attachment"),
                            mimeType = ao.optString("mimeType", "application/octet-stream"),
                            data = bytes,
                        ),
                    )
                }
            }
            MailBody(plainText = plain, html = html, attachments = atts)
        }.getOrNull()
    }

    fun saveCachedBody(context: Context, accountId: String, folderKey: String, uid: Long, body: MailBody) {
        runCatching {
            val attArr = JSONArray()
            body.attachments.forEach { att ->
                if (att.sizeBytes <= MAX_CACHED_ATTACHMENT_BYTES) {
                    attArr.put(
                        JSONObject().apply {
                            put("filename", att.filename)
                            put("mimeType", att.mimeType)
                            put("dataBase64", Base64.encodeToString(att.data, Base64.NO_WRAP))
                        },
                    )
                }
            }
            val obj = JSONObject().apply {
                put("plainText", body.plainText)
                if (body.html != null) put("html", body.html) else put("html", JSONObject.NULL)
                put("attachments", attArr)
            }
            bodyCacheFile(context, accountId, folderKey, uid).writeText(obj.toString())
            pruneBodyCache(context)
        }
    }

    fun deleteCachedBody(context: Context, accountId: String, folderKey: String, uid: Long) {
        runCatching { bodyCacheFile(context, accountId, folderKey, uid).delete() }
    }

    private fun pruneBodyCache(context: Context) {
        val files = bodyCacheDir(context).listFiles() ?: return
        if (files.size <= MAX_CACHED_BODIES) return
        files.sortedBy { it.lastModified() }
            .take(files.size - MAX_CACHED_BODIES)
            .forEach { runCatching { it.delete() } }
    }

    private fun draftFile(context: Context, accountId: String): File {
        val safe = accountId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        return File(context.filesDir, "draft_$safe.json")
    }

    fun loadLocalDraft(context: Context, accountId: String): ComposeDraft? {
        val f = draftFile(context, accountId)
        if (!f.exists()) return null
        return runCatching {
            val o = JSONObject(f.readText())
            ComposeDraft(
                to = o.optString("to", ""),
                cc = o.optString("cc", ""),
                bcc = o.optString("bcc", ""),
                subject = o.optString("subject", ""),
                body = o.optString("body", ""),
            ).takeUnless { it.isBlank() }
        }.getOrNull()
    }

    fun saveLocalDraft(context: Context, accountId: String, draft: ComposeDraft) {
        if (draft.isBlank()) {
            clearLocalDraft(context, accountId)
            return
        }
        val o = JSONObject().apply {
            put("to", draft.to)
            put("cc", draft.cc)
            put("bcc", draft.bcc)
            put("subject", draft.subject)
            put("body", draft.body)
        }
        runCatching { draftFile(context, accountId).writeText(o.toString()) }
    }

    fun clearLocalDraft(context: Context, accountId: String) {
        runCatching { draftFile(context, accountId).delete() }
    }

    fun getLastNotifiedUid(context: Context, accountId: String): Long {
        val prefs = context.getSharedPreferences(SYNC_PREFS, Context.MODE_PRIVATE)
        return prefs.getLong("last_uid_$accountId", 0L)
    }

    fun setLastNotifiedUid(context: Context, accountId: String, uid: Long) {
        if (uid <= 0L) return
        val prefs = context.getSharedPreferences(SYNC_PREFS, Context.MODE_PRIVATE)
        val current = prefs.getLong("last_uid_$accountId", 0L)
        if (uid > current) {
            prefs.edit().putLong("last_uid_$accountId", uid).apply()
        }
    }
}
