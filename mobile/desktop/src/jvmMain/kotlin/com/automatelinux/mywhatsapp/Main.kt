package com.automatelinux.mywhatsapp

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.loadSvgPainter
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.automatelinux.mywhatsapp.data.Api
import com.automatelinux.mywhatsapp.data.WantedPost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.OffsetDateTime

private const val KEY_AFTER = "wantedAfter"
private const val POLL_MS = 60_000L

fun main() {
    // Alerts are for posts that arrive while they are on: switching them off forgets the
    // resume point, so switching back on doesn't dump everything posted in between.
    Alerts.onChange = { on -> if (!on) appSettings().remove(KEY_AFTER) }
    ChatCleared.onCleared = { jid, at -> Raised.closeCleared(mapOf(jid to at)) }
    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { watchWanted() }

    application {
        val icon = remember { Thread.currentThread().contextClassLoader.getResourceAsStream("mywhatsapp.svg")!!.use { loadSvgPainter(it, Density(1f)) } }
        Window(
            onCloseRequest = ::exitApplication,
            title = "MyWhatsApp",
            icon = icon,
            state = rememberWindowState(size = DpSize(460.dp, 860.dp)),
            // Escape is the desktop's Back: closes the open chat / sheet, like the phone's back gesture.
            onPreviewKeyEvent = { e -> e.type == KeyEventType.KeyDown && e.key == Key.Escape && DesktopBack.back() },
        ) {
            val openJid by Launch.openChat.collectAsState()
            LaunchedEffect(openJid) { if (openJid != null) window.toFront() }
            App(AppConfig(DesktopConfig.API_BASE_URL, DesktopConfig.API_TOKEN))
        }
    }
}

/** The desktop twin of the phone's WantedWatcherService: polls /api/wanted, one notification per post. */
private suspend fun watchWanted() {
    val api = Api(DesktopConfig.API_BASE_URL, DesktopConfig.API_TOKEN)
    val settings = appSettings()
    var failing = false
    while (true) {
        if (Alerts.enabled) {
            try {
                val after = settings.getStringOrNull(KEY_AFTER)
                val res = api.wanted(after)
                // A chat cleared anywhere (phone included) takes its notifications off this desktop.
                Raised.closeCleared(res.cleared)
                if (after != null) res.posts.filterNot { Raised.isCleared(it.message.ts, res.cleared[it.chatJid]) }.forEach(::notifyPost)
                settings.putString(KEY_AFTER, res.latest)
                failing = false
            } catch (e: Exception) {
                // Said once per outage, not once a minute.
                if (!failing) System.err.println("MyWhatsApp: can't reach ${DesktopConfig.API_BASE_URL} for Wanted alerts — ${e.message}")
                failing = true
            }
        }
        delay(POLL_MS)
    }
}

/**
 * A GNOME notification with the phone's two actions. notify-send waits for the click and
 * prints the chosen action, so each one waits on its own thread.
 */
private fun notifyPost(p: WantedPost) {
    val m = p.message
    val sender = (m.senderName ?: "+${m.sender}").removePrefix("~ ")
    val hasPhone = Regex("^\\d{6,15}$").matches(m.sender)
    val cmd = buildList {
        addAll(listOf("notify-send", "--print-id", "--app-name=MyWhatsApp", "--icon=mywhatsapp", "--action=open=Open chat"))
        if (hasPhone) add("--action=message=Message $sender")
        add("$sender · ${p.chatName}")
        add(m.text.ifBlank { "New job post" })
    }
    Thread {
        val proc = runCatching { ProcessBuilder(cmd).redirectErrorStream(false).start() }.getOrElse {
            System.err.println("MyWhatsApp: notify-send failed — ${it.message}"); return@Thread
        }
        // --print-id: the first line is GNOME's id (what Clear chat closes it by), then the chosen action.
        val out = proc.inputStream.bufferedReader()
        val id = out.readLine()?.trim()?.toLongOrNull()
        if (id != null) Raised.add(id, p.chatJid, m.ts)
        val action = out.readText().trim()
        when (action) {
            "open" -> Launch.openChat.value = p.chatJid
            "message" -> openWhatsApp(m.sender)?.let { System.err.println("MyWhatsApp: $it") }
        }
    }.apply { isDaemon = true }.start()
}

/**
 * The Wanted notifications this app has on GNOME's list, so Clear chat can take a chat's ones
 * down. Persisted, because they stay on the list after the window closes. GNOME numbers
 * notifications per shell run, so an entry from an earlier gnome-shell is dropped — its id
 * may now belong to someone else's notification. Entries are not removed when notify-send
 * exits: here it exits at once ("Actions are not supported … non-interactively"), and within
 * one shell run ids only grow, so closing one the user already dismissed is a harmless no-op.
 */
private object Raised {
    private const val KEY = "raisedNotifications"
    private const val MAX = 300
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable private data class Entry(val id: Long, val chatJid: String, val ts: String, val shellPid: Long)

    private fun shellPid(): Long? = ProcessHandle.allProcesses()
        .filter { it.info().command().orElse("").endsWith("/gnome-shell") }
        .findFirst().map { it.pid() }.orElse(null)

    private fun load(): List<Entry> {
        val raw = appSettings().getStringOrNull(KEY) ?: return emptyList()
        val all = runCatching { json.decodeFromString<List<Entry>>(raw) }.getOrDefault(emptyList())
        val shell = shellPid() ?: return emptyList()
        return all.filter { it.shellPid == shell }
    }

    private fun save(list: List<Entry>) = appSettings().putString(KEY, json.encodeToString(list.takeLast(MAX)))

    @Synchronized fun add(id: Long, chatJid: String, ts: String) {
        val shell = shellPid() ?: return
        save(load().filter { it.id != id } + Entry(id, chatJid, ts, shell))
    }

    fun isCleared(ts: String, cutoff: String?): Boolean {
        if (cutoff == null) return false
        return runCatching { !OffsetDateTime.parse(ts).toInstant().isAfter(OffsetDateTime.parse(cutoff).toInstant()) }.getOrDefault(false)
    }

    /** Closes every notification posted at or before its chat's cutoff. */
    @Synchronized fun closeCleared(cleared: Map<String, String>) {
        if (cleared.isEmpty()) return
        val (gone, kept) = load().partition { isCleared(it.ts, cleared[it.chatJid]) }
        if (gone.isEmpty()) return
        gone.forEach { close(it.id) }
        save(kept)
    }

    private fun close(id: Long) {
        val cmd = listOf("gdbus", "call", "--session", "--dest", "org.freedesktop.Notifications",
            "--object-path", "/org/freedesktop/Notifications",
            "--method", "org.freedesktop.Notifications.CloseNotification", id.toString())
        runCatching { ProcessBuilder(cmd).redirectErrorStream(true).start().waitFor() }
            .onFailure { System.err.println("MyWhatsApp: couldn't close notification $id — ${it.message}") }
    }
}
