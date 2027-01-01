/*
 * SPDX-FileCopyrightText: 2026 CustomOS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.customos.mail

import android.content.Context
import android.util.Base64
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.Charset
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

enum class LogicalFolder {
    INBOX, SENT, DRAFTS, TRASH
}

data class HeaderPage(
    val headers: List<MailHeader>,
    val totalExists: Int,
    val nextOffset: Int,
    val hasMore: Boolean,
)

object ImapSmtpClient {

    private const val TIMEOUT_MS = 18_000
    private const val MAX_FETCH = 35

    private class ImapSession(private val socket: SSLSocket) : AutoCloseable {
        private val input = BufferedInputStream(socket.inputStream, 16384)
        private val output = BufferedOutputStream(socket.outputStream, 8192)
        private var tagSeq = 0

        data class Response(val lines: List<String>, val literals: List<ByteArray>, val ok: Boolean, val statusLine: String)

        fun readGreeting(): String = readLineAscii()

        fun command(cmd: String, respondEmptyOnContinuation: Boolean = false): Response {
            val tag = "C%03d".format(Locale.US, ++tagSeq)
            val full = "$tag $cmd\r\n"
            output.write(full.toByteArray(Charsets.UTF_8))
            output.flush()

            val lines = mutableListOf<String>()
            val literals = mutableListOf<ByteArray>()
            while (true) {
                val line = readLineAscii()
                // Handle SASL error continuation '+' during AUTHENTICATE XOAUTH2
                if (respondEmptyOnContinuation && line.startsWith("+")) {
                    lines.add(line)
                    output.write("\r\n".toByteArray(Charsets.US_ASCII))
                    output.flush()
                    continue
                }
                val litMatch = Regex("\\{(\\d+)\\}$").find(line)
                if (litMatch != null) {
                    val litLen = litMatch.groupValues[1].toInt()
                    lines.add(line)
                    literals.add(readExactBytes(litLen))
                    val tail = readLineAscii()
                    if (tail.isNotEmpty()) lines.add(tail)
                    continue
                }
                if (line.startsWith("$tag ")) {
                    val ok = line.startsWith("$tag OK", ignoreCase = true)
                    return Response(lines, literals, ok, line)
                }
                lines.add(line)
            }
        }

        private fun readLineAscii(): String {
            val baos = ByteArrayOutputStream()
            while (true) {
                val b = input.read()
                if (b == -1) {
                    if (baos.size() == 0) throw EOFException("IMAP stream closed")
                    break
                }
                if (b == '\n'.code) break
                if (b != '\r'.code) baos.write(b)
            }
            return baos.toString(Charsets.ISO_8859_1.name())
        }

        private fun readExactBytes(count: Int): ByteArray {
            val buf = ByteArray(count)
            var offset = 0
            while (offset < count) {
                val r = input.read(buf, offset, count - offset)
                if (r <= 0) throw EOFException("Unexpected EOF reading IMAP literal")
                offset += r
            }
            return buf
        }

        override fun close() {
            runCatching {
                output.write("C999 LOGOUT\r\n".toByteArray(Charsets.US_ASCII))
                output.flush()
            }
            runCatching { socket.close() }
        }

        fun append(mailboxQuoted: String, flags: String, literalBytes: ByteArray): Response {
            val tag = "C%03d".format(Locale.US, ++tagSeq)
            val full = "$tag APPEND $mailboxQuoted ($flags) {${literalBytes.size}}\r\n"
            output.write(full.toByteArray(Charsets.UTF_8))
            output.flush()

            val lines = mutableListOf<String>()
            while (true) {
                val line = readLineAscii()
                lines.add(line)
                if (line.startsWith("+")) {
                    output.write(literalBytes)
                    output.write("\r\n".toByteArray(Charsets.US_ASCII))
                    output.flush()
                    break
                }
                if (line.startsWith("$tag ")) {
                    val ok = line.startsWith("$tag OK", ignoreCase = true)
                    return Response(lines, emptyList(), ok, line)
                }
            }

            while (true) {
                val line = readLineAscii()
                if (line.startsWith("$tag ")) {
                    val ok = line.startsWith("$tag OK", ignoreCase = true)
                    return Response(lines, emptyList(), ok, line)
                }
                lines.add(line)
            }
        }
    }

    fun ensureFreshAccount(context: Context?, account: MailAccount): MailAccount {
        if (account.authMethod == AuthMethod.PASSWORD) return account
        val now = System.currentTimeMillis()
        if (account.accessToken.isNotBlank() && now < account.tokenExpiresAt - 60_000L) {
            return account
        }
        val refreshed = if (account.authMethod == AuthMethod.SYSTEM_GOOGLE) {
            val ctx = context ?: return account
            if (account.accessToken.isNotBlank()) {
                SystemAccountAuth.invalidateGoogleToken(ctx, account.accessToken)
            }
            val (_, tok) = SystemAccountAuth.fetchGoogleTokenBlocking(
                context = ctx,
                email = account.email,
                notifyAuthFailure = true,
            )
            OAuthTokenResult(tok, "", System.currentTimeMillis() + 45 * 60_000L)
        } else {
            OAuth2Manager.refreshAccessToken(account)
        }
        val updated = account.copy(
            accessToken = refreshed.accessToken,
            refreshToken = refreshed.refreshToken,
            tokenExpiresAt = refreshed.expiresAtMillis,
        )
        if (context != null) {
            MailAccountStore.updateAccountTokens(context, updated)
        }
        return updated
    }

    private fun openImap(context: Context?, account: MailAccount): ImapSession {
        val fresh = ensureFreshAccount(context, account)
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val raw = Socket()
        raw.connect(InetSocketAddress(fresh.imapHost.trim(), fresh.imapPort), TIMEOUT_MS)
        val ssl = factory.createSocket(raw, fresh.imapHost.trim(), fresh.imapPort, true) as SSLSocket
        ssl.soTimeout = TIMEOUT_MS
        ssl.startHandshake()
        val session = ImapSession(ssl)
        session.readGreeting()

        val authResp = if (fresh.authMethod == AuthMethod.PASSWORD) {
            session.command("LOGIN ${imapQuote(fresh.email.trim())} ${imapQuote(fresh.password)}")
        } else {
            val sasl = OAuth2Manager.buildXoauth2Sasl(fresh.email, fresh.accessToken)
            session.command("AUTHENTICATE XOAUTH2 $sasl", respondEmptyOnContinuation = true)
        }
        if (!authResp.ok) {
            session.close()
            throw IllegalStateException("IMAP auth failed: ${authResp.statusLine}")
        }
        return session
    }

    private fun imapQuote(value: String): String {
        val escaped = value.replace("\\", "\\\\").replace("\"", "\\\"")
        return "\"$escaped\""
    }

    fun testConnection(context: Context?, account: MailAccount) {
        openImap(context, account).use { session ->
            val noop = session.command("NOOP")
            if (!noop.ok) throw IllegalStateException(noop.statusLine)
        }
    }

    private fun resolveFolderNameOrNull(session: ImapSession, folder: LogicalFolder): String? {
        if (folder == LogicalFolder.INBOX) return "INBOX"
        val listResp = session.command("LIST \"\" \"*\"")
        val names = listResp.lines.mapNotNull { line ->
            val match = Regex("^\\* LIST \\(([^)]*)\\) \"?[^\"]+\"? (.+)$", RegexOption.IGNORE_CASE).find(line)
            if (match != null) {
                val flags = match.groupValues[1].lowercase(Locale.US)
                val name = match.groupValues[2].trim().trim('"')
                flags to name
            } else {
                null
            }
        }
        val targetFlag = when (folder) {
            LogicalFolder.SENT -> "\\sent"
            LogicalFolder.DRAFTS -> "\\drafts"
            LogicalFolder.TRASH -> "\\trash"
            LogicalFolder.INBOX -> "\\inbox"
        }
        names.firstOrNull { it.first.contains(targetFlag) }?.let { return it.second }

        val fallbacks = when (folder) {
            LogicalFolder.SENT -> listOf("Sent", "Sent Mail", "Sent Items", "[Gmail]/Sent Mail", "Enviados")
            LogicalFolder.DRAFTS -> listOf("Drafts", "[Gmail]/Drafts", "Borradores")
            LogicalFolder.TRASH -> listOf("Trash", "Deleted", "Deleted Items", "[Gmail]/Trash", "Papelera")
            LogicalFolder.INBOX -> listOf("INBOX")
        }
        for (fb in fallbacks) {
            names.firstOrNull { it.second.equals(fb, ignoreCase = true) }?.let { return it.second }
        }
        return null
    }

    private fun resolveFolderName(session: ImapSession, folder: LogicalFolder): String {
        return resolveFolderNameOrNull(session, folder) ?: when (folder) {
            LogicalFolder.SENT -> "Sent"
            LogicalFolder.DRAFTS -> "Drafts"
            LogicalFolder.TRASH -> "Trash"
            LogicalFolder.INBOX -> "INBOX"
        }
    }

    private fun parseHeaderFetchResponse(resp: ImapSession.Response): List<MailHeader> {
        val result = mutableListOf<MailHeader>()
        var litIdx = 0
        for (line in resp.lines) {
            val uidMatch = Regex("UID (\\d+)", RegexOption.IGNORE_CASE).find(line)
            if (uidMatch != null && line.contains("{")) {
                val uid = uidMatch.groupValues[1].toLong()
                val flagsBlock = Regex("FLAGS \\(([^)]*)\\)", RegexOption.IGNORE_CASE).find(line)?.groupValues?.get(1).orEmpty()
                val seen = flagsBlock.contains("\\Seen", ignoreCase = true)
                val flagged = flagsBlock.contains("\\Flagged", ignoreCase = true)
                val headerRaw = if (litIdx < resp.literals.size) {
                    String(resp.literals[litIdx++], Charsets.UTF_8)
                } else {
                    ""
                }
                val headers = parseHeaders(headerRaw)
                result.add(
                    MailHeader(
                        uid = uid,
                        from = decodeRfc2047(headers["from"].orEmpty()),
                        to = decodeRfc2047(headers["to"].orEmpty()),
                        subject = decodeRfc2047(headers["subject"].orEmpty()),
                        date = headers["date"].orEmpty(),
                        seen = seen,
                        flagged = flagged,
                    ),
                )
            } else if (line.contains("{")) {
                litIdx++
            }
        }
        return result.sortedByDescending { it.uid }
    }

    fun fetchHeadersPage(
        context: Context?,
        account: MailAccount,
        folder: LogicalFolder,
        offset: Int = 0,
        limit: Int = MAX_FETCH,
    ): HeaderPage {
        openImap(context, account).use { session ->
            val mailbox = resolveFolderName(session, folder)
            val sel = session.command("SELECT ${imapQuote(mailbox)}")
            if (!sel.ok) return HeaderPage(emptyList(), 0, offset, false)

            val exists = sel.lines.firstNotNullOfOrNull { line ->
                Regex("^\\* (\\d+) EXISTS$", RegexOption.IGNORE_CASE).find(line)?.groupValues?.get(1)?.toIntOrNull()
            } ?: 0
            if (exists <= 0 || offset >= exists) {
                return HeaderPage(emptyList(), exists, exists, false)
            }

            val end = (exists - offset).coerceAtLeast(1)
            val start = (end - limit + 1).coerceAtLeast(1)
            val resp = session.command(
                "FETCH $start:$end (UID FLAGS BODY.PEEK[HEADER.FIELDS (FROM TO SUBJECT DATE)])",
            )
            if (!resp.ok) return HeaderPage(emptyList(), exists, offset, start > 1)

            val headers = parseHeaderFetchResponse(resp)
            val nextOffset = offset + (end - start + 1)
            return HeaderPage(
                headers = headers,
                totalExists = exists,
                nextOffset = nextOffset,
                hasMore = start > 1,
            )
        }
    }

    fun fetchHeaders(context: Context?, account: MailAccount, folder: LogicalFolder): List<MailHeader> {
        return fetchHeadersPage(context, account, folder, offset = 0, limit = MAX_FETCH).headers
    }

    fun searchMessages(
        context: Context?,
        account: MailAccount,
        folder: LogicalFolder,
        query: String,
        limit: Int = MAX_FETCH,
    ): List<MailHeader> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        openImap(context, account).use { session ->
            val mailbox = resolveFolderName(session, folder)
            val sel = session.command("SELECT ${imapQuote(mailbox)}")
            if (!sel.ok) return emptyList()

            val q = imapQuote(trimmed)
            var searchResp = session.command("UID SEARCH CHARSET UTF-8 OR OR SUBJECT $q FROM $q TEXT $q")
            if (!searchResp.ok) {
                searchResp = session.command("UID SEARCH OR SUBJECT $q FROM $q")
            }
            if (!searchResp.ok) {
                throw IllegalStateException("IMAP search failed: ${searchResp.statusLine}")
            }

            val uids = mutableListOf<Long>()
            for (line in searchResp.lines) {
                if (line.startsWith("* SEARCH", ignoreCase = true)) {
                    line.substringAfter("SEARCH", "")
                        .trim()
                        .split(Regex("\\s+"))
                        .mapNotNull { it.toLongOrNull() }
                        .forEach { uids.add(it) }
                }
            }
            val topUids = uids.distinct().sortedDescending().take(limit)
            if (topUids.isEmpty()) return emptyList()

            val uidSet = topUids.joinToString(",")
            val fetchResp = session.command(
                "UID FETCH $uidSet (UID FLAGS BODY.PEEK[HEADER.FIELDS (FROM TO SUBJECT DATE)])",
            )
            if (!fetchResp.ok) return emptyList()
            return parseHeaderFetchResponse(fetchResp)
        }
    }

    fun fetchMessageBody(context: Context?, account: MailAccount, folder: LogicalFolder, uid: Long): MailBody {
        openImap(context, account).use { session ->
            val mailbox = resolveFolderName(session, folder)
            val sel = session.command("SELECT ${imapQuote(mailbox)}")
            if (!sel.ok) throw IllegalStateException("Cannot open folder $mailbox")
            val resp = session.command("UID FETCH $uid (BODY.PEEK[])")
            if (!resp.ok || resp.literals.isEmpty()) {
                return MailBody(plainText = "", html = null)
            }
            session.command("UID STORE $uid +FLAGS (\\Seen)")
            val rawBytes = resp.literals.maxByOrNull { it.size } ?: ByteArray(0)
            return MimeParser.parseMessage(rawBytes)
        }
    }

    fun setFlagged(context: Context?, account: MailAccount, folder: LogicalFolder, uid: Long, flagged: Boolean) {
        openImap(context, account).use { session ->
            val mailbox = resolveFolderName(session, folder)
            if (!session.command("SELECT ${imapQuote(mailbox)}").ok) return
            val op = if (flagged) "+FLAGS" else "-FLAGS"
            session.command("UID STORE $uid $op (\\Flagged)")
        }
    }

    fun setSeen(context: Context?, account: MailAccount, folder: LogicalFolder, uid: Long, seen: Boolean) {
        openImap(context, account).use { session ->
            val mailbox = resolveFolderName(session, folder)
            if (!session.command("SELECT ${imapQuote(mailbox)}").ok) return
            val op = if (seen) "+FLAGS" else "-FLAGS"
            session.command("UID STORE $uid $op (\\Seen)")
        }
    }

    /**
     * Moves the message to Trash when not already in Trash and a Trash mailbox exists;
     * otherwise permanently deletes it with EXPUNGE.
     * @return true if moved to Trash, false if permanently deleted.
     */
    fun deleteMessage(context: Context?, account: MailAccount, folder: LogicalFolder, uid: Long): Boolean {
        openImap(context, account).use { session ->
            val mailbox = resolveFolderName(session, folder)
            if (!session.command("SELECT ${imapQuote(mailbox)}").ok) return false

            if (folder != LogicalFolder.TRASH) {
                val trashMailbox = resolveFolderNameOrNull(session, LogicalFolder.TRASH)
                if (trashMailbox != null && !trashMailbox.equals(mailbox, ignoreCase = true)) {
                    val moveResp = session.command("UID MOVE $uid ${imapQuote(trashMailbox)}")
                    if (moveResp.ok) return true
                    val copyResp = session.command("UID COPY $uid ${imapQuote(trashMailbox)}")
                    if (copyResp.ok) {
                        session.command("UID STORE $uid +FLAGS (\\Deleted)")
                        session.command("EXPUNGE")
                        return true
                    }
                }
            }

            session.command("UID STORE $uid +FLAGS (\\Deleted)")
            session.command("EXPUNGE")
            return false
        }
    }

    private fun appendToSentBestEffort(context: Context?, account: MailAccount, rawMessageBytes: ByteArray) {
        runCatching {
            openImap(context, account).use { session ->
                val sentMailbox = resolveFolderNameOrNull(session, LogicalFolder.SENT) ?: return
                session.append(imapQuote(sentMailbox), "\\Seen", rawMessageBytes)
            }
        }
    }

    // ---- SMTP Sender (SMTPS 465 + STARTTLS 587 + XOAUTH2) ----

    fun sendMail(
        context: Context?,
        account: MailAccount,
        to: String,
        subject: String,
        bodyText: String,
        cc: String = "",
        bcc: String = "",
        attachments: List<MailAttachment> = emptyList(),
    ) {
        val fresh = ensureFreshAccount(context, account)
        val toRecipients = parseRecipientList(to)
        val ccRecipients = parseRecipientList(cc)
        val bccRecipients = parseRecipientList(bcc)
        val allEnvelopeRecipients = (toRecipients + ccRecipients + bccRecipients).distinct()
        if (allEnvelopeRecipients.isEmpty()) throw IllegalArgumentException("Invalid recipient")

        val rawMessage = buildRfc5322Message(
            account = fresh,
            toRecipients = toRecipients,
            ccRecipients = ccRecipients,
            subject = subject,
            bodyText = bodyText,
            attachments = attachments,
        )

        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val raw = Socket()
        raw.connect(InetSocketAddress(fresh.smtpHost.trim(), fresh.smtpPort), TIMEOUT_MS)
        raw.soTimeout = TIMEOUT_MS

        var socket: Socket = if (fresh.smtpStartTls) {
            raw
        } else {
            (factory.createSocket(raw, fresh.smtpHost.trim(), fresh.smtpPort, true) as SSLSocket).apply {
                soTimeout = TIMEOUT_MS
                startHandshake()
            }
        }

        try {
            var input = BufferedInputStream(socket.inputStream)
            var output = BufferedOutputStream(socket.outputStream)

            expectSmtp(readSmtpResponse(input), 220)
            sendSmtpLine(output, "EHLO customos.local")
            expectSmtp(readSmtpResponse(input), 250)

            if (fresh.smtpStartTls) {
                sendSmtpLine(output, "STARTTLS")
                expectSmtp(readSmtpResponse(input), 220)
                val upgraded = factory.createSocket(socket, fresh.smtpHost.trim(), fresh.smtpPort, true) as SSLSocket
                upgraded.soTimeout = TIMEOUT_MS
                upgraded.startHandshake()
                socket = upgraded
                input = BufferedInputStream(socket.inputStream)
                output = BufferedOutputStream(socket.outputStream)
                sendSmtpLine(output, "EHLO customos.local")
                expectSmtp(readSmtpResponse(input), 250)
            }

            if (fresh.authMethod == AuthMethod.PASSWORD) {
                val plainToken = Base64.encodeToString(
                    "\u0000${fresh.email.trim()}\u0000${fresh.password}".toByteArray(Charsets.UTF_8),
                    Base64.NO_WRAP,
                )
                sendSmtpLine(output, "AUTH PLAIN $plainToken")
                val authResp = readSmtpResponse(input)
                if (!authResp.startsWith("235")) {
                    sendSmtpLine(output, "AUTH LOGIN")
                    expectSmtp(readSmtpResponse(input), 334)
                    sendSmtpLine(output, Base64.encodeToString(fresh.email.trim().toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                    expectSmtp(readSmtpResponse(input), 334)
                    sendSmtpLine(output, Base64.encodeToString(fresh.password.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                    expectSmtp(readSmtpResponse(input), 235)
                }
            } else {
                val sasl = OAuth2Manager.buildXoauth2Sasl(fresh.email, fresh.accessToken)
                sendSmtpLine(output, "AUTH XOAUTH2 $sasl")
                val authResp = readSmtpResponse(input)
                if (authResp.startsWith("334")) {
                    sendSmtpLine(output, "")
                    val errResp = readSmtpResponse(input)
                    throw IllegalStateException("SMTP XOAUTH2 failed: $errResp")
                }
                expectSmtp(authResp, 235)
            }

            sendSmtpLine(output, "MAIL FROM:<${fresh.email.trim()}>")
            expectSmtp(readSmtpResponse(input), 250)

            for (rcpt in allEnvelopeRecipients) {
                sendSmtpLine(output, "RCPT TO:<$rcpt>")
                val r = readSmtpResponse(input)
                if (!r.startsWith("250") && !r.startsWith("251")) {
                    throw IllegalStateException("SMTP RCPT failed: $r")
                }
            }

            sendSmtpLine(output, "DATA")
            expectSmtp(readSmtpResponse(input), 354)

            val rawBytes = rawMessage.toByteArray(Charsets.US_ASCII)
            output.write(rawBytes)
            output.write(".\r\n".toByteArray(Charsets.US_ASCII))
            output.flush()
            expectSmtp(readSmtpResponse(input), 250)

            sendSmtpLine(output, "QUIT")
            runCatching { readSmtpResponse(input) }

            // Best-effort IMAP APPEND to Sent folder (non-fatal if Sent folder differs or fails)
            appendToSentBestEffort(context, fresh, rawBytes)
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun parseRecipientList(raw: String): List<String> =
        raw.split(',', ';').map { it.trim() }.filter { it.contains('@') }

    private fun encodeRfc2047Word(value: String): String =
        "=?UTF-8?B?${Base64.encodeToString(value.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)}?="

    private fun buildRfc5322Message(
        account: MailAccount,
        toRecipients: List<String>,
        ccRecipients: List<String>,
        subject: String,
        bodyText: String,
        attachments: List<MailAttachment>,
    ): String {
        val rfcDate = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US).format(Date())
        val messageId = "<${UUID.randomUUID()}@customos.local>"
        val encodedSubject = encodeRfc2047Word(subject)
        val fromDisplay = if (account.displayName.isNotBlank()) {
            "${encodeRfc2047Word(account.displayName)} <${account.email.trim()}>"
        } else {
            "<${account.email.trim()}>"
        }
        val bodyBase64 = Base64.encodeToString(bodyText.toByteArray(Charsets.UTF_8), Base64.CRLF)

        return buildString {
            append("Message-ID: ").append(messageId).append("\r\n")
            append("From: ").append(fromDisplay).append("\r\n")
            if (toRecipients.isNotEmpty()) {
                append("To: ").append(toRecipients.joinToString(", ")).append("\r\n")
            }
            if (ccRecipients.isNotEmpty()) {
                append("Cc: ").append(ccRecipients.joinToString(", ")).append("\r\n")
            }
            append("Subject: ").append(encodedSubject).append("\r\n")
            append("Date: ").append(rfcDate).append("\r\n")
            append("MIME-Version: 1.0\r\n")

            if (attachments.isEmpty()) {
                append("Content-Type: text/plain; charset=UTF-8\r\n")
                append("Content-Transfer-Encoding: base64\r\n")
                append("\r\n")
                append(bodyBase64)
                if (!endsWith("\r\n")) append("\r\n")
            } else {
                val boundary = "----CustomMail_${UUID.randomUUID().toString().replace("-", "")}"
                append("Content-Type: multipart/mixed; boundary=\"").append(boundary).append("\"\r\n")
                append("\r\n")

                // Text body part
                append("--").append(boundary).append("\r\n")
                append("Content-Type: text/plain; charset=UTF-8\r\n")
                append("Content-Transfer-Encoding: base64\r\n")
                append("\r\n")
                append(bodyBase64)
                if (!endsWith("\r\n")) append("\r\n")

                // Attachment parts
                for (att in attachments) {
                    val safeName = if (att.filename.all { it.code in 32..126 && it != '"' && it != '\\' }) {
                        att.filename
                    } else {
                        encodeRfc2047Word(att.filename)
                    }
                    val safeMime = att.mimeType.ifBlank { "application/octet-stream" }
                    append("--").append(boundary).append("\r\n")
                    append("Content-Type: ").append(safeMime).append("; name=\"").append(safeName).append("\"\r\n")
                    append("Content-Disposition: attachment; filename=\"").append(safeName).append("\"\r\n")
                    append("Content-Transfer-Encoding: base64\r\n")
                    append("\r\n")
                    append(Base64.encodeToString(att.data, Base64.CRLF))
                    if (!endsWith("\r\n")) append("\r\n")
                }

                append("--").append(boundary).append("--\r\n")
            }
        }
    }

    private fun sendSmtpLine(output: BufferedOutputStream, line: String) {
        output.write("$line\r\n".toByteArray(Charsets.UTF_8))
        output.flush()
    }

    private fun readSmtpResponse(input: InputStream): String {
        val sb = StringBuilder()
        while (true) {
            val line = readAsciiLine(input)
            sb.append(line).append('\n')
            if (line.length >= 4 && line[3] == ' ') break
            if (line.length < 4) break
        }
        return sb.toString().trim()
    }

    private fun readAsciiLine(input: InputStream): String {
        val baos = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1) break
            if (b == '\n'.code) break
            if (b != '\r'.code) baos.write(b)
        }
        return baos.toString(Charsets.ISO_8859_1.name())
    }

    private fun expectSmtp(resp: String, code: Int) {
        if (!resp.startsWith(code.toString())) {
            throw IllegalStateException("SMTP error (expected $code): $resp")
        }
    }

    fun parseHeaders(raw: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        var lastKey: String? = null
        raw.lines().forEach { line ->
            if ((line.startsWith(" ") || line.startsWith("\t")) && lastKey != null) {
                map[lastKey!!] = (map[lastKey!!].orEmpty() + " " + line.trim()).trim()
            } else {
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val key = line.substring(0, colon).trim().lowercase(Locale.US)
                    val value = line.substring(colon + 1).trim()
                    map[key] = value
                    lastKey = key
                }
            }
        }
        return map
    }

    fun decodeRfc2047(input: String): String {
        if (!input.contains("=?")) return input
        val regex = Regex("=\\?([^?]+)\\?([bBqQ])\\?([^?]+)\\?=")
        return regex.replace(input) { m ->
            val charsetName = m.groupValues[1]
            val enc = m.groupValues[2].uppercase(Locale.US)
            val data = m.groupValues[3]
            val cs = runCatching { Charset.forName(charsetName) }.getOrDefault(Charsets.UTF_8)
            runCatching {
                val bytes = if (enc == "B") {
                    Base64.decode(data, Base64.DEFAULT)
                } else {
                    decodeQuotedPrintable(data.replace('_', ' '))
                }
                String(bytes, cs)
            }.getOrDefault(m.value)
        }
    }

    fun decodeQuotedPrintable(input: String): ByteArray {
        val cleaned = input.replace("=\r\n", "").replace("=\n", "")
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < cleaned.length) {
            val ch = cleaned[i]
            if (ch == '=' && i + 2 < cleaned.length) {
                val hex = cleaned.substring(i + 1, i + 3)
                val byteVal = hex.toIntOrNull(16)
                if (byteVal != null) {
                    out.write(byteVal)
                    i += 3
                    continue
                }
            }
            out.write(ch.code and 0xFF)
            i++
        }
        return out.toByteArray()
    }
}

private object MimeParser {

    fun parseMessage(rawBytes: ByteArray): MailBody {
        val raw = String(rawBytes, Charsets.ISO_8859_1)
        val (headerText, bodyText) = splitHeaderBody(raw)
        val headers = ImapSmtpClient.parseHeaders(headerText)
        val contentType = headers["content-type"].orEmpty().ifBlank { "text/plain; charset=utf-8" }
        val encoding = headers["content-transfer-encoding"].orEmpty().trim().lowercase(Locale.US)
        val disposition = headers["content-disposition"].orEmpty()

        var plainFound: String? = null
        var htmlFound: String? = null
        val attachments = mutableListOf<MailAttachment>()

        fun walk(ct: String, enc: String, disp: String, body: String) {
            val lowerCt = ct.lowercase(Locale.US)
            val lowerDisp = disp.lowercase(Locale.US)
            if (lowerCt.contains("multipart/")) {
                val boundary = extractParam(ct, "boundary") ?: return
                val delimiter = "--$boundary"
                val parts = body.split(delimiter)
                for (i in 1 until parts.size) {
                    val part = parts[i]
                    if (part.startsWith("--")) break
                    val trimmed = part.removePrefix("\r\n").removePrefix("\n")
                    val (pHeader, pBody) = splitHeaderBody(trimmed)
                    val pHeaders = ImapSmtpClient.parseHeaders(pHeader)
                    val pCt = pHeaders["content-type"].orEmpty().ifBlank { "text/plain; charset=utf-8" }
                    val pEnc = pHeaders["content-transfer-encoding"].orEmpty().trim().lowercase(Locale.US)
                    val pDisp = pHeaders["content-disposition"].orEmpty()
                    walk(pCt, pEnc, pDisp, pBody)
                }
                return
            }

            val filename = extractFilename(disp, ct)
            val isExplicitAttachment = lowerDisp.contains("attachment")
            val isTextBodyPart = lowerCt.startsWith("text/plain") || lowerCt.startsWith("text/html")

            if (isExplicitAttachment || (filename != null && !isTextBodyPart) || !isTextBodyPart) {
                val mimeType = ct.substringBefore(';').trim().lowercase(Locale.US)
                    .ifBlank { "application/octet-stream" }
                val bytes = decodePartBytes(body, enc)
                if (bytes.isNotEmpty() || filename != null) {
                    val resolvedName = filename?.ifBlank { null } ?: "attachment_${attachments.size + 1}"
                    attachments.add(
                        MailAttachment(
                            filename = resolvedName,
                            mimeType = mimeType,
                            data = bytes,
                        ),
                    )
                }
                return
            }

            if (lowerCt.contains("text/html")) {
                if (htmlFound == null) htmlFound = decodePartText(body, ct, enc)
            } else if (lowerCt.contains("text/plain")) {
                if (plainFound == null) plainFound = decodePartText(body, ct, enc)
            }
        }

        walk(contentType, encoding, disposition, bodyText)
        return MailBody(
            plainText = plainFound ?: "",
            html = htmlFound,
            attachments = attachments,
        )
    }

    private fun splitHeaderBody(raw: String): Pair<String, String> {
        val crlf = raw.indexOf("\r\n\r\n")
        if (crlf >= 0) return raw.substring(0, crlf) to raw.substring(crlf + 4)
        val lf = raw.indexOf("\n\n")
        if (lf >= 0) return raw.substring(0, lf) to raw.substring(lf + 2)
        return raw to ""
    }

    private fun extractParam(header: String, name: String): String? {
        val regex = Regex("$name\\s*=\\s*\"?([^\";\\r\\n]+)\"?", RegexOption.IGNORE_CASE)
        return regex.find(header)?.groupValues?.get(1)?.trim()
    }

    private fun extractFilename(disposition: String, contentType: String): String? {
        // RFC 2231 extended parameter: filename*=UTF-8''encoded%20name.pdf
        val rfc2231 = Regex("filename\\*\\s*=\\s*([^;\\r\\n]+)", RegexOption.IGNORE_CASE)
            .find(disposition)?.groupValues?.get(1)?.trim()?.trim('"')
        if (!rfc2231.isNullOrBlank()) {
            val parts = rfc2231.split("''", limit = 2)
            if (parts.size == 2) {
                val charset = parts[0].substringBefore('\'').ifBlank { "UTF-8" }
                return runCatching { URLDecoder.decode(parts[1], charset) }.getOrDefault(parts[1])
            }
        }
        val rawName = extractParam(disposition, "filename") ?: extractParam(contentType, "name") ?: return null
        return ImapSmtpClient.decodeRfc2047(rawName)
    }

    private fun decodePartBytes(rawBody: String, transferEncoding: String): ByteArray {
        return when {
            transferEncoding.contains("base64") -> {
                val clean = rawBody.replace(Regex("\\s+"), "")
                runCatching { Base64.decode(clean, Base64.DEFAULT) }
                    .getOrDefault(rawBody.toByteArray(Charsets.ISO_8859_1))
            }
            transferEncoding.contains("quoted-printable") -> {
                ImapSmtpClient.decodeQuotedPrintable(rawBody)
            }
            else -> rawBody.toByteArray(Charsets.ISO_8859_1)
        }
    }

    private fun decodePartText(rawBody: String, contentType: String, transferEncoding: String): String {
        val charsetName = extractParam(contentType, "charset") ?: "UTF-8"
        val cs = runCatching { Charset.forName(charsetName) }.getOrDefault(Charsets.UTF_8)
        return String(decodePartBytes(rawBody, transferEncoding), cs)
    }
}
