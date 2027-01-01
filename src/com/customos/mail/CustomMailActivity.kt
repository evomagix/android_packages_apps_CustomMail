/*
 * SPDX-FileCopyrightText: 2026 CustomOS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.customos.mail

import android.accounts.AccountManager
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Forward
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Drafts
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.MarkEmailUnread
import androidx.compose.material.icons.rounded.Outbox
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class ComposeDraft(
    val to: String = "",
    val subject: String = "",
    val body: String = "",
)

class CustomMailActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        handleOAuthRedirect(intent)
        val mailtoDraft = parseMailtoIntent(intent)
        setContent {
            CustomMailTheme {
                CustomMailApp(initialDraft = mailtoDraft)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOAuthRedirect(intent)
    }

    private fun handleOAuthRedirect(intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme == "com.customos.mail" && uri.path == "/oauth2redirect") {
            OAuth2Manager.onRedirectUri(uri)
        }
    }

    private fun parseMailtoIntent(intent: Intent?): ComposeDraft? {
        val data = intent?.data ?: return null
        if (data.scheme != "mailto") return null
        val to = data.schemeSpecificPart?.substringBefore('?')?.trim().orEmpty()
        val subject = data.getQueryParameter("subject").orEmpty()
        val body = data.getQueryParameter("body").orEmpty()
        return ComposeDraft(to = to, subject = subject, body = body)
    }
}

@Composable
private fun CustomMailTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val darkTheme = isSystemInDarkTheme()
    val amoled = remember(context) {
        Settings.Secure.getInt(context.contentResolver, "custom_monet_amoled_black", 0) == 1
    }
    val baseScheme = if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    val scheme = if (darkTheme && amoled) {
        baseScheme.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color(0xFF0A0A0A),
            surfaceContainer = Color(0xFF121212),
        )
    } else {
        baseScheme
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomMailApp(initialDraft: ComposeDraft?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var accounts by remember { mutableStateOf(MailAccountStore.loadAccounts(context)) }
    var activeAccountId by remember { mutableStateOf(accounts.firstOrNull()?.id) }
    var selectedFolder by remember { mutableStateOf(LogicalFolder.INBOX) }
    var headers by remember { mutableStateOf<List<MailHeader>>(emptyList()) }
    var syncing by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    var openedMessage by remember { mutableStateOf<MailHeader?>(null) }
    var composeDraft by remember { mutableStateOf(initialDraft) }
    var showAddAccount by remember { mutableStateOf(false) }
    var showManageAccounts by remember { mutableStateOf(false) }

    val activeAccount = accounts.firstOrNull { it.id == activeAccountId } ?: accounts.firstOrNull()

    fun syncCurrentFolder() {
        val acc = activeAccount ?: return
        scope.launch {
            syncing = true
            try {
                val fresh = withContext(Dispatchers.IO) {
                    ImapSmtpClient.fetchHeaders(context, acc, selectedFolder)
                }
                // Reload accounts in case OAuth2 token was refreshed
                accounts = MailAccountStore.loadAccounts(context)
                headers = fresh
                MailAccountStore.saveCachedHeaders(context, acc.id, selectedFolder.name, fresh)
            } catch (t: Throwable) {
                snackbar.showSnackbar(t.message ?: "Sync failed")
            } finally {
                syncing = false
            }
        }
    }

    LaunchedEffect(activeAccount?.id, selectedFolder) {
        val acc = activeAccount ?: return@LaunchedEffect
        headers = MailAccountStore.loadCachedHeaders(context, acc.id, selectedFolder.name)
        syncCurrentFolder()
    }

    composeDraft?.let { draft ->
        if (activeAccount != null) {
            ComposeScreen(
                account = activeAccount,
                initial = draft,
                onBack = { composeDraft = null },
                onSent = {
                    accounts = MailAccountStore.loadAccounts(context)
                    composeDraft = null
                    scope.launch { snackbar.showSnackbar(context.getString(R.string.sent_ok)) }
                },
            )
            return
        }
    }

    openedMessage?.let { msg ->
        if (activeAccount != null) {
            MessageReaderScreen(
                account = activeAccount,
                folder = selectedFolder,
                header = msg,
                onBack = { openedMessage = null },
                onReply = { body ->
                    val replyTo = extractEmailAddress(msg.from)
                    val subj = if (msg.subject.startsWith("Re:", true)) msg.subject else "Re: ${msg.subject}"
                    val quote = "\n\n--- ${msg.from} ---\n" + body.plainText.take(600)
                    openedMessage = null
                    composeDraft = ComposeDraft(to = replyTo, subject = subj, body = quote)
                },
                onForward = { body ->
                    val subj = if (msg.subject.startsWith("Fwd:", true)) msg.subject else "Fwd: ${msg.subject}"
                    val fwd = "\n\n--- Forwarded from ${msg.from} ---\n" + body.plainText.take(1200)
                    openedMessage = null
                    composeDraft = ComposeDraft(to = "", subject = subj, body = fwd)
                },
                onToggleUnread = {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            runCatching { ImapSmtpClient.setSeen(context, activeAccount, selectedFolder, msg.uid, false) }
                        }
                        headers = headers.map { if (it.uid == msg.uid) it.copy(seen = false) else it }
                        openedMessage = null
                    }
                },
                onDelete = {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            runCatching { ImapSmtpClient.deleteMessage(context, activeAccount, selectedFolder, msg.uid) }
                        }
                        headers = headers.filterNot { it.uid == msg.uid }
                        openedMessage = null
                    }
                },
            )
            return
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.app_name), fontWeight = FontWeight.Bold)
                        if (activeAccount != null) {
                            val badge = if (activeAccount.authMethod != AuthMethod.PASSWORD) " · OAuth2" else ""
                            Text(
                                activeAccount.email + badge,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                actions = {
                    if (activeAccount != null) {
                        IconButton(onClick = { syncCurrentFolder() }, enabled = !syncing) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null)
                        }
                        IconButton(onClick = { showManageAccounts = true }) {
                            Icon(Icons.Rounded.AccountCircle, contentDescription = stringResource(R.string.manage_accounts))
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        floatingActionButton = {
            if (activeAccount != null) {
                ExtendedFloatingActionButton(
                    onClick = { composeDraft = ComposeDraft() },
                    icon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                    text = { Text(stringResource(R.string.compose)) },
                )
            }
        },
    ) { innerPadding ->
        if (activeAccount == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(28.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(88.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.Email,
                                contentDescription = null,
                                modifier = Modifier.size(44.dp),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    Text(
                        stringResource(R.string.welcome_title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        stringResource(R.string.welcome_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(24.dp))
                    Button(
                        onClick = { showAddAccount = true },
                        shape = RoundedCornerShape(20.dp),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.add_account))
                    }
                }
            }
        } else {
            val filtered = remember(headers, searchQuery) {
                if (searchQuery.isBlank()) headers
                else headers.filter {
                    it.subject.contains(searchQuery, true) || it.from.contains(searchQuery, true)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (syncing) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(stringResource(R.string.search_mail)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(bottom = 8.dp),
                ) {
                    val folders = listOf(
                        LogicalFolder.INBOX to (R.string.folder_inbox to Icons.Rounded.Inbox),
                        LogicalFolder.SENT to (R.string.folder_sent to Icons.Rounded.Outbox),
                        LogicalFolder.DRAFTS to (R.string.folder_drafts to Icons.Rounded.Drafts),
                        LogicalFolder.TRASH to (R.string.folder_trash to Icons.Rounded.Delete),
                    )
                    items(folders) { (folder, pair) ->
                        FilterChip(
                            selected = selectedFolder == folder,
                            onClick = { selectedFolder = folder },
                            label = { Text(stringResource(pair.first)) },
                            leadingIcon = { Icon(pair.second, null, modifier = Modifier.size(16.dp)) },
                        )
                    }
                }

                if (filtered.isEmpty() && !syncing) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            stringResource(R.string.empty_folder),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 92.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(filtered, key = { it.uid }) { msg ->
                            MailRowCard(
                                header = msg,
                                onClick = {
                                    headers = headers.map { if (it.uid == msg.uid) it.copy(seen = true) else it }
                                    openedMessage = msg.copy(seen = true)
                                },
                                onToggleStar = {
                                    val nextFlag = !msg.flagged
                                    headers = headers.map {
                                        if (it.uid == msg.uid) it.copy(flagged = nextFlag) else it
                                    }
                                    scope.launch(Dispatchers.IO) {
                                        runCatching {
                                            ImapSmtpClient.setFlagged(context, activeAccount, selectedFolder, msg.uid, nextFlag)
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddAccount) {
        AddAccountDialog(
            onDismiss = { showAddAccount = false },
            onAccountAdded = { newAcc ->
                val updated = accounts + newAcc
                accounts = updated
                MailAccountStore.saveAccounts(context, updated)
                activeAccountId = newAcc.id
                showAddAccount = false
            },
        )
    }

    if (showManageAccounts) {
        AlertDialog(
            onDismissRequest = { showManageAccounts = false },
            title = { Text(stringResource(R.string.manage_accounts)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    accounts.forEach { acc ->
                        Card(
                            onClick = {
                                activeAccountId = acc.id
                                showManageAccounts = false
                            },
                            colors = CardDefaults.cardColors(
                                containerColor = if (acc.id == activeAccount?.id)
                                    MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainer,
                            ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(acc.displayName.ifBlank { acc.email }, fontWeight = FontWeight.SemiBold)
                                    Text(acc.email, style = MaterialTheme.typography.bodySmall)
                                }
                                IconButton(onClick = {
                                    val remaining = accounts.filterNot { it.id == acc.id }
                                    accounts = remaining
                                    MailAccountStore.saveAccounts(context, remaining)
                                    if (activeAccountId == acc.id) {
                                        activeAccountId = remaining.firstOrNull()?.id
                                    }
                                    if (remaining.isEmpty()) showManageAccounts = false
                                }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.delete))
                                }
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            showManageAccounts = false
                            showAddAccount = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.add_account))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showManageAccounts = false }) { Text(stringResource(android.R.string.ok)) }
            },
        )
    }
}

@Composable
private fun MailRowCard(
    header: MailHeader,
    onClick: () -> Unit,
    onToggleStar: () -> Unit,
) {
    val senderName = remember(header.from) {
        header.from.substringBefore('<').trim().trim('"').ifBlank { header.from }
    }
    val initial = senderName.firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (!header.seen) MaterialTheme.colorScheme.surfaceContainerHigh
            else MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(
                        if (!header.seen) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.secondaryContainer,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = initial,
                    fontWeight = FontWeight.Bold,
                    color = if (!header.seen) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = senderName,
                        fontWeight = if (!header.seen) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = shortenDate(header.date),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = header.subject.ifBlank { stringResource(R.string.no_subject) },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (!header.seen) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onToggleStar) {
                Icon(
                    imageVector = if (header.flagged) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    contentDescription = null,
                    tint = if (header.flagged) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MessageReaderScreen(
    account: MailAccount,
    folder: LogicalFolder,
    header: MailHeader,
    onBack: () -> Unit,
    onReply: (MailBody) -> Unit,
    onForward: (MailBody) -> Unit,
    onToggleUnread: () -> Unit,
    onDelete: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    var body by remember { mutableStateOf<MailBody?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var blockRemoteImages by remember { mutableStateOf(true) }

    LaunchedEffect(header.uid) {
        try {
            body = withContext(Dispatchers.IO) {
                ImapSmtpClient.fetchMessageBody(context, account, folder, header.uid)
            }
        } catch (t: Throwable) {
            error = t.message ?: "Failed to load message"
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
                    }
                },
                title = {},
                actions = {
                    body?.let { loaded ->
                        IconButton(onClick = { onReply(loaded) }) {
                            Icon(Icons.AutoMirrored.Rounded.Reply, contentDescription = stringResource(R.string.reply))
                        }
                        IconButton(onClick = { onForward(loaded) }) {
                            Icon(Icons.AutoMirrored.Rounded.Forward, contentDescription = stringResource(R.string.forward))
                        }
                    }
                    IconButton(onClick = onToggleUnread) {
                        Icon(Icons.Rounded.MarkEmailUnread, contentDescription = null)
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.delete))
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
        ) {
            Text(
                text = header.subject.ifBlank { stringResource(R.string.no_subject) },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(header.from, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                    if (header.to.isNotBlank()) {
                        Text(
                            "To: ${header.to}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        header.date,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (body?.html != null) {
                Spacer(Modifier.height(8.dp))
                AssistChip(
                    onClick = { blockRemoteImages = !blockRemoteImages },
                    leadingIcon = { Icon(Icons.Rounded.Shield, null, modifier = Modifier.size(16.dp)) },
                    label = {
                        Text(
                            stringResource(
                                if (blockRemoteImages) R.string.trackers_blocked else R.string.remote_images_loaded,
                            ),
                        )
                    },
                )
            }

            Spacer(Modifier.height(10.dp))

            when {
                error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)
                body == null -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(10.dp))
                            Text(stringResource(R.string.loading_message))
                        }
                    }
                }
                body!!.html != null -> {
                    val css = if (dark) {
                        "<style>html,body{background:#121212;color:#ECECEC;font-family:sans-serif;line-height:1.5;word-wrap:break-word;}a{color:#80D8FF;}img{max-width:100%;height:auto;}</style>"
                    } else {
                        "<style>html,body{background:#FFFFFF;color:#1A1A1A;font-family:sans-serif;line-height:1.5;word-wrap:break-word;}img{max-width:100%;height:auto;}</style>"
                    }
                    val doc = "<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>$css</head><body>${body!!.html}</body></html>"
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(16.dp)),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = false
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                settings.blockNetworkLoads = blockRemoteImages
                                loadDataWithBaseURL(null, doc, "text/html", "UTF-8", null)
                            }
                        },
                        update = { wv ->
                            if (wv.settings.blockNetworkLoads != blockRemoteImages) {
                                wv.settings.blockNetworkLoads = blockRemoteImages
                                wv.loadDataWithBaseURL(null, doc, "text/html", "UTF-8", null)
                            }
                        },
                    )
                }
                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 24.dp),
                    ) {
                        Text(
                            text = body!!.plainText,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ComposeScreen(
    account: MailAccount,
    initial: ComposeDraft,
    onBack: () -> Unit,
    onSent: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var to by remember { mutableStateOf(initial.to) }
    var subject by remember { mutableStateOf(initial.subject) }
    var body by remember { mutableStateOf(initial.body) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
                    }
                },
                title = { Text(stringResource(R.string.compose), fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(
                        enabled = !sending && to.contains('@'),
                        onClick = {
                            scope.launch {
                                sending = true
                                error = null
                                try {
                                    withContext(Dispatchers.IO) {
                                        ImapSmtpClient.sendMail(context, account, to, subject, body)
                                    }
                                    onSent()
                                } catch (t: Throwable) {
                                    error = t.message ?: "Send failed"
                                } finally {
                                    sending = false
                                }
                            }
                        },
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = stringResource(R.string.send))
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (sending) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            Text(
                "From: ${account.email}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = to,
                onValueChange = { to = it },
                label = { Text(stringResource(R.string.to_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = subject,
                onValueChange = { subject = it },
                label = { Text(stringResource(R.string.subject_hint)) },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = body,
                onValueChange = { body = it },
                label = { Text(stringResource(R.string.body_hint)) },
                minLines = 10,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun AddAccountDialog(
    onDismiss: () -> Unit,
    onAccountAdded: (MailAccount) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var preset by remember { mutableStateOf(MailProviderPreset.GMAIL) }
    var systemGoogleAccounts by remember { mutableStateOf<List<String>>(emptyList()) }
    var authMethod by remember { mutableStateOf(preset.defaultAuth) }
    var userChangedAuth by remember { mutableStateOf(false) }
    var displayName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var oauthClientId by remember {
        mutableStateOf(
            if (authMethod != AuthMethod.PASSWORD && authMethod != AuthMethod.SYSTEM_GOOGLE) {
                OAuth2Manager.getSavedClientId(context, authMethod)
            } else {
                ""
            },
        )
    }
    var imapHost by remember { mutableStateOf(preset.imapHost) }
    var imapPort by remember { mutableStateOf(preset.imapPort.toString()) }
    var smtpHost by remember { mutableStateOf(preset.smtpHost) }
    var smtpPort by remember { mutableStateOf(preset.smtpPort.toString()) }
    var startTls by remember { mutableStateOf(preset.smtpStartTls) }
    var testing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingConsentEmail by remember { mutableStateOf<String?>(null) }
    var retryConsentTrigger by remember { mutableStateOf(0) }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) {
            SystemAccountAuth.listGoogleAccounts(context)
        }
        systemGoogleAccounts = loaded
        if (!userChangedAuth && preset == MailProviderPreset.GMAIL && loaded.isNotEmpty()) {
            authMethod = AuthMethod.SYSTEM_GOOGLE
            if (email.isBlank()) {
                email = loaded.first()
            }
        }
    }

    val accountPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val chosen = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME).orEmpty()
            if (chosen.isNotBlank()) {
                email = chosen
                authMethod = AuthMethod.SYSTEM_GOOGLE
                userChangedAuth = true
                error = null
                scope.launch {
                    val refreshed = withContext(Dispatchers.IO) {
                        SystemAccountAuth.listGoogleAccounts(context)
                    }
                    systemGoogleAccounts = if (refreshed.any { it.equals(chosen, ignoreCase = true) }) {
                        refreshed
                    } else {
                        refreshed + chosen
                    }
                }
            }
        }
    }

    val consentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            retryConsentTrigger++
        } else {
            pendingConsentEmail = null
            error = context.getString(R.string.google_consent_cancelled)
        }
    }

    fun connectSystemGoogle(targetEmail: String, isRetry: Boolean) {
        scope.launch {
            testing = true
            error = null
            try {
                val tokenResult = withContext(Dispatchers.IO) {
                    SystemAccountAuth.fetchGoogleTokenInteractive(context, targetEmail)
                }
                when (tokenResult) {
                    is SystemTokenResult.Success -> {
                        val acc = MailAccount(
                            displayName = displayName.trim(),
                            email = tokenResult.email,
                            imapHost = imapHost.trim(),
                            imapPort = imapPort.toIntOrNull() ?: 993,
                            smtpHost = smtpHost.trim(),
                            smtpPort = smtpPort.toIntOrNull() ?: 465,
                            smtpStartTls = startTls,
                            authMethod = AuthMethod.SYSTEM_GOOGLE,
                            accessToken = tokenResult.token,
                            tokenExpiresAt = System.currentTimeMillis() + 45 * 60_000L,
                        )
                        withContext(Dispatchers.IO) {
                            ImapSmtpClient.testConnection(context, acc)
                        }
                        pendingConsentEmail = null
                        onAccountAdded(acc)
                    }
                    is SystemTokenResult.ConsentRequired -> {
                        if (isRetry) {
                            pendingConsentEmail = null
                            error = context.getString(R.string.google_consent_required)
                        } else {
                            pendingConsentEmail = tokenResult.email
                            runCatching {
                                consentLauncher.launch(tokenResult.intent)
                            }.onFailure {
                                pendingConsentEmail = null
                                error = it.message ?: context.getString(R.string.google_consent_required)
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                pendingConsentEmail = null
                val rawMsg = t.message.orEmpty()
                val detail = listOfNotNull(rawMsg.ifBlank { null }, t.cause?.message?.ifBlank { null }).joinToString(" ")
                val isGmsScopeBlocked = detail.contains("UNREGISTERED_ON_API_CONSOLE", ignoreCase = true) ||
                    detail.contains("BadAuthentication", ignoreCase = true)
                error = if (isGmsScopeBlocked) {
                    context.getString(R.string.google_scope_blocked_hint, rawMsg.ifBlank { detail })
                } else {
                    rawMsg.ifBlank { context.getString(R.string.google_sign_in_failed) }
                }
            } finally {
                testing = false
            }
        }
    }

    LaunchedEffect(retryConsentTrigger) {
        if (retryConsentTrigger > 0) {
            val target = pendingConsentEmail ?: email
            if (target.isNotBlank()) {
                connectSystemGoogle(target, isRetry = true)
            }
        }
    }

    // Listen for OAuth2 PKCE browser callback
    LaunchedEffect(Unit) {
        OAuth2Manager.redirectEvents.collectLatest { uri ->
            val session = OAuth2Manager.pendingSession ?: return@collectLatest
            val errParam = uri.getQueryParameter("error_description") ?: uri.getQueryParameter("error")
            if (!errParam.isNullOrBlank()) {
                error = errParam
                testing = false
                OAuth2Manager.pendingSession = null
                return@collectLatest
            }
            val code = uri.getQueryParameter("code")
            val state = uri.getQueryParameter("state")
            if (code.isNullOrBlank() || state != session.state) {
                error = context.getString(R.string.oauth2_invalid_state)
                testing = false
                OAuth2Manager.pendingSession = null
                return@collectLatest
            }

            testing = true
            error = null
            try {
                val tokens = withContext(Dispatchers.IO) {
                    OAuth2Manager.exchangeCodeForTokens(session, code)
                }
                val acc = MailAccount(
                    displayName = displayName.trim(),
                    email = email.trim(),
                    imapHost = imapHost.trim(),
                    imapPort = imapPort.toIntOrNull() ?: 993,
                    smtpHost = smtpHost.trim(),
                    smtpPort = smtpPort.toIntOrNull() ?: 587,
                    smtpStartTls = startTls,
                    authMethod = session.method,
                    oauthClientId = session.clientId,
                    accessToken = tokens.accessToken,
                    refreshToken = tokens.refreshToken,
                    tokenExpiresAt = tokens.expiresAtMillis,
                )
                withContext(Dispatchers.IO) {
                    ImapSmtpClient.testConnection(null, acc)
                }
                OAuth2Manager.saveClientId(context, session.method, session.clientId)
                OAuth2Manager.pendingSession = null
                onAccountAdded(acc)
            } catch (t: Throwable) {
                error = t.message ?: context.getString(R.string.oauth2_sign_in_failed)
                OAuth2Manager.pendingSession = null
            } finally {
                testing = false
            }
        }
    }

    val supportsOAuth = preset == MailProviderPreset.OUTLOOK || preset == MailProviderPreset.GMAIL
    val providerOAuthMethod = if (preset == MailProviderPreset.OUTLOOK) {
        AuthMethod.OAUTH2_MICROSOFT
    } else {
        AuthMethod.OAUTH2_GOOGLE
    }

    AlertDialog(
        onDismissRequest = { if (!testing) onDismiss() },
        title = { Text(stringResource(R.string.add_account)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(MailProviderPreset.entries) { p ->
                        FilterChip(
                            selected = preset == p,
                            onClick = {
                                preset = p
                                userChangedAuth = true
                                authMethod = p.defaultAuth
                                if (p == MailProviderPreset.GMAIL && email.isBlank() && systemGoogleAccounts.isNotEmpty()) {
                                    email = systemGoogleAccounts.first()
                                }
                                oauthClientId = if (authMethod != AuthMethod.PASSWORD && authMethod != AuthMethod.SYSTEM_GOOGLE) {
                                    OAuth2Manager.getSavedClientId(context, authMethod)
                                } else {
                                    ""
                                }
                                if (p != MailProviderPreset.CUSTOM) {
                                    imapHost = p.imapHost
                                    imapPort = p.imapPort.toString()
                                    smtpHost = p.smtpHost
                                    smtpPort = p.smtpPort.toString()
                                    startTls = p.smtpStartTls
                                }
                            },
                            label = { Text(p.label) },
                        )
                    }
                }

                if (supportsOAuth) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (preset == MailProviderPreset.GMAIL) {
                            item {
                                FilterChip(
                                    selected = authMethod == AuthMethod.SYSTEM_GOOGLE,
                                    onClick = {
                                        authMethod = AuthMethod.SYSTEM_GOOGLE
                                        userChangedAuth = true
                                        if (email.isBlank() && systemGoogleAccounts.isNotEmpty()) {
                                            email = systemGoogleAccounts.first()
                                        }
                                    },
                                    label = { Text(stringResource(R.string.auth_system_google)) },
                                )
                            }
                        }
                        item {
                            FilterChip(
                                selected = authMethod == providerOAuthMethod,
                                onClick = {
                                    authMethod = providerOAuthMethod
                                    userChangedAuth = true
                                    oauthClientId = OAuth2Manager.getSavedClientId(context, authMethod)
                                },
                                label = { Text(stringResource(R.string.auth_oauth2)) },
                                leadingIcon = { Icon(Icons.Rounded.Key, null, modifier = Modifier.size(16.dp)) },
                            )
                        }
                        item {
                            FilterChip(
                                selected = authMethod == AuthMethod.PASSWORD,
                                onClick = {
                                    authMethod = AuthMethod.PASSWORD
                                    userChangedAuth = true
                                },
                                label = { Text(stringResource(R.string.auth_password)) },
                            )
                        }
                    }
                    if (authMethod == AuthMethod.SYSTEM_GOOGLE) {
                        if (systemGoogleAccounts.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(systemGoogleAccounts) { gAcc ->
                                    AssistChip(
                                        onClick = {
                                            email = gAcc
                                            error = null
                                        },
                                        label = { Text(gAcc) },
                                    )
                                }
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                error = null
                                val pickerIntent = AccountManager.newChooseAccountIntent(
                                    null,
                                    null,
                                    arrayOf("com.google"),
                                    null,
                                    null,
                                    null,
                                    null,
                                )
                                runCatching {
                                    accountPickerLauncher.launch(pickerIntent)
                                }.onFailure {
                                    error = it.message ?: context.getString(R.string.google_sign_in_failed)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.AccountCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.choose_google_account))
                        }
                    }
                }

                Text(
                    stringResource(
                        when (authMethod) {
                            AuthMethod.SYSTEM_GOOGLE -> R.string.system_google_hint
                            AuthMethod.PASSWORD -> R.string.provider_hint
                            AuthMethod.OAUTH2_MICROSOFT, AuthMethod.OAUTH2_GOOGLE -> R.string.oauth2_hint
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (authMethod == AuthMethod.SYSTEM_GOOGLE) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )

                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text(stringResource(R.string.display_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text(stringResource(R.string.email_address)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth(),
                )

                if (authMethod == AuthMethod.PASSWORD) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text(stringResource(R.string.password_app)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else if (authMethod != AuthMethod.SYSTEM_GOOGLE) {
                    OutlinedTextField(
                        value = oauthClientId,
                        onValueChange = { oauthClientId = it },
                        label = { Text(stringResource(R.string.oauth_client_id)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    AssistChip(
                        onClick = {
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            cm?.setPrimaryClip(ClipData.newPlainText("Redirect URI", OAuth2Manager.REDIRECT_URI))
                        },
                        leadingIcon = { Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(16.dp)) },
                        label = { Text("URI: ${OAuth2Manager.REDIRECT_URI}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }

                if (preset == MailProviderPreset.CUSTOM) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = imapHost,
                            onValueChange = { imapHost = it },
                            label = { Text(stringResource(R.string.imap_host)) },
                            singleLine = true,
                            modifier = Modifier.weight(2f),
                        )
                        OutlinedTextField(
                            value = imapPort,
                            onValueChange = { imapPort = it },
                            label = { Text(stringResource(R.string.imap_port)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = smtpHost,
                            onValueChange = { smtpHost = it },
                            label = { Text(stringResource(R.string.smtp_host)) },
                            singleLine = true,
                            modifier = Modifier.weight(2f),
                        )
                        OutlinedTextField(
                            value = smtpPort,
                            onValueChange = { smtpPort = it },
                            label = { Text(stringResource(R.string.smtp_port)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.use_starttls), style = MaterialTheme.typography.bodySmall)
                        Switch(checked = startTls, onCheckedChange = { startTls = it })
                    }
                }

                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            if (authMethod == AuthMethod.SYSTEM_GOOGLE) {
                Button(
                    enabled = !testing && email.trim().contains('@'),
                    onClick = { connectSystemGoogle(email.trim(), isRetry = false) },
                ) {
                    if (testing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text(stringResource(R.string.test_and_save))
                    }
                }
            } else if (authMethod == AuthMethod.PASSWORD) {
                Button(
                    enabled = !testing && email.contains('@') && password.isNotEmpty() && imapHost.isNotBlank(),
                    onClick = {
                        val acc = MailAccount(
                            displayName = displayName.trim(),
                            email = email.trim(),
                            password = password,
                            imapHost = imapHost.trim(),
                            imapPort = imapPort.toIntOrNull() ?: 993,
                            smtpHost = smtpHost.trim(),
                            smtpPort = smtpPort.toIntOrNull() ?: 465,
                            smtpStartTls = startTls,
                            authMethod = AuthMethod.PASSWORD,
                        )
                        scope.launch {
                            testing = true
                            error = null
                            try {
                                withContext(Dispatchers.IO) {
                                    ImapSmtpClient.testConnection(null, acc)
                                }
                                onAccountAdded(acc)
                            } catch (t: Throwable) {
                                error = t.message ?: context.getString(R.string.connection_failed)
                            } finally {
                                testing = false
                            }
                        }
                    },
                ) {
                    if (testing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text(stringResource(R.string.test_and_save))
                    }
                }
            } else {
                Button(
                    enabled = !testing && email.contains('@') && oauthClientId.isNotBlank(),
                    onClick = {
                        error = null
                        val (authUri, _) = OAuth2Manager.startPkceAuth(authMethod, oauthClientId, email)
                        OAuth2Manager.saveClientId(context, authMethod, oauthClientId)
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, authUri))
                        }.onFailure {
                            error = it.message ?: context.getString(R.string.no_browser_available)
                        }
                    },
                ) {
                    if (testing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text(stringResource(R.string.sign_in_oauth2))
                    }
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !testing, onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

private fun extractEmailAddress(fromHeader: String): String {
    val angle = Regex("<([^>]+)>").find(fromHeader)?.groupValues?.get(1)
    return (angle ?: fromHeader).trim()
}

private fun shortenDate(dateStr: String): String {
    val parts = dateStr.substringAfter(',').trim().split(' ')
    return if (parts.size >= 2) "${parts[0]} ${parts[1]}" else dateStr.take(10)
}
