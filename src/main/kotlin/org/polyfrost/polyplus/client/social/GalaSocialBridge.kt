package org.polyfrost.polyplus.client.social

import net.minecraft.client.Minecraft
import org.apache.logging.log4j.LogManager
import org.polyfrost.polyplus.client.launcher.LauncherAccountStore
import org.polyfrost.polyplus.client.network.http.CursorPage
import org.polyfrost.polyplus.client.network.http.responses.Friend
import org.polyfrost.polyplus.client.network.http.responses.GroupKind
import org.polyfrost.polyplus.client.network.http.responses.GroupLastMessage
import org.polyfrost.polyplus.client.network.http.responses.GroupMessage
import org.polyfrost.polyplus.client.network.http.responses.GroupSummary
import org.polyfrost.polyplus.client.network.http.responses.PlayerStatus
import org.polyfrost.polyplus.client.network.http.responses.RelationshipKind
import org.polyfrost.polyplus.client.utils.ClientPlatform
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.absoluteValue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.serializer

data class GalaPublicProfile(
    val galaUsername: String,
    val bio: String? = null,
    val customTitle: String? = null,
    val online: Boolean = false,
    val playing: String? = null,
    val friendsCount: Int = 0,
    val linkedDiscord: String? = null,
    val verified: Boolean = false,
)

object GalaSocialBridge {
    private val LOGGER = LogManager.getLogger("Gala/SocialBridge")
    private val messageCounter = AtomicLong(System.currentTimeMillis())
    private val localMessages = ConcurrentHashMap<Int, MutableList<GroupMessage>>()
    private val groupToPeer = ConcurrentHashMap<Int, String>()
    private val peerToGroup = ConcurrentHashMap<String, Int>()
    private val knownFriends = ConcurrentHashMap<String, Friend>()
    private val publicProfiles = ConcurrentHashMap<String, GalaPublicProfile>()
    @Volatile
    private var lastAccountScope: String? = null
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; prettyPrint = true }

    fun onAccountChanged() {
        lastAccountScope = null
        localMessages.clear()
        groupToPeer.clear()
        peerToGroup.clear()
        knownFriends.clear()
        publicProfiles.clear()
    }

    private fun ensureAccountScope() {
        val scope = GalaAccountService.account?.id?.takeIf { it.isNotBlank() }
            ?: GalaAccountService.account?.username?.takeIf { it.isNotBlank() }
            ?: "guest"
        if (scope != lastAccountScope) {
            onAccountChanged()
            lastAccountScope = scope
        }
    }

    fun isSignedIn(): Boolean = GalaAccountService.isSignedIn

    private fun playerName(): String =
        GalaAccountService.account?.username?.takeIf { GalaAccountService.isSignedIn && it.isNotBlank() }
            ?: "Guest"

    fun fetchPublicProfile(galaUsername: String): GalaPublicProfile? {
        val clean = galaUsername.removePrefix("@").trim()
        if (clean.isEmpty()) return null
        val key = clean.lowercase()
        publicProfiles[key]?.let { return it }
        return runCatching {
            val enc = URLEncoder.encode(clean, "UTF-8").replace("+", "%20")
            val uri = URI("https://galaclient.com/api/gala-account/public/$enc")
            val conn = (uri.toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4000
                readTimeout = 4000
            }
            if (conn.responseCode in 200..299) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val root = json.parseToJsonElement(body).jsonObject
                val acc = root["account"]?.jsonObject ?: return@runCatching null
                val prof = GalaPublicProfile(
                    galaUsername = acc["galaUsername"]?.jsonPrimitive?.contentOrNull ?: clean,
                    bio = acc["bio"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
                    customTitle = acc["customTitle"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
                    online = acc["online"]?.jsonPrimitive?.booleanOrNull ?: false,
                    playing = acc["playing"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
                    friendsCount = acc["friendsCount"]?.jsonPrimitive?.intOrNull ?: 0,
                    linkedDiscord = acc["linkedDiscord"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
                    verified = acc["verified"]?.jsonPrimitive?.booleanOrNull ?: false,
                )
                publicProfiles[key] = prof
                prof
            } else null
        }.getOrNull()
    }

    private fun getOrAssignGroupId(peer: String): Int {
        val clean = peer.trim()
        val low = clean.lowercase()
        peerToGroup[low]?.let { return it }
        var id = (low.hashCode() and 0x7FFFFFFF)
        if (id <= 1) {
            id = (low.hashCode().absoluteValue % 1_000_000) + 2
        }
        groupToPeer[id] = clean
        peerToGroup[low] = id
        return id
    }

    private fun socialFile(): File? {
        val gameDir = runCatching { ClientPlatform.gameDirectory() }.getOrNull() ?: File(".")
        val direct = File(gameDir, "gala_social.json")
        if (direct.isFile) return direct
        val cfg = File(gameDir, "config/gala_social.json")
        if (cfg.isFile) return cfg
        val home = File(System.getProperty("user.home") ?: return null)
        val data = File(home, "Library/Application Support/NexusLauncher/gala_social.json")
        if (data.isFile) return data
        val galaShared = File(home, "Library/Application Support/GalaLauncher/gala_social.json")
        if (galaShared.isFile) return galaShared
        return direct
    }

    fun openDirectMessage(player: String): Result<GroupSummary> {
        ensureAccountScope()
        if (!isSignedIn()) return Result.failure(IllegalStateException("Sign in with your Gala Account first"))
        val gid = getOrAssignGroupId(player)
        val me = playerName()
        val lastMsg = localMessages[gid]?.lastOrNull()?.let {
            GroupLastMessage(content = it.content, sender = it.sender, sentAt = it.sentAt)
        }
        val summary = GroupSummary(
            id = gid,
            kind = GroupKind.Dm,
            name = player,
            members = listOf(me, player),
            lastMessage = lastMsg,
            unread = false,
            special = false,
        )
        return Result.success(summary)
    }

    fun friendsPage(cursor: String?): Result<CursorPage<Friend>> {
        ensureAccountScope()
        if (!isSignedIn()) return Result.success(CursorPage(items = emptyList(), cursor = null))
        val list = mutableListOf<Friend>()
        val seen = mutableSetOf<String>()
        val token = GalaAccountService.account?.token

        // Fetch remote friends from Gala Account API using active Gala Account token
        if (!token.isNullOrBlank()) {
            runCatching {
                val uri = URI("https://galaclient.com/api/gala-account/me")
                val conn = (uri.toURL().openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("Authorization", "Bearer $token")
                    connectTimeout = 4000
                    readTimeout = 4000
                }
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val root = json.parseToJsonElement(body).jsonObject
                    val acc = root["account"]?.jsonObject
                    val friendsArray = acc?.get("friends")?.jsonArray
                    friendsArray?.forEach { elem ->
                        val name = when (elem) {
                            is JsonObject -> elem["galaUsername"]?.jsonPrimitive?.contentOrNull
                                ?: elem["player"]?.jsonPrimitive?.contentOrNull
                            else -> elem.jsonPrimitive.contentOrNull
                        }
                        val isOnline = (elem as? JsonObject)?.get("online")?.jsonPrimitive?.booleanOrNull ?: false
                        if (!name.isNullOrBlank() && seen.add(name.lowercase())) {
                            val f = Friend(
                                player = name,
                                kind = RelationshipKind.Friend,
                                since = Instant.now().toString(),
                                online = isOnline,
                                status = if (isOnline) PlayerStatus.Online else PlayerStatus.Offline,
                            )
                            list.add(f)
                            knownFriends[name.lowercase()] = f
                            getOrAssignGroupId(name)
                        }
                    }
                }
            }.onFailure { LOGGER.debug("Remote friends fetch skipped: {}", it.message) }
        }

        // Keep known friends only for the current active Gala Account scope
        for ((low, f) in knownFriends) {
            if (seen.add(low)) list.add(f)
        }

        return Result.success(CursorPage(items = list, cursor = null))
    }

    fun groupsPage(cursor: String?): Result<CursorPage<GroupSummary>> {
        ensureAccountScope()
        if (!isSignedIn()) return Result.success(CursorPage(items = emptyList(), cursor = null))
        val me = playerName()
        val list = mutableListOf<GroupSummary>()
        val seenGids = mutableSetOf<Int>()
        val token = GalaAccountService.account?.token

        // 1. Fetch remote DM threads from Gala backend
        if (!token.isNullOrBlank()) {
            runCatching {
                val uri = URI("https://galaclient.com/api/gala-account/dm/inbox")
                val conn = (uri.toURL().openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("Authorization", "Bearer $token")
                    connectTimeout = 4000
                    readTimeout = 4000
                }
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val root = json.parseToJsonElement(body).jsonObject
                    val threads = root["threads"]?.jsonArray
                    threads?.forEach { tElem ->
                        val tobj = tElem.jsonObject
                        val peerUsername = tobj["peerUsername"]?.jsonPrimitive?.contentOrNull
                            ?: tobj["peerId"]?.jsonPrimitive?.contentOrNull ?: return@forEach
                        val gid = getOrAssignGroupId(peerUsername)
                        seenGids.add(gid)

                        val lastObj = tobj["lastMessage"]?.jsonObject
                        val lastMsg = lastObj?.let {
                            val text = it["text"]?.jsonPrimitive?.contentOrNull ?: ""
                            val sender = it["senderName"]?.jsonPrimitive?.contentOrNull ?: peerUsername
                            val ts = it["ts"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: System.currentTimeMillis()
                            GroupLastMessage(content = text, sender = sender, sentAt = Instant.ofEpochMilli(ts).toString())
                        }

                        list.add(
                            GroupSummary(
                                id = gid,
                                kind = GroupKind.Dm,
                                name = peerUsername,
                                members = listOf(me, peerUsername),
                                lastMessage = lastMsg,
                                unread = false,
                                special = false,
                            )
                        )
                    }
                }
            }.onFailure { LOGGER.debug("Inbox fetch failed: {}", it.message) }
        }

        // 2. Add DM threads for any friends not yet in inbox
        for ((low, f) in knownFriends) {
            val gid = getOrAssignGroupId(f.player)
            if (seenGids.add(gid)) {
                val lastMsg = localMessages[gid]?.lastOrNull()?.let {
                    GroupLastMessage(content = it.content, sender = it.sender, sentAt = it.sentAt)
                }
                list.add(
                    GroupSummary(
                        id = gid,
                        kind = GroupKind.Dm,
                        name = f.player,
                        members = listOf(me, f.player),
                        lastMessage = lastMsg,
                        unread = false,
                        special = false,
                    )
                )
            }
        }

        // 3. Add default Gala Lounge group (id = 1)
        val msgs = localMessages.getOrPut(1) {
            mutableListOf(
                GroupMessage(
                    id = 1001L,
                    sender = "Gala Team",
                    content = "Welcome to Gala Client ecosystem!",
                    sentAt = Instant.now().toString(),
                )
            )
        }
        val lastLounge = msgs.lastOrNull()
        list.add(
            GroupSummary(
                id = 1,
                kind = GroupKind.Group,
                name = "Gala Lounge",
                members = listOf(me),
                lastMessage = lastLounge?.let { GroupLastMessage(it.content, it.sender, it.sentAt) },
                unread = false,
                special = true,
            )
        )

        return Result.success(CursorPage(items = list, cursor = null))
    }

    fun messages(groupId: Int): Result<List<GroupMessage>> {
        ensureAccountScope()
        if (!isSignedIn()) return Result.success(emptyList())
        val peer = groupToPeer[groupId]
        val token = GalaAccountService.account?.token

        // If this is a direct message with a peer and we have auth token, fetch from Gala backend!
        if (!peer.isNullOrBlank() && !token.isNullOrBlank()) {
            runCatching {
                val enc = URLEncoder.encode(peer, "UTF-8")
                val uri = URI("https://galaclient.com/api/gala-account/dm/$enc")
                val conn = (uri.toURL().openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("Authorization", "Bearer $token")
                    connectTimeout = 4000
                    readTimeout = 4000
                }
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val root = json.parseToJsonElement(body).jsonObject
                    val msgsArray = root["messages"]?.jsonArray
                    if (msgsArray != null) {
                        val serverMsgs = msgsArray.mapNotNull { mElem ->
                            val mObj = mElem.jsonObject
                            val text = mObj["text"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                            val sender = mObj["senderName"]?.jsonPrimitive?.contentOrNull
                                ?: mObj["senderId"]?.jsonPrimitive?.contentOrNull ?: "Unknown"
                            val ts = mObj["ts"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: System.currentTimeMillis()
                            GroupMessage(
                                id = ts,
                                sender = sender,
                                content = text,
                                sentAt = runCatching { Instant.ofEpochMilli(ts).toString() }.getOrNull() ?: Instant.now().toString(),
                            )
                        }
                        localMessages[groupId] = serverMsgs.toMutableList()
                        return Result.success(serverMsgs)
                    }
                }
            }.onFailure { LOGGER.debug("Failed fetching messages for peer {}: {}", peer, it.message) }
        }

        val cached = localMessages.getOrPut(groupId) {
            mutableListOf(
                GroupMessage(
                    id = 1001L,
                    sender = "Gala Team",
                    content = "Welcome to Gala Client!",
                    sentAt = Instant.now().toString(),
                )
            )
        }
        return Result.success(cached.toList())
    }

    fun sendMessage(groupId: Int, content: String): Result<GroupMessage> {
        ensureAccountScope()
        if (!isSignedIn()) return Result.failure(IllegalStateException("Sign in with your Gala Account first"))
        val peer = groupToPeer[groupId]
        val token = GalaAccountService.account?.token
        val me = playerName()

        if (!peer.isNullOrBlank() && !token.isNullOrBlank()) {
            runCatching {
                val uri = URI("https://galaclient.com/api/gala-account/dm/send")
                val conn = (uri.toURL().openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Authorization", "Bearer $token")
                    setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                    connectTimeout = 4000
                    readTimeout = 4000
                }
                val payload = buildString {
                    append("{\"peerUsername\":")
                    append(json.encodeToString(serializer(), peer))
                    append(",\"text\":")
                    append(json.encodeToString(serializer(), content))
                    append("}")
                }
                conn.outputStream.use { it.write(payload.toByteArray()) }

                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val root = json.parseToJsonElement(body).jsonObject
                    val mObj = root["message"]?.jsonObject
                    val text = mObj?.get("text")?.jsonPrimitive?.contentOrNull ?: content
                    val sender = mObj?.get("senderName")?.jsonPrimitive?.contentOrNull ?: me
                    val ts = mObj?.get("ts")?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: System.currentTimeMillis()
                    val sentMsg = GroupMessage(
                        id = ts,
                        sender = sender,
                        content = text,
                        sentAt = runCatching { Instant.ofEpochMilli(ts).toString() }.getOrNull() ?: Instant.now().toString(),
                    )
                    localMessages.getOrPut(groupId) { mutableListOf() }.add(sentMsg)
                    saveSocial()
                    return Result.success(sentMsg)
                }
            }.onFailure { LOGGER.warn("Sending DM via Gala API failed: {}", it.message) }
        }

        // Offline / fallback delivery
        val msg = GroupMessage(
            id = messageCounter.incrementAndGet(),
            sender = me,
            content = content,
            sentAt = Instant.now().toString(),
        )
        localMessages.getOrPut(groupId) { mutableListOf() }.add(msg)
        saveSocial()
        return Result.success(msg)
    }

    private fun saveSocial() {
        if (!isSignedIn()) return
        val file = socialFile() ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val me = playerName()
            val groupsList = groupsPage(null).getOrNull()?.items ?: emptyList()
            val obj = buildString {
                append("{\n")
                append("  \"account\": {\"username\": \"$me\", \"signed_in\": true},\n")
                append("  \"friends\": [\n")
                val friendsList = friendsPage(null).getOrNull()?.items ?: emptyList()
                for ((idx, f) in friendsList.withIndex()) {
                    append("    {\"player\": \"${f.player}\", \"kind\": \"friend\", \"since\": \"${f.since}\", \"online\": ${f.online}, \"status\": \"${f.status.name.lowercase()}\"}${if (idx < friendsList.size - 1) "," else ""}\n")
                }
                append("  ],\n")
                append("  \"groups\": [\n")
                for ((idx, g) in groupsList.withIndex()) {
                    val last = localMessages[g.id]?.lastOrNull() ?: g.lastMessage?.let { GroupMessage(1001L, it.sender, it.content, it.sentAt) }
                    append("    {\n")
                    append("      \"id\": ${g.id},\n")
                    append("      \"name\": \"${g.name ?: "Gala Lounge"}\",\n")
                    append("      \"members\": [\"$me\"],\n")
                    if (last != null) {
                        append("      \"last_message\": {\"content\": \"${last.content.replace("\"", "\\\"")}\", \"sender\": \"${last.sender}\", \"sent_at\": \"${last.sentAt}\"}\n")
                    } else {
                        append("      \"last_message\": null\n")
                    }
                    append("    }${if (idx < groupsList.size - 1) "," else ""}\n")
                }
                append("  ]\n")
                append("}\n")
            }
            file.writeText(obj)
        }.onFailure { LOGGER.warn("Failed saving gala_social.json", it) }
    }
}
