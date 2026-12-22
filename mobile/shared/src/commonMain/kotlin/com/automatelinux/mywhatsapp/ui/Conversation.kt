package com.automatelinux.mywhatsapp.ui

import com.automatelinux.mywhatsapp.ChatCleared
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Pause
import com.automatelinux.mywhatsapp.VoicePlayer
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.automatelinux.mywhatsapp.data.Chat
import com.automatelinux.mywhatsapp.data.Message
import com.automatelinux.mywhatsapp.data.clock
import com.automatelinux.mywhatsapp.data.dayLabel
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.ui.draw.shadow
import com.automatelinux.mywhatsapp.data.displayFilename
import com.automatelinux.mywhatsapp.data.localTime
import com.automatelinux.mywhatsapp.decodeImage
import com.automatelinux.mywhatsapp.ui.theme.Wa
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock

@Composable
fun ConversationScreen(chat: Chat, initialFilter: String?, onBack: () -> Unit, open: (Screen) -> Unit) {
    val c = Wa.colors
    // A voice message stops when its chat is left, as in WhatsApp (not when its bubble scrolls away).
    DisposableEffect(chat.jid) { onDispose { VoicePlayer.stop() } }
    val api = LocalApi.current
    val scope = rememberCoroutineScope()
    val messages = remember { mutableStateListOf<Message>() } // newest first
    var hasMore by remember { mutableStateOf(true) }
    var loadingOlder by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var hint by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf("") }
    // Server-kept, so the chat opens on the filter last chosen on any device.
    var filter by remember { mutableStateOf(initialFilter ?: chat.filter) }
    var savedFilter by remember { mutableStateOf(chat.filter) }
    LaunchedEffect(filter) {
        if (filter == savedFilter) return@LaunchedEffect
        try { api.setFilter(chat.jid, filter); savedFilter = filter } catch (e: Exception) { hint = "Filter not saved: ${e.message}" }
    }
    var sheetFor by remember { mutableStateOf<Message?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var counts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var loaded by remember { mutableStateOf(false) }
    // Cleared up to here (server-kept); older messages are hidden, not deleted. Bump [reload] to refetch.
    var clearedAt by remember { mutableStateOf(chat.clearedAt) }
    var reload by remember { mutableStateOf(0) }
    val markSeen: suspend (String) -> Unit = { ts ->
        try { api.markSeen(chat.jid, ts) } catch (_: Exception) { /* only a badge is left; the next page shown marks past it */ }
    }
    // A fresh list per filter: each filter opens at its newest message.
    val list = remember(chat.jid, filter) { LazyListState() }

    // Newest page, then poll for what arrives while the chat is open.
    LaunchedEffect(chat.jid, filter, reload) {
        loaded = false
        messages.clear()
        try {
            val page = api.messages(chat.jid, filter)
            messages.addAll(page.messages); hasMore = page.hasMore; error = null; clearedAt = page.clearedAt
            if (filter == "all" || reload > 0) page.counts?.let { counts = it }
            // Counts come with every first page; keep the All-view ones when opening filtered.
            if (counts.isEmpty()) page.counts?.let { counts = it }
            // Under a filter too: the list's unread count is of that filter's messages, so what's shown is what's seen.
            page.messages.firstOrNull()?.let { markSeen(it.ts) }
        } catch (e: Exception) { error = e.message }
        loaded = true
        while (true) {
            delay(4000)
            try {
                // An empty chat polls too (from its cutoff), or a restored history and new posts would never show.
                val newest = messages.firstOrNull { !it.pending && !it.failed }?.ts ?: clearedAt
                val page = api.messages(chat.jid, filter, after = newest)
                // Cleared, or its history restored, on another device: start over from the server's cutoff.
                if (page.clearedAt != clearedAt) { reload++; break }
                val fresh = page.messages
                if (fresh.isNotEmpty()) {
                    // The bridge's echo replaces our optimistic copy of the same text.
                    fresh.forEach { f -> messages.removeAll { it.pending && it.text == f.text } }
                    messages.addAll(0, fresh.filter { f -> messages.none { it.id == f.id } })
                    fresh.maxByOrNull { it.ts }?.let { markSeen(it.ts) }
                    if (list.firstVisibleItemIndex <= 2) list.animateScrollToItem(0)
                }
            } catch (_: Exception) { /* next tick retries; the first-load error is the visible one */ }
        }
    }

    val nearTop by remember { derivedStateOf {
        val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
        last >= list.layoutInfo.totalItemsCount - 5
    } }
    LaunchedEffect(nearTop, hasMore, messages.size) {
        if (!nearTop || !hasMore || loadingOlder || messages.isEmpty()) return@LaunchedEffect
        loadingOlder = true
        try {
            val oldest = messages.last { !it.pending && !it.failed }.ts
            val page = api.messages(chat.jid, filter, before = oldest)
            messages.addAll(page.messages.filter { p -> messages.none { it.id == p.id } }); hasMore = page.hasMore
        } catch (e: Exception) { hint = "Couldn't load older messages: ${e.message}" }
        loadingOlder = false
    }
    LaunchedEffect(hint) { if (hint != null) { delay(2500); hint = null } }

    fun send() {
        val text = draft.trim()
        if (text.isEmpty()) return
        draft = ""
        val local = Message(
            id = "local-" + Clock.System.now().toEpochMilliseconds(), text = text,
            ts = Clock.System.now().toString(), fromMe = true, sender = "", mediaType = "",
            filename = "", downloadable = false, pending = true,
        )
        messages.add(0, local)
        scope.launch {
            list.animateScrollToItem(0)
            try { api.send(chat.jid, text) } catch (e: Exception) {
                val i = messages.indexOfFirst { it.id == local.id }
                if (i >= 0) messages[i] = local.copy(pending = false, failed = true)
                hint = "Not sent: ${e.message}"
            }
        }
    }

    // Clear up to the newest message on screen, so one that arrives meanwhile stays. Under a filter the
    // screen doesn't show everything, so it clears up to the newest stored message instead.
    fun clearChat() {
        val upTo = if (filter == "all") messages.firstOrNull { !it.pending && !it.failed }?.ts else null
        scope.launch {
            try { val at = api.clear(chat.jid, upTo); ChatCleared.onCleared?.invoke(chat.jid, at); reload++; hint = "Chat cleared · ⋮ → Show history brings it back" }
            catch (e: Exception) { hint = "Couldn't clear: ${e.message}" }
        }
    }

    fun showHistory() {
        scope.launch {
            try { api.restoreHistory(chat.jid); reload++; hint = "History restored" }
            catch (e: Exception) { hint = "Couldn't restore history: ${e.message}" }
        }
    }

    // Settings replace the chat on screen; the chat's state (messages, scroll) is remembered above and survives.
    if (showSettings) {
        com.automatelinux.mywhatsapp.PlatformBackHandler(true) { showSettings = false }
        GroupSettings(chat, filter, counts, onFilter = { filter = it; showSettings = false }, onBack = { showSettings = false })
        return
    }
    Column(Modifier.fillMaxSize().background(c.chatBg).imePadding()) {
        val who = if (chat.merged) chat.sources.joinToString(" · ") { it.name } else members(messages)
        // The filter is chosen in Group settings, not on screen — the subtitle is where it shows it's on.
        ConversationTopBar(
            chat,
            if (filter == "all") who else "${filterLabel(filter)} only · $who",
            onBack, open, onSettings = { showSettings = true },
            cleared = clearedAt != null, onClear = ::clearChat, onShowHistory = ::showHistory,
        )
        val rows = remember(messages.toList()) { buildRows(messages) }
        // WhatsApp's floating date: the day of the post at the top, shown while you scroll, gone a moment after.
        val topDate by remember(rows) { derivedStateOf {
            list.layoutInfo.visibleItemsInfo.maxByOrNull { it.index }?.index?.let { rows.getOrNull(it)?.date }
        } }
        var showDate by remember { mutableStateOf(false) }
        LaunchedEffect(list.isScrollInProgress) {
            if (list.isScrollInProgress) showDate = true else { delay(1200); showDate = false }
        }
        Box(Modifier.weight(1f)) {
            when {
                error != null && messages.isEmpty() -> EmptyState(
                    Icons.Filled.ErrorOutline, "Can't load messages", error ?: "", Modifier.align(Alignment.Center),
                )
                !loaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = c.brand)
                }
                messages.isEmpty() && clearedAt != null -> ClearedEmpty(clearedAt!!, ::showHistory, Modifier.align(Alignment.Center))
                messages.isEmpty() -> EmptyState(
                    Icons.Outlined.FilterAlt, "Nothing matches",
                    "No ${filterLabel(filter).lowercase()} messages in this chat.", Modifier.align(Alignment.Center),
                )
                else -> LazyColumn(
                    state = list, reverseLayout = true, modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp),
                ) {
                    rows.forEach { r ->
                        when (r) {
                            is Row.Msg -> item(key = r.key) {
                                Bubble(chat, r.m, r.firstOfRun, showKind = filter == "all") { sheetFor = r.m }
                            }
                            is Row.Day -> item(key = r.key) { DateChip(dayLabel(r.date)) }
                        }
                    }
                    if (loadingOlder) item(key = "older") {
                        Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = c.brand, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                        }
                    }
                    if (!hasMore) item(key = "notice") {
                        clearedAt?.let { ClearedNotice(it, ::showHistory) } ?: EncryptionNotice()
                    }
                }
            }
            // Fully qualified: inside a Column, a bare call resolves to the ColumnScope overload.
            androidx.compose.animation.AnimatedVisibility(
                visible = showDate && topDate != null,
                enter = fadeIn(tween(150)), exit = fadeOut(tween(400)),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp),
            ) {
                topDate?.let { d ->
                    Text(
                        dayLabel(d), color = c.dateChipText, fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.shadow(1.dp, RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp))
                            .background(c.dateChip).padding(horizontal = 10.dp, vertical = 5.dp).testTag("floating-date"),
                    )
                }
            }
            hint?.let {
                Text(
                    it, color = Color.White, fontSize = 14.sp,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp)
                        .clip(RoundedCornerShape(8.dp)).background(Color(0xE6323739))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }
        if (chat.canSend) InputBar(
            draft, { draft = it }, onSend = ::send,
            onUnavailable = { what -> hint = "$what isn't available yet — text only for now" },
        ) else if (chat.helper) ReplyHelper(chat) { hint = it } // Chats side: drafts, sent from real WhatsApp
        else Spacer(Modifier.navigationBarsPadding()) // read-only: the chat runs to the bottom edge
    }
    sheetFor?.let { m -> SenderSheet(chat, m, onDismiss = { sheetFor = null }, onResult = { hint = it }) }

}

@Composable
private fun ConversationTopBar(
    chat: Chat, subtitle: String, onBack: () -> Unit, open: (Screen) -> Unit, onSettings: () -> Unit,
    cleared: Boolean, onClear: () -> Unit, onShowHistory: () -> Unit,
) {
    val c = Wa.colors
    Row(
        Modifier.fillMaxWidth().background(c.background).statusBarsPadding().height(64.dp).padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onBack).testTag("back")
                .padding(start = 6.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = c.iconTint)
            Spacer(Modifier.width(2.dp))
            ChatAvatar(chat, 40.dp)
        }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(chat.name, color = c.text, fontSize = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = c.textSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // A merged chat is no one group: no calls to place, and its name needs the room.
        if (!chat.merged) {
            BarIcon(Icons.Outlined.Videocam, "Video call", "video-call") { open(Screen.Empty("Video call", "call")) }
            BarIcon(Icons.Filled.Call, "Voice call", "voice-call") { open(Screen.Empty("Voice call", "call")) }
        }
        // Group settings is the consolidator's message filters: not on the Chats side.
        val items = (if (chat.section == "chats") emptyList() else listOf("Group settings")) + listOf("Media, links and docs", "Search", "Mute notifications", "Wallpaper", "Clear chat") +
            (if (cleared) listOf("Show history") else emptyList())
        OverflowMenu(items, "overflow-chat") {
            when (it) {
                "Group settings" -> onSettings()
                "Clear chat" -> onClear()
                "Show history" -> onShowHistory()
                else -> open(Screen.Empty(it, slug(it)))
            }
        }
    }
}

internal val messageFilters = listOf("all", "wanted", "available", "media", "links")

internal fun filterLabel(f: String) = when (f) {
    "wanted" -> "Wanted"
    "available" -> "Available"
    "media" -> "Media"
    "links" -> "Links"
    else -> "All"
}

/** Who has spoken in what's loaded — WhatsApp's "Avi, Barak, You" subtitle, from the messages themselves. */
private fun members(messages: List<Message>): String {
    val names = messages.mapNotNull { it.senderName }.filter { it != "You" && it != "Unknown" }
        .map { it.removePrefix("~ ") }.distinct().take(6)
    return if (names.isEmpty()) "You" else (names + "You").joinToString(", ")
}

/** One line of the conversation list, newest first (the list is reverse-laid). */
private sealed interface Row {
    val key: String
    val date: kotlinx.datetime.LocalDate
    class Msg(val m: Message, val firstOfRun: Boolean, override val date: kotlinx.datetime.LocalDate) : Row {
        override val key = "${m.chatJid}/${m.id}"
    }
    class Day(override val date: kotlinx.datetime.LocalDate, after: String) : Row {
        override val key = "day-$date-$after"
    }
}

private fun buildRows(messages: List<Message>): List<Row> {
    val rows = ArrayList<Row>(messages.size + 32)
    for (i in messages.indices) {
        val m = messages[i]
        val older = messages.getOrNull(i + 1)
        val day = localTime(m.ts).date
        val olderDay = older?.let { localTime(it.ts).date }
        val firstOfRun = older == null || older.fromMe != m.fromMe || older.sender != m.sender || olderDay != day
        rows.add(Row.Msg(m, firstOfRun, day))
        if (olderDay != day) rows.add(Row.Day(day, m.id))
    }
    return rows
}

@Composable
private fun DateChip(label: String) {
    val c = Wa.colors
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        Text(
            label, color = c.dateChipText, fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(c.dateChip).padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

/** At the top of a cleared chat, where the history would begin: says it was cleared, and brings it back. */
@Composable
private fun ClearedNotice(clearedAt: String, onShowHistory: () -> Unit) {
    val c = Wa.colors
    Box(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
        Text(
            buildAnnotatedString {
                append("You cleared this chat up to ${dayLabel(localTime(clearedAt).date)}, ${clock(clearedAt)}. ")
                withStyle(SpanStyle(color = c.brand, fontWeight = FontWeight.Medium)) { append("Show history") }
            },
            color = c.noticeText, fontSize = 12.5.sp, textAlign = TextAlign.Center, lineHeight = 17.sp,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(c.notice).clickable(onClick = onShowHistory)
                .testTag("show-history").padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun ClearedEmpty(clearedAt: String, onShowHistory: () -> Unit, modifier: Modifier) {
    val c = Wa.colors
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        EmptyState(
            Icons.Filled.DoneAll, "All caught up",
            "You cleared this chat up to ${dayLabel(localTime(clearedAt).date)}, ${clock(clearedAt)}. New messages will appear here.",
        )
        Text(
            "Show history", color = c.brand, fontSize = 16.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onShowHistory)
                .testTag("show-history-empty").padding(horizontal = 20.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun EncryptionNotice() {
    val c = Wa.colors
    Box(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
        Text(
            buildAnnotatedString {
                append("🔒 Messages and calls are end-to-end encrypted. Only people in this chat can read, listen to, or share them.")
            },
            color = c.noticeText, fontSize = 12.5.sp, textAlign = TextAlign.Center, lineHeight = 17.sp,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(c.notice).padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

/**
 * A rounded bubble whose first message in a run carries WhatsApp's little corner
 * tail. The tail lives INSIDE the bounds (a [t]-wide strip on its side) so the
 * clip does not cut it off; every bubble reserves the strip, tail or not.
 */
private fun bubbleShape(out: Boolean, tail: Boolean, r: Float, t: Float) = GenericShape { size: Size, _ ->
    val h = size.height
    val l = if (out) 0f else t            // body left edge
    val w = if (out) size.width - t else size.width // body right edge
    if (out && tail) { moveTo(l + r, 0f); lineTo(size.width, 0f); lineTo(w, t) }
    else { moveTo(l + r, 0f); lineTo(w - r, 0f); quadraticTo(w, 0f, w, r) }
    lineTo(w, h - r); quadraticTo(w, h, w - r, h)
    lineTo(l + r, h); quadraticTo(l, h, l, h - r)
    if (!out && tail) { lineTo(l, t); lineTo(0f, 0f) }
    else { lineTo(l, r); quadraticTo(l, 0f, l + r, 0f) }
    close()
}

private val urlRegex = Regex("""https?://[^\s]+""")

@Composable
private fun linkified(text: String): AnnotatedString {
    val c = Wa.colors
    val style = TextLinkStyles(SpanStyle(color = c.link))
    return buildAnnotatedString {
        var at = 0
        for (m in urlRegex.findAll(text)) {
            append(text.substring(at, m.range.first))
            withLink(LinkAnnotation.Url(m.value, style)) { append(m.value) }
            at = m.range.last + 1
        }
        append(text.substring(at))
    }
}

@Composable
private fun Bubble(chat: Chat, m: Message, firstOfRun: Boolean, showKind: Boolean, onTap: () -> Unit) {
    val c = Wa.colors
    // In dp, like the text padding below: raw pixels made the tail strip wider than the padding on a 1x desktop screen, clipping the text.
    val shape = with(LocalDensity.current) { bubbleShape(m.fromMe, firstOfRun, r = 8.dp.toPx(), t = 8.5.dp.toPx()) }
    Row(
        Modifier.fillMaxWidth().padding(
            start = if (m.fromMe) 56.dp else 6.dp, end = if (m.fromMe) 6.dp else 56.dp,
            top = if (firstOfRun) 6.dp else 1.5.dp, bottom = 1.5.dp,
        ),
        horizontalArrangement = if (m.fromMe) Arrangement.End else Arrangement.Start,
    ) {
        if (!m.fromMe && chat.isGroup) {
            if (firstOfRun) Box(Modifier.clip(CircleShape).clickable(onClick = onTap)) { DefaultAvatar(30.dp) }
            else Spacer(Modifier.width(30.dp))
        }
        Column(
            Modifier.clip(shape).background(if (m.fromMe) c.bubbleOut else c.bubbleIn)
                .clickable(onClick = onTap).testTag("message-card")
                .padding(start = if (m.fromMe) 4.dp else 13.dp, end = if (m.fromMe) 13.dp else 4.dp, top = 4.dp, bottom = 4.dp),
        ) {
            if (!m.fromMe && chat.isGroup && firstOfRun) {
                Text(m.senderName ?: "+${m.sender}", color = senderColor(m.sender), fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 2.dp))
            }
            if (chat.merged) SourceLine(m)
            if (showKind && m.kind != null) KindTag(m.kind)
            when (m.mediaType) {
                "image" -> ImageContent(chat, m)
                "video" -> MediaTile(Icons.Filled.PlayArrow, "Video")
                "audio" -> AudioContent(chat, m)
                "document" -> DocumentContent(m)
            }
            if (m.text.isBlank() && m.mediaType.isEmpty()) {
                Text(
                    "This message type isn't shown here yet", color = c.bubbleMeta, fontSize = 14.sp,
                    fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                    modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 3.dp),
                )
            }
            if (m.text.isNotBlank()) {
                // Hebrew posts read right-to-left: alignment follows the text, as in WhatsApp.
                Text(
                    linkified(m.text), color = c.text, fontSize = 16.sp, lineHeight = 21.sp,
                    style = TextStyle(textDirection = TextDirection.Content, textAlign = TextAlign.Start),
                    modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 3.dp),
                )
            }
            Row(
                Modifier.align(Alignment.End).padding(start = 12.dp, end = 4.dp, top = 1.dp, bottom = 1.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(clock(m.ts), color = c.bubbleMeta, fontSize = 11.sp)
                if (m.fromMe) {
                    Spacer(Modifier.width(3.dp))
                    when {
                        m.failed -> Icon(Icons.Filled.ErrorOutline, "Not sent", tint = Color(0xFFEA0038), modifier = Modifier.size(15.dp))
                        m.pending -> Icon(Icons.Filled.Schedule, "Sending", tint = c.bubbleMeta, modifier = Modifier.size(14.dp))
                        else -> Icon(Icons.Filled.DoneAll, "Read", tint = c.tick, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

/** Merged chats: which group a post is from, and how often this person posted it. */
@Composable
private fun SourceLine(m: Message) {
    val c = Wa.colors
    val group = m.chatName ?: return
    val also = m.alsoIn.orEmpty()
    val text = buildString {
        append(group)
        if (also.isNotEmpty()) append(" + ").append(also.joinToString(" + "))
        m.repeats?.let { if (it > 1) append(" · posted ${it}×") }
    }
    Row(Modifier.padding(start = 6.dp, end = 6.dp, top = 1.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.MergeType, null, tint = c.bubbleMeta, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(3.dp))
        Text(text, color = c.bubbleMeta, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// WhatsApp's group-sender name colours; a sender keeps one colour everywhere.
private val senderPalette = listOf(
    Color(0xFFE26AB6), Color(0xFF1F7AEC), Color(0xFFD9822B), Color(0xFF06A77D), Color(0xFF9B5DE5),
    Color(0xFFE5484D), Color(0xFF0E9AA7), Color(0xFFB5832A), Color(0xFF6D7CFF), Color(0xFF2E9E44),
)

private fun senderColor(sender: String) = senderPalette[(sender.hashCode() and 0x7fffffff) % senderPalette.size]

@Composable
private fun KindTag(kind: String) {
    val (label, color) = if (kind == "wanted") "Wanted" to Color(0xFF1DAA61) else "Available" to Color(0xFF1F7AEC)
    Text(
        label, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 6.dp, top = 3.dp)
            .clip(RoundedCornerShape(4.dp)).background(color.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

@Composable
private fun ImageContent(chat: Chat, m: Message) {
    val c = Wa.colors
    val api = LocalApi.current
    val cache = LocalImages.current
    var img by remember(m.id) { mutableStateOf<ImageBitmap?>(cache[m.id]) }
    var failed by remember(m.id) { mutableStateOf(!m.downloadable) }
    LaunchedEffect(m.id) {
        if (img != null || failed) return@LaunchedEffect
        try {
            val decoded = decodeImage(api.media(m.chatJid ?: chat.jid, m.id), 900)
            if (decoded != null) { cache[m.id] = decoded; img = decoded } else failed = true
        } catch (_: Exception) { failed = true }
    }
    val bm = img
    Box(Modifier.clip(RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
        when {
            bm != null -> {
                val ratio = (bm.width.toFloat() / bm.height).coerceIn(0.6f, 1.9f)
                Image(
                    bm, "Photo", contentScale = ContentScale.Crop,
                    modifier = Modifier.width(260.dp).height(260.dp / ratio),
                )
            }
            failed -> Column(
                Modifier.size(width = 260.dp, height = 180.dp).background(c.fileCard),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Outlined.BrokenImage, null, tint = c.bubbleMeta, modifier = Modifier.size(40.dp))
                Spacer(Modifier.height(6.dp))
                Text("Photo not available", color = c.bubbleMeta, fontSize = 13.sp)
            }
            else -> Box(Modifier.size(260.dp).background(c.fileCard), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = c.brand, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
            }
        }
    }
}

@Composable
private fun MediaTile(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String) {
    Box(
        Modifier.size(width = 260.dp, height = 170.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF1F2A30)),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(Color(0x99000000)), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = Color.White, modifier = Modifier.size(32.dp))
        }
        Text(label, color = Color.White, fontSize = 12.sp, modifier = Modifier.align(Alignment.BottomStart).padding(8.dp))
    }
}

@Composable
private fun AudioContent(chat: Chat, m: Message) {
    Column {
        AudioBar(chat, m)
        VoiceTranscript(chat, m)
    }
}

/**
 * The words of a voice message, on request, shown in a dialog — the bubble keeps
 * only a link, so a long note doesn't turn the chat into a wall of text. Tapping
 * Transcribe asks the server, which runs the machine's whisper and keeps the text,
 * so it is made once and every device shows it after. Whisper can take a minute or
 * more on a long note, so the server answers at once and this asks again every few
 * seconds; the dialog opens straight away and fills in when the text arrives.
 */
@Composable
private fun VoiceTranscript(chat: Chat, m: Message) {
    val c = Wa.colors
    val api = LocalApi.current
    val scope = rememberCoroutineScope()
    val jid = m.chatJid ?: chat.jid
    var text by remember(m.id, m.transcript) { mutableStateOf(m.transcript) }
    var working by remember(m.id) { mutableStateOf(false) }
    var error by remember(m.id) { mutableStateOf<String?>(null) }
    var open by remember(m.id) { mutableStateOf(false) }

    fun start() {
        working = true
        error = null
        scope.launch {
            try {
                var r = api.startTranscript(jid, m.id)
                while (r.status == "working") {
                    delay(3_000)
                    r = api.transcript(jid, m.id)
                }
                if (r.status == "done" && r.text != null) text = r.text
                else error = r.error ?: "Couldn't transcribe this voice message"
            } catch (e: Exception) {
                error = e.message ?: "Couldn't reach the server"
            } finally {
                working = false
            }
        }
    }

    Row(
        Modifier.padding(start = 4.dp, end = 6.dp, top = 2.dp).clip(RoundedCornerShape(4.dp))
            .testTag(if (text != null) "show-transcript" else "transcribe-voice")
            .clickable {
                open = true
                if (text == null && !working) start()
            }
            .padding(vertical = 4.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (working) {
            CircularProgressIndicator(color = c.brand, strokeWidth = 2.dp, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            when {
                text != null -> "Show transcript"
                working -> "Transcribing…"
                else -> "Transcribe"
            },
            color = c.link, fontSize = 14.sp, fontWeight = FontWeight.Medium,
        )
    }

    if (open) TranscriptDialog(
        text = text, working = working, error = error,
        onRetry = { start() }, onDismiss = { open = false },
    )
}

@Composable
private fun TranscriptDialog(text: String?, working: Boolean, error: String?, onRetry: () -> Unit, onDismiss: () -> Unit) {
    val c = Wa.colors
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.background,
        title = { Text("Voice message", color = c.text, fontSize = 20.sp, fontWeight = FontWeight.Medium) },
        text = {
            when {
                text != null -> Text(
                    text, color = c.text, fontSize = 16.sp, lineHeight = 23.sp,
                    style = TextStyle(textDirection = TextDirection.Content, textAlign = TextAlign.Start),
                    modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()).testTag("voice-transcript"),
                )
                working -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = c.brand, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(12.dp))
                    Text("Transcribing… this takes about half the length of the message.", color = c.textSecondary, fontSize = 15.sp)
                }
                else -> Text(error ?: "Couldn't transcribe this voice message", color = Color(0xFFEA0038), fontSize = 15.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("transcript-close")) { Text("Close", color = c.brand) }
        },
        dismissButton = {
            when {
                text != null -> TextButton(
                    onClick = { clipboard.setText(AnnotatedString(text)); onDismiss() },
                    modifier = Modifier.testTag("transcript-copy"),
                ) { Text("Copy", color = c.brand) }
                !working -> TextButton(onClick = onRetry, modifier = Modifier.testTag("transcript-retry")) { Text("Try again", color = c.brand) }
            }
        },
    )
}

/**
 * The voice message itself: play/pause, the waveform filling as it plays, and the
 * time. The bytes come from the same server route as photos (the bridge keeps them).
 */
@Composable
private fun AudioBar(chat: Chat, m: Message) {
    val c = Wa.colors
    val api = LocalApi.current
    val scope = rememberCoroutineScope()
    var loading by remember(m.id) { mutableStateOf(false) }
    var error by remember(m.id) { mutableStateOf<String?>(null) }
    // Mirrors of the player, refreshed on a short tick while this message is the one loaded.
    var mine by remember(m.id) { mutableStateOf(VoicePlayer.current == m.id) }
    var playing by remember(m.id) { mutableStateOf(mine && VoicePlayer.playing) }
    var position by remember(m.id) { mutableStateOf(0) }
    var duration by remember(m.id) { mutableStateOf(0) }
    LaunchedEffect(m.id, mine, playing) {
        while (mine) {
            mine = VoicePlayer.current == m.id
            playing = mine && VoicePlayer.playing
            if (mine) { position = VoicePlayer.positionMs; duration = VoicePlayer.durationMs }
            delay(if (playing) 100 else 400)
        }
    }

    fun toggle() {
        error = null
        when {
            mine && playing -> { VoicePlayer.pause(); playing = false }
            mine -> { VoicePlayer.resume(); playing = true }
            else -> scope.launch {
                loading = true
                try {
                    val bytes = api.media(m.chatJid ?: chat.jid, m.id)
                    VoicePlayer.play(m.id, bytes)
                    duration = VoicePlayer.durationMs
                    mine = true
                    playing = true
                } catch (e: Exception) {
                    error = e.message ?: "Couldn't play this voice message"
                } finally {
                    loading = false
                }
            }
        }
    }

    Column {
        Row(Modifier.widthIn(min = 240.dp).padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).clickable(enabled = !loading) { toggle() }
                    .testTag(if (playing) "voice-pause" else "voice-play"),
                contentAlignment = Alignment.Center,
            ) {
                if (loading) CircularProgressIndicator(color = c.brand, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                else Icon(
                    if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    if (playing) "Pause" else "Play", tint = c.textSecondary, modifier = Modifier.size(34.dp),
                )
            }
            Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                val bars = listOf(6, 12, 18, 10, 22, 14, 8, 16, 24, 12, 6, 14, 20, 10, 8, 16, 12, 6, 10, 14)
                val done = if (mine && duration > 0) position.toFloat() / duration else 0f
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    bars.forEachIndexed { i, h ->
                        val played = (i + 0.5f) / bars.size <= done
                        Box(Modifier.width(3.dp).height(h.dp).clip(RoundedCornerShape(2.dp)).background(if (played) c.brand else c.bubbleMeta))
                    }
                }
                if (mine && duration > 0) {
                    Text(
                        clockOf(if (playing || position in 1 until duration) position else duration),
                        color = c.bubbleMeta, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp),
                    )
                }
            }
            Box(Modifier.size(40.dp).clip(CircleShape).background(c.brand), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Mic, null, tint = Color.White, modifier = Modifier.size(22.dp))
            }
        }
        error?.let { Text(it, color = Color(0xFFEA0038), fontSize = 13.sp, modifier = Modifier.widthIn(max = 260.dp).padding(horizontal = 6.dp)) }
    }
}

private fun clockOf(ms: Int): String {
    val s = ms / 1000
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}

@Composable
private fun DocumentContent(m: Message) {
    val c = Wa.colors
    val name = displayFilename(m.filename).ifBlank { "Document" }
    val ext = name.substringAfterLast('.', "").uppercase().take(4)
    Row(
        Modifier.widthIn(min = 240.dp, max = 280.dp).clip(RoundedCornerShape(6.dp)).background(c.fileCard).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(width = 32.dp, height = 40.dp).clip(RoundedCornerShape(4.dp))
                .background(if (ext == "PDF") Color(0xFFE5252A) else Color(0xFF5B8DEF)),
            contentAlignment = Alignment.Center,
        ) {
            if (ext.isNotEmpty()) Text(ext, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            else Icon(Icons.AutoMirrored.Filled.InsertDriveFile, null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.padding(start = 10.dp).weight(1f, fill = false)) {
            Text(name, color = c.text, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (ext.isNotEmpty()) Text(ext, color = c.bubbleMeta, fontSize = 12.sp)
        }
    }
}

@Composable
private fun InputBar(draft: String, onDraft: (String) -> Unit, onSend: () -> Unit, onUnavailable: (String) -> Unit) {
    val c = Wa.colors
    Row(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Row(
            Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(c.inputBg).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BarIcon(Icons.Outlined.EmojiEmotions, "Emoji", "emoji") { onUnavailable("Emoji") }
            Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
                if (draft.isEmpty()) Text("Message", color = c.textSecondary, fontSize = 17.sp)
                BasicTextField(
                    value = draft, onValueChange = onDraft, maxLines = 6,
                    textStyle = TextStyle(color = c.text, fontSize = 17.sp),
                    cursorBrush = SolidColor(c.brand),
                    modifier = Modifier.fillMaxWidth().testTag("message-input"),
                )
            }
            Box(Modifier.rotate(-45f)) {
                BarIcon(Icons.Filled.AttachFile, "Attach", "attach") { onUnavailable("Attachments") }
            }
            if (draft.isEmpty()) BarIcon(Icons.Filled.PhotoCamera, "Camera", "chat-camera") { onUnavailable("Camera") }
        }
        Spacer(Modifier.width(6.dp))
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(c.fab)
                .clickable { if (draft.isBlank()) onUnavailable("Voice messages") else onSend() }
                .testTag(if (draft.isBlank()) "mic" else "send"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (draft.isBlank()) Icons.Filled.Mic else Icons.AutoMirrored.Filled.Send,
                if (draft.isBlank()) "Voice message" else "Send",
                tint = c.onFab, modifier = Modifier.size(24.dp),
            )
        }
    }
}

