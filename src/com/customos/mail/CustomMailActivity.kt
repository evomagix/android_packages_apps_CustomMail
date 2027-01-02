/*
 * SPDX-FileCopyrightText: 2026 CustomOS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.customos.mail

import android.Manifest
import android.accounts.AccountManager
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Forward
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Drafts
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MarkEmailUnread
import androidx.compose.material.icons.rounded.Outbox
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import javax.net.ssl.SSLException

class CustomMailActivity : ComponentActivity() {
    private val incomingDrafts = MutableSharedFlow<ComposeDraft>(extraBufferCapacity = 4)
    private val incomingAccountIds = MutableSharedFlow<String>(extraBufferCapacity = 4)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        MailSyncJobService.ensureNotificationChannel(this)
        MailSyncJobService.schedule(this)

        handleOAuthRedirect(intent)
        val mailtoDraft = parseMailtoIntent(intent)
        val initialAccountId = intent?.getStringExtra(MailSyncJobService.EXTRA_ACCOUNT_ID)
        setContent {
            CustomMailTheme {
                CustomMailApp(
                    initialDraft = mailtoDraft,
                    initialAccountId = initialAccountId,
                    incomingDrafts = incomingDrafts.asSharedFlow(),
                    incomingAccountIds = incomingAccountIds.asSharedFlow(),
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOAuthRedirect(intent)
        parseMailtoIntent(intent)?.let { incomingDrafts.tryEmit(it) }
        intent.getStringExtra(MailSyncJobService.EXTRA_ACCOUNT_ID)
            ?.takeIf { it.isNotBlank() }
            ?.let { incomingAccountIds.tryEmit(it) }
    }

    private fun handleOAuthRedirect(intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme == "com.customos.mail" && uri.path == "/oauth2redirect") {
            OAuth2Manager.onRedirectUri(uri)
        }
    }

    private fun parseMailtoIntent(intent: Intent?): ComposeDraft? {
        if (intent == null) return null
        val data = intent.data
        val isMailto = data?.scheme.equals("mailto", ignoreCase = true)
        val isSendTo = intent.action == Intent.ACTION_SENDTO || intent.action == Intent.ACTION_VIEW
        if (!isMailto && !isSendTo) return null
        if (!isMailto && intent.getStringArrayExtra(Intent.EXTRA_EMAIL).isNullOrEmpty()) return null

        var to = ""
        var cc = ""
        var bcc = ""
        var subject = ""
        var body = ""

        if (isMailto && data != null) {
            val ssp = data.schemeSpecificPart.orEmpty()
            to = ssp.substringBefore('?').trim()
            val rawQuery = ssp.substringAfter('?', "")
            if (rawQuery.isNotBlank()) {
                val parsed = Uri.parse("http://localhost/?$rawQuery")
                cc = parsed.getQueryParameter("cc").orEmpty()
                bcc = parsed.getQueryParameter("bcc").orEmpty()
                subject = parsed.getQueryParameter("subject").orEmpty()
                body = parsed.getQueryParameter("body").orEmpty()
            }
        }

        if (to.isBlank()) {
            to = intent.getStringArrayExtra(Intent.EXTRA_EMAIL)?.joinToString(", ").orEmpty()
        }
        if (cc.isBlank()) {
            cc = intent.getStringArrayExtra(Intent.EXTRA_CC)?.joinToString(", ").orEmpty()
        }
        if (bcc.isBlank()) {
            bcc = intent.getStringArrayExtra(Intent.EXTRA_BCC)?.joinToString(", ").orEmpty()
        }
        if (subject.isBlank()) {
            subject = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
        }
        if (body.isBlank()) {
            body = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        }
        return ComposeDraft(to = to, cc = cc, bcc = bcc, subject = subject, body = body)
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
private fun CustomMailApp(
    initialDraft: ComposeDraft?,
    initialAccountId: String?,
    incomingDrafts: SharedFlow<ComposeDraft>,
    incomingAccountIds: SharedFlow<String>,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var accounts by remember { mutableStateOf(MailAccountStore.loadAccounts(context)) }
    var activeAccountId by remember {
        mutableStateOf(
            initialAccountId?.takeIf { id -> accounts.any { it.id == id } }
                ?: accounts.firstOrNull()?.id,
        )
    }
    var selectedFolder by remember { mutableStateOf(LogicalFolder.INBOX) }
    var headers by remember { mutableStateOf<List<MailHeader>>(emptyList()) }
    var syncing by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var loadedOffset by remember { mutableStateOf(0) }
    var hasMoreMessages by remember { mutableStateOf(false) }

    var searchQuery by remember { mutableStateOf("") }
    var searchingRemote by remember { mutableStateOf(false) }
    var remoteSearchResults by remember { mutableStateOf<List<MailHeader>?>(null) }

    var openedMessage by remember { mutableStateOf<MailHeader?>(null) }
    var composeDraft by remember { mutableStateOf(initialDraft) }
    var showAddAccount by remember { mutableStateOf(false) }
    var showManageAccounts by remember { mutableStateOf(false) }

    val activeAccount = accounts.firstOrNull { it.id == activeAccountId } ?: accounts.firstOrNull()

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ -> }

    LaunchedEffect(accounts.size) {
        if (accounts.isNotEmpty()) {
            MailSyncJobService.schedule(context)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            MailSyncJobService.cancel(context)
        }
    }

    LaunchedEffect(Unit) {
        incomingDrafts.collect { draft ->
            openedMessage = null
            composeDraft = draft
        }
    }

    LaunchedEffect(Unit) {
        incomingAccountIds.collect { accId ->
            if (accounts.any { it.id == accId }) {
                activeAccountId = accId
                selectedFolder = LogicalFolder.INBOX
                openedMessage = null
                composeDraft = null
            }
        }
    }

    fun syncCurrentFolder() {
        val acc = activeAccount ?: return
        scope.launch {
            syncing = true
            try {
                val page = withContext(Dispatchers.IO) {
                    ImapSmtpClient.fetchHeadersPage(context, acc, selectedFolder, offset = 0)
                }
                // Reload accounts in case OAuth2 token was refreshed
                accounts = MailAccountStore.loadAccounts(context)
                headers = page.headers
                loadedOffset = page.nextOffset
                hasMoreMessages = page.hasMore
                MailAccountStore.saveCachedHeaders(context, acc.id, selectedFolder.name, page.headers)
                if (selectedFolder == LogicalFolder.INBOX) {
                    page.headers.maxOfOrNull { it.uid }?.let { maxUid ->
                        MailAccountStore.setLastNotifiedUid(context, acc.id, maxUid)
                    }
                }
            } catch (t: Throwable) {
                snackbar.showSnackbar(t.message ?: "Sync failed")
            } finally {
                syncing = false
            }
        }
    }

    fun loadMoreMessages() {
        val acc = activeAccount ?: return
        if (loadingMore || !hasMoreMessages) return
        scope.launch {
            loadingMore = true
            try {
                val page = withContext(Dispatchers.IO) {
                    ImapSmtpClient.fetchHeadersPage(context, acc, selectedFolder, offset = loadedOffset)
                }
                accounts = MailAccountStore.loadAccounts(context)
                val merged = (headers + page.headers).distinctBy { it.uid }.sortedByDescending { it.uid }
                headers = merged
                loadedOffset = page.nextOffset
                hasMoreMessages = page.hasMore
                MailAccountStore.saveCachedHeaders(context, acc.id, selectedFolder.name, merged)
            } catch (t: Throwable) {
                snackbar.showSnackbar(t.message ?: "Load more failed")
            } finally {
                loadingMore = false
            }
        }
    }

    fun runRemoteSearch() {
        val acc = activeAccount ?: return
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            remoteSearchResults = null
            return
        }
        scope.launch {
            searchingRemote = true
            try {
                val results = withContext(Dispatchers.IO) {
                    ImapSmtpClient.searchMessages(context, acc, selectedFolder, q)
                }
                accounts = MailAccountStore.loadAccounts(context)
                remoteSearchResults = results
            } catch (_: Throwable) {
                // Fall back to local search silently
                remoteSearchResults = null
            } finally {
                searchingRemote = false
            }
        }
    }

    LaunchedEffect(activeAccount?.id, selectedFolder) {
        val acc = activeAccount ?: return@LaunchedEffect
        remoteSearchResults = null
        loadedOffset = 0
        hasMoreMessages = false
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
                        remoteSearchResults = remoteSearchResults?.map { if (it.uid == msg.uid) it.copy(seen = false) else it }
                        openedMessage = null
                    }
                },
                onDelete = {
                    scope.launch {
                        val movedToTrash = withContext(Dispatchers.IO) {
                            runCatching {
                                ImapSmtpClient.deleteMessage(context, activeAccount, selectedFolder, msg.uid)
                            }.getOrDefault(false)
                        }
                        val remaining = headers.filterNot { it.uid == msg.uid }
                        headers = remaining
                        remoteSearchResults = remoteSearchResults?.filterNot { it.uid == msg.uid }
                        MailAccountStore.saveCachedHeaders(context, activeAccount.id, selectedFolder.name, remaining)
                        MailAccountStore.deleteCachedBody(context, activeAccount.id, selectedFolder.name, msg.uid)
                        openedMessage = null
                        snackbar.showSnackbar(
                            context.getString(
                                if (movedToTrash) R.string.moved_to_trash else R.string.deleted_permanently,
                            ),
                        )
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
                    onClick = {
                        val saved = MailAccountStore.loadLocalDraft(context, activeAccount.id)
                        if (saved != null) {
                            composeDraft = saved
                            scope.launch { snackbar.showSnackbar(context.getString(R.string.draft_restored)) }
                        } else {
                            composeDraft = ComposeDraft()
                        }
                    },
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
            val displayedHeaders = remember(headers, searchQuery, remoteSearchResults) {
                when {
                    remoteSearchResults != null -> remoteSearchResults!!
                    searchQuery.isBlank() -> headers
                    else -> headers.filter {
                        it.subject.contains(searchQuery, true) ||
                            it.from.contains(searchQuery, true) ||
                            it.to.contains(searchQuery, true)
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (syncing || searchingRemote) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { next ->
                        searchQuery = next
                        if (next.isBlank()) remoteSearchResults = null
                    },
                    placeholder = { Text(stringResource(R.string.search_mail)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    onClick = { runRemoteSearch() },
                                    enabled = !searchingRemote,
                                ) {
                                    Text(stringResource(R.string.search_server))
                                }
                                IconButton(
                                    onClick = {
                                        searchQuery = ""
                                        remoteSearchResults = null
                                    },
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.clear_search))
                                }
                            }
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { runRemoteSearch() }),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )

                remoteSearchResults?.let { serverList ->
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AssistChip(
                            onClick = { remoteSearchResults = null },
                            label = { Text(stringResource(R.string.server_search_results, serverList.size)) },
                            trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        )
                    }
                }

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

                if (displayedHeaders.isEmpty() && !syncing && !searchingRemote) {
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
                        items(displayedHeaders, key = { it.uid }) { msg ->
                            MailRowCard(
                                header = msg,
                                onClick = {
                                    headers = headers.map { if (it.uid == msg.uid) it.copy(seen = true) else it }
                                    remoteSearchResults = remoteSearchResults?.map { if (it.uid == msg.uid) it.copy(seen = true) else it }
                                    openedMessage = msg.copy(seen = true)
                                },
                                onToggleStar = {
                                    val nextFlag = !msg.flagged
                                    headers = headers.map {
                                        if (it.uid == msg.uid) it.copy(flagged = nextFlag) else it
                                    }
                                    remoteSearchResults = remoteSearchResults?.map {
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

                        if (hasMoreMessages && searchQuery.isBlank() && remoteSearchResults == null) {
                            item(key = "load_more_footer") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    OutlinedButton(
                                        onClick = { loadMoreMessages() },
                                        enabled = !loadingMore,
                                        shape = RoundedCornerShape(20.dp),
                                    ) {
                                        if (loadingMore) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                            )
                                            Spacer(Modifier.width(8.dp))
                                        }
                                        Text(stringResource(R.string.load_more))
                                    }
                                }
                            }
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
                MailSyncJobService.schedule(context)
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
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val dark = isSystemInDarkTheme()
    var body by remember { mutableStateOf<MailBody?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var blockRemoteImages by remember { mutableStateOf(true) }
    var selectedAttachment by remember { mutableStateOf<MailAttachment?>(null) }
    var pendingSaveAttachment by remember { mutableStateOf<MailAttachment?>(null) }

    val saveAttachmentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*"),
    ) { uri ->
        val att = pendingSaveAttachment
        pendingSaveAttachment = null
        if (uri != null && att != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(att.data)
                        }
                        true
                    }.getOrDefault(false)
                }
                snackbar.showSnackbar(
                    context.getString(if (ok) R.string.attachment_saved else R.string.attachment_save_failed),
                )
            }
        }
    }

    LaunchedEffect(account.id, folder, header.uid) {
        try {
            val cached = withContext(Dispatchers.IO) {
                MailAccountStore.loadCachedBody(context, account.id, folder.name, header.uid)
            }
            if (cached != null) {
                body = cached
                if (!header.seen) {
                    launch(Dispatchers.IO) {
                        runCatching { ImapSmtpClient.setSeen(context, account, folder, header.uid, true) }
                    }
                }
            } else {
                val fetched = withContext(Dispatchers.IO) {
                    ImapSmtpClient.fetchMessageBody(context, account, folder, header.uid).also {
                        MailAccountStore.saveCachedBody(context, account.id, folder.name, header.uid, it)
                    }
                }
                body = fetched
            }
        } catch (t: Throwable) {
            error = t.message ?: "Failed to load message"
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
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

            val attachments = body?.attachments.orEmpty()
            if (attachments.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(attachments) { att ->
                        AssistChip(
                            onClick = { selectedAttachment = att },
                            leadingIcon = { Icon(Icons.Rounded.AttachFile, null, modifier = Modifier.size(16.dp)) },
                            label = {
                                Text(
                                    "${att.filename} · ${formatFileSize(att.sizeBytes)}",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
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

    selectedAttachment?.let { att ->
        AlertDialog(
            onDismissRequest = { selectedAttachment = null },
            title = { Text(att.filename, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = { Text("${att.mimeType} · ${formatFileSize(att.sizeBytes)}") },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = {
                            selectedAttachment = null
                            scope.launch {
                                val shareUri = withContext(Dispatchers.IO) {
                                    runCatching {
                                        val dir = File(context.cacheDir, "attachments").apply { mkdirs() }
                                        val safeName = att.filename.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "attachment" }
                                        val file = File(dir, safeName)
                                        file.writeBytes(att.data)
                                        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                    }.getOrNull()
                                }
                                if (shareUri != null) {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = att.mimeType.ifBlank { "*/*" }
                                        putExtra(Intent.EXTRA_STREAM, shareUri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    runCatching {
                                        context.startActivity(Intent.createChooser(shareIntent, att.filename))
                                    }.onFailure {
                                        snackbar.showSnackbar(context.getString(R.string.attachment_save_failed))
                                    }
                                } else {
                                    snackbar.showSnackbar(context.getString(R.string.attachment_save_failed))
                                }
                            }
                        },
                    ) {
                        Icon(Icons.Rounded.Share, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.share))
                    }
                    Button(
                        onClick = {
                            pendingSaveAttachment = att
                            selectedAttachment = null
                            saveAttachmentLauncher.launch(att.filename)
                        },
                    ) {
                        Icon(Icons.Rounded.Download, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.save))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { selectedAttachment = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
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
    var to by remember(initial) { mutableStateOf(initial.to) }
    var cc by remember(initial) { mutableStateOf(initial.cc) }
    var bcc by remember(initial) { mutableStateOf(initial.bcc) }
    var showCcBcc by remember(initial) { mutableStateOf(initial.cc.isNotBlank() || initial.bcc.isNotBlank()) }
    var subject by remember(initial) { mutableStateOf(initial.subject) }
    var body by remember(initial) { mutableStateOf(initial.body) }
    var attachments by remember { mutableStateOf<List<MailAttachment>>(emptyList()) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val maxAttachmentBytes = 15 * 1024 * 1024

    // Auto-save local draft (debounced)
    LaunchedEffect(to, cc, bcc, subject, body) {
        delay(400)
        val draft = ComposeDraft(to = to, cc = cc, bcc = bcc, subject = subject, body = body)
        withContext(Dispatchers.IO) {
            MailAccountStore.saveLocalDraft(context, account.id, draft)
        }
    }

    val attachLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            error = null
            val (loaded, sizeError) = withContext(Dispatchers.IO) {
                val list = mutableListOf<MailAttachment>()
                var tooLarge = false
                for (uri in uris) {
                    val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
                    var name = "attachment"
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0) {
                                name = c.getString(idx).orEmpty().ifBlank { name }
                            }
                        }
                    }
                    val bytes = runCatching {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    }.getOrNull() ?: continue
                    if (bytes.size > maxAttachmentBytes) {
                        tooLarge = true
                        continue
                    }
                    list.add(MailAttachment(filename = name, mimeType = mime, data = bytes))
                }
                list to tooLarge
            }
            if (sizeError) {
                error = context.getString(R.string.attachment_too_large)
            }
            if (loaded.isNotEmpty()) {
                attachments = attachments + loaded
            }
        }
    }

    val canSend = !sending && (to.contains('@') || cc.contains('@') || bcc.contains('@'))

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
                        enabled = !sending,
                        onClick = { attachLauncher.launch(arrayOf("*/*")) },
                    ) {
                        Icon(Icons.Rounded.AttachFile, contentDescription = stringResource(R.string.attach_file))
                    }
                    IconButton(
                        enabled = !sending,
                        onClick = {
                            MailAccountStore.clearLocalDraft(context, account.id)
                            onBack()
                        },
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.discard_draft))
                    }
                    IconButton(
                        enabled = canSend,
                        onClick = {
                            scope.launch {
                                sending = true
                                error = null
                                try {
                                    withContext(Dispatchers.IO) {
                                        ImapSmtpClient.sendMail(
                                            context = context,
                                            account = account,
                                            to = to,
                                            subject = subject,
                                            bodyText = body,
                                            cc = cc,
                                            bcc = bcc,
                                            attachments = attachments,
                                        )
                                        MailAccountStore.clearLocalDraft(context, account.id)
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "From: ${account.email}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                TextButton(onClick = { showCcBcc = !showCcBcc }) {
                    Text(stringResource(R.string.show_cc_bcc))
                    Icon(
                        if (showCcBcc) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            OutlinedTextField(
                value = to,
                onValueChange = { to = it },
                label = { Text(stringResource(R.string.to_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            if (showCcBcc) {
                OutlinedTextField(
                    value = cc,
                    onValueChange = { cc = it },
                    label = { Text(stringResource(R.string.cc_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = bcc,
                    onValueChange = { bcc = it },
                    label = { Text(stringResource(R.string.bcc_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OutlinedTextField(
                value = subject,
                onValueChange = { subject = it },
                label = { Text(stringResource(R.string.subject_hint)) },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            if (attachments.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(attachments) { att ->
                        InputChip(
                            selected = false,
                            onClick = { attachments = attachments - att },
                            leadingIcon = { Icon(Icons.Rounded.AttachFile, null, modifier = Modifier.size(16.dp)) },
                            label = {
                                Text(
                                    "${att.filename} · ${formatFileSize(att.sizeBytes)}",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            trailingIcon = { Icon(Icons.Rounded.Close, null, modifier = Modifier.size(16.dp)) },
                        )
                    }
                }
            }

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
    val lifecycleOwner = remember(context) { context.findLifecycleOwner() }

    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var displayName by remember { mutableStateOf("") }
    var authMethod by remember { mutableStateOf(AuthMethod.PASSWORD) }
    var oauthClientId by remember { mutableStateOf("") }

    var imapHost by remember { mutableStateOf("") }
    var imapPort by remember { mutableStateOf("993") }
    var smtpHost by remember { mutableStateOf("") }
    var smtpPort by remember { mutableStateOf("465") }
    var startTls by remember { mutableStateOf(false) }

    var resolvedConfig by remember { mutableStateOf<ResolvedMailConfig?>(null) }
    var detectingConfig by remember { mutableStateOf(false) }
    var detectionFailed by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    var userToggledAdvanced by remember { mutableStateOf(false) }

    var deviceEmails by remember { mutableStateOf<List<String>>(emptyList()) }
    var openedAppPasswordPage by remember { mutableStateOf(false) }
    var lastAutoPasted by remember { mutableStateOf<String?>(null) }
    var pasteHint by remember { mutableStateOf<String?>(null) }
    var resumeTick by remember { mutableStateOf(0) }

    var testing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingConsentEmail by remember { mutableStateOf<String?>(null) }
    var retryConsentTrigger by remember { mutableStateOf(0) }

    fun loadDeviceEmails(): List<String> {
        return runCatching {
            AccountManager.get(context).accounts
                .map { it.name.trim() }
                .filter { it.contains('@') }
                .distinct()
        }.getOrDefault(emptyList())
    }

    val accountPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val chosen = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME).orEmpty().trim()
            if (chosen.isNotBlank()) {
                email = chosen
                error = null
                if (deviceEmails.none { it.equals(chosen, ignoreCase = true) }) {
                    deviceEmails = deviceEmails + chosen
                }
            }
        }
    }

    fun launchPhoneEmailPicker() {
        error = null
        val loaded = loadDeviceEmails()
        if (loaded.isNotEmpty()) {
            deviceEmails = loaded
        }
        val pickerIntent = AccountManager.newChooseAccountIntent(
            null,
            null,
            null,
            null,
            null,
            null,
            null,
        )
        runCatching {
            accountPickerLauncher.launch(pickerIntent)
        }.onFailure {
            val fallback = loaded.firstOrNull()
            if (fallback != null) {
                email = fallback
            } else {
                error = context.getString(R.string.no_phone_email_found)
            }
        }
    }

    val getAccountsPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        launchPhoneEmailPicker()
    }

    // Silently populate device email chips if GET_ACCOUNTS is already granted
    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.GET_ACCOUNTS) == PackageManager.PERMISSION_GRANTED) {
            deviceEmails = withContext(Dispatchers.IO) { loadDeviceEmails() }
        }
    }

    // Debounced auto-detection of IMAP/SMTP settings via presets + Mozilla ISPDB
    LaunchedEffect(email) {
        val trimmed = email.trim()
        val domain = AutoConfigResolver.extractDomain(trimmed)
        if (domain == null) {
            resolvedConfig = null
            detectingConfig = false
            detectionFailed = false
            return@LaunchedEffect
        }
        delay(400)
        detectingConfig = true
        detectionFailed = false
        val found = withContext(Dispatchers.IO) {
            AutoConfigResolver.resolve(trimmed)
        }
        detectingConfig = false
        if (found != null) {
            resolvedConfig = found
            imapHost = found.imapHost
            imapPort = found.imapPort.toString()
            smtpHost = found.smtpHost
            smtpPort = found.smtpPort.toString()
            startTls = found.smtpStartTls
            detectionFailed = false
            if (!userToggledAdvanced) {
                showAdvanced = false
            }
        } else {
            resolvedConfig = null
            detectionFailed = true
            showAdvanced = true
        }
    }

    // Auto-detect 16-char App Password from clipboard when returning from browser
    DisposableEffect(lifecycleOwner) {
        if (lifecycleOwner == null) return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(resumeTick) {
        if (resumeTick <= 0) return@LaunchedEffect
        if (authMethod != AuthMethod.PASSWORD || resolvedConfig?.requiresAppPassword != true) return@LaunchedEffect
        delay(220)
        val cm = context.getSystemService(ClipboardManager::class.java)
        val clipText = runCatching {
            cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        }.getOrNull()
        val extracted = AutoConfigResolver.extractAppPasswordFromClipboard(clipText)
        if (extracted != null && extracted != lastAutoPasted && (openedAppPasswordPage || password.isBlank())) {
            password = extracted
            lastAutoPasted = extracted
            openedAppPasswordPage = false
            pasteHint = context.getString(R.string.app_password_auto_pasted)
            error = null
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
                            imapHost = imapHost.trim().ifBlank { "imap.gmail.com" },
                            imapPort = imapPort.toIntOrNull() ?: 993,
                            smtpHost = smtpHost.trim().ifBlank { "smtp.gmail.com" },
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

    val domain = remember(email) { AutoConfigResolver.extractDomain(email) }
    val isMicrosoftDomain = remember(domain) {
        domain != null && (
            domain == "outlook.com" || domain.startsWith("outlook.") ||
                domain == "hotmail.com" || domain.startsWith("hotmail.") ||
                domain == "live.com" || domain.startsWith("live.") ||
                domain == "msn.com"
            )
    }
    val isGoogleDomain = remember(domain) {
        domain == "gmail.com" || domain == "googlemail.com"
    }
    val providerOAuthMethod = if (isMicrosoftDomain) AuthMethod.OAUTH2_MICROSOFT else AuthMethod.OAUTH2_GOOGLE

    AlertDialog(
        onDismissRequest = { if (!testing) onDismiss() },
        title = { Text(stringResource(R.string.add_account)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Step 1: Email address + 1-tap phone account picker
                OutlinedTextField(
                    value = email,
                    onValueChange = {
                        email = it
                        error = null
                    },
                    label = { Text(stringResource(R.string.email_address)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next,
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AssistChip(
                        onClick = {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.GET_ACCOUNTS,
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                launchPhoneEmailPicker()
                            } else {
                                getAccountsPermLauncher.launch(Manifest.permission.GET_ACCOUNTS)
                            }
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.AccountCircle,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        label = { Text(stringResource(R.string.use_phone_email)) },
                    )
                }

                if (deviceEmails.isNotEmpty() && email.isBlank()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(deviceEmails) { accEmail ->
                            AssistChip(
                                onClick = {
                                    email = accEmail
                                    error = null
                                },
                                label = { Text(accEmail, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            )
                        }
                    }
                }

                // Auto-detection status pill
                when {
                    detectingConfig -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                )
                                Text(
                                    stringResource(R.string.autoconfig_detecting),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    resolvedConfig != null -> {
                        val cfg = resolvedConfig!!
                        val statusText = when (cfg.source) {
                            AutoConfigSource.PRESET -> stringResource(R.string.autoconfig_detected_preset, cfg.displayName)
                            AutoConfigSource.ISPDB -> stringResource(R.string.autoconfig_detected_ispdb)
                            AutoConfigSource.DOMAIN_AUTOCONFIG -> stringResource(R.string.autoconfig_detected_domain, cfg.displayName)
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    statusText,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                    detectionFailed -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    stringResource(R.string.autoconfig_not_found),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }
                }

                // Guided 1-tap App Password helper card
                val cfg = resolvedConfig
                if (authMethod == AuthMethod.PASSWORD && cfg?.requiresAppPassword == true) {
                    val isSpanish = Locale.getDefault().language.equals("es", ignoreCase = true)
                    val localizedHint = (if (isSpanish) cfg.hintEs else cfg.hintEn)
                        ?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.app_password_default_hint)

                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.Key,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    stringResource(R.string.app_password_card_title, cfg.displayName),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                            Text(
                                localizedHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            val url = cfg.appPasswordUrl
                            if (!url.isNullOrBlank()) {
                                FilledTonalButton(
                                    onClick = {
                                        openedAppPasswordPage = true
                                        error = null
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                        }.onFailure {
                                            error = context.getString(R.string.no_browser_available)
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.open_app_password_page))
                                }
                            }
                        }
                    }
                }

                // Credentials input (Password vs OAuth2 vs System Google)
                when (authMethod) {
                    AuthMethod.PASSWORD -> {
                        OutlinedTextField(
                            value = password,
                            onValueChange = {
                                password = it
                                pasteHint = null
                                error = null
                            },
                            label = { Text(stringResource(R.string.password_app)) },
                            singleLine = true,
                            visualTransformation = if (passwordVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(
                                        imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = stringResource(
                                            if (passwordVisible) R.string.hide_password else R.string.show_password,
                                        ),
                                    )
                                }
                            },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AssistChip(
                                onClick = {
                                    val cm = context.getSystemService(ClipboardManager::class.java)
                                    val raw = runCatching {
                                        cm?.primaryClip?.takeIf { it.itemCount > 0 }
                                            ?.getItemAt(0)?.coerceToText(context)?.toString()
                                    }.getOrNull()
                                    if (raw.isNullOrBlank()) {
                                        pasteHint = context.getString(R.string.clipboard_empty)
                                    } else {
                                        val cleaned = if (resolvedConfig?.requiresAppPassword == true) {
                                            raw.trim().replace(" ", "")
                                        } else {
                                            raw.trim()
                                        }
                                        password = cleaned
                                        lastAutoPasted = cleaned
                                        pasteHint = context.getString(R.string.app_password_pasted)
                                        error = null
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.ContentPaste,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                label = { Text(stringResource(R.string.paste_from_clipboard)) },
                            )
                        }

                        pasteHint?.let { hint ->
                            Text(
                                hint,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    AuthMethod.SYSTEM_GOOGLE -> {
                        Text(
                            stringResource(R.string.system_google_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    AuthMethod.OAUTH2_GOOGLE, AuthMethod.OAUTH2_MICROSOFT -> {
                        Text(
                            stringResource(R.string.oauth2_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = oauthClientId,
                            onValueChange = { oauthClientId = it },
                            label = { Text(stringResource(R.string.oauth_client_id)) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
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
                }

                // Collapsible Advanced section (IMAP/SMTP + Display Name + OAuth2)
                TextButton(
                    onClick = {
                        showAdvanced = !showAdvanced
                        userToggledAdvanced = true
                    },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(R.string.advanced_settings_toggle),
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }

                if (showAdvanced) {
                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { displayName = it },
                        label = { Text(stringResource(R.string.display_name)) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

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

                    Text(
                        stringResource(R.string.auth_method_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            FilterChip(
                                selected = authMethod == AuthMethod.PASSWORD,
                                onClick = {
                                    authMethod = AuthMethod.PASSWORD
                                    error = null
                                },
                                label = { Text(stringResource(R.string.auth_password)) },
                            )
                        }
                        item {
                            FilterChip(
                                selected = authMethod == AuthMethod.OAUTH2_GOOGLE || authMethod == AuthMethod.OAUTH2_MICROSOFT,
                                onClick = {
                                    authMethod = providerOAuthMethod
                                    oauthClientId = OAuth2Manager.getSavedClientId(context, providerOAuthMethod)
                                    error = null
                                },
                                label = { Text(stringResource(R.string.auth_oauth2)) },
                                leadingIcon = { Icon(Icons.Rounded.Key, null, modifier = Modifier.size(16.dp)) },
                            )
                        }
                        if (isGoogleDomain || authMethod == AuthMethod.SYSTEM_GOOGLE) {
                            item {
                                FilterChip(
                                    selected = authMethod == AuthMethod.SYSTEM_GOOGLE,
                                    onClick = {
                                        authMethod = AuthMethod.SYSTEM_GOOGLE
                                        error = null
                                    },
                                    label = { Text(stringResource(R.string.auth_system_google)) },
                                )
                            }
                        }
                    }
                }

                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            when (authMethod) {
                AuthMethod.SYSTEM_GOOGLE -> {
                    Button(
                        enabled = !testing && email.trim().contains('@'),
                        onClick = { connectSystemGoogle(email.trim(), isRetry = false) },
                    ) {
                        if (testing) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Text(stringResource(R.string.connect_and_save))
                        }
                    }
                }
                AuthMethod.PASSWORD -> {
                    Button(
                        enabled = !testing && email.trim().contains('@') && password.isNotEmpty() && imapHost.isNotBlank(),
                        onClick = {
                            val cleanPassword = if (resolvedConfig?.requiresAppPassword == true) {
                                password.trim().replace(" ", "")
                            } else {
                                password
                            }
                            val acc = MailAccount(
                                displayName = displayName.trim(),
                                email = email.trim(),
                                password = cleanPassword,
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
                                    error = translateConnectionError(
                                        context = context,
                                        throwable = t,
                                        resolvedConfig = resolvedConfig,
                                        imapHost = imapHost.trim(),
                                    )
                                } finally {
                                    testing = false
                                }
                            }
                        },
                    ) {
                        if (testing) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Text(stringResource(R.string.connect_and_save))
                        }
                    }
                }
                AuthMethod.OAUTH2_GOOGLE, AuthMethod.OAUTH2_MICROSOFT -> {
                    Button(
                        enabled = !testing && email.trim().contains('@') && oauthClientId.isNotBlank(),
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
            }
        },
        dismissButton = {
            TextButton(enabled = !testing, onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

private fun Context.findLifecycleOwner(): LifecycleOwner? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is LifecycleOwner) return ctx
        ctx = ctx.baseContext
    }
    return ctx as? LifecycleOwner
}

private fun translateConnectionError(
    context: Context,
    throwable: Throwable,
    resolvedConfig: ResolvedMailConfig?,
    imapHost: String,
): String {
    val raw = listOfNotNull(throwable.message, throwable.cause?.message).joinToString(" ")
    val isAuthFailure = raw.contains("AUTHENTICATIONFAILED", ignoreCase = true) ||
        raw.contains("Invalid credentials", ignoreCase = true) ||
        raw.contains("Application-specific password", ignoreCase = true) ||
        raw.contains("IMAP auth failed", ignoreCase = true) ||
        raw.contains("LOGIN failed", ignoreCase = true) ||
        raw.contains("WebLoginRequired", ignoreCase = true) ||
        raw.contains("AUTHORIZATIONFAILED", ignoreCase = true)

    return when {
        isAuthFailure -> {
            if (resolvedConfig?.requiresAppPassword == true) {
                context.getString(R.string.error_app_password_required, resolvedConfig.displayName)
            } else {
                context.getString(R.string.error_auth_failed)
            }
        }
        throwable is UnknownHostException || throwable.cause is UnknownHostException -> {
            context.getString(R.string.error_host_unreachable, imapHost.ifBlank { "IMAP" })
        }
        throwable is SocketTimeoutException || throwable is ConnectException ||
            throwable.cause is SocketTimeoutException || throwable.cause is ConnectException -> {
            context.getString(R.string.error_connection_timeout)
        }
        throwable is SSLException || throwable.cause is SSLException -> {
            context.getString(R.string.error_ssl_failed)
        }
        else -> raw.ifBlank { context.getString(R.string.connection_failed) }
    }
}

private fun extractEmailAddress(fromHeader: String): String {
    val angle = Regex("<([^>]+)>").find(fromHeader)?.groupValues?.get(1)
    return (angle ?: fromHeader).trim()
}

private fun shortenDate(dateStr: String): String {
    val parts = dateStr.substringAfter(',').trim().split(' ')
    return if (parts.size >= 2) "${parts[0]} ${parts[1]}" else dateStr.take(10)
}

private fun formatFileSize(bytes: Int): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}
