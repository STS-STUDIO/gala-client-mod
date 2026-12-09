package org.polyfrost.polyplus.client.social

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import net.minecraft.client.Minecraft
import org.apache.logging.log4j.LogManager
import org.polyfrost.polyplus.client.PolyPlusClient
import org.polyfrost.polyplus.client.cosmetics.CosmeticCatalog
import org.polyfrost.polyplus.client.cosmetics.MojangSkinService
import org.polyfrost.polyplus.client.cosmetics.NexGemsService
import org.polyfrost.polyplus.client.cosmetics.outfits.OutfitLibrary
import org.polyfrost.polyplus.client.cosmetics.outfits.SkinLibrary
import org.polyfrost.polyplus.client.gui.marketplace.MarketplaceCart
import org.polyfrost.polyplus.client.network.websocket.PolyConnection
import org.polyfrost.polyplus.client.utils.ClientPlatform
import org.polyfrost.polyplus.libs.ktor.client.request.HttpRequestBuilder
import org.polyfrost.polyplus.privacy.LauncherEnvironment
import java.io.File
import java.net.HttpURLConnection
import java.net.URI

@Serializable
data class GalaAccountData(
    val id: String = "",
    val username: String = "",
    @SerialName("avatar_url") val avatarUrl: String? = null,
    val token: String? = null,
    val balance: Int = 0,
    @SerialName("signed_in") val signedIn: Boolean = true,
    @SerialName("device_id") val deviceId: String = "",
    @SerialName("updated_at") val updatedAt: Long = 0L,
)

object GalaAccountService {
    private val LOGGER = LogManager.getLogger("Gala/Account")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; prettyPrint = true }

    var account by mutableStateOf<GalaAccountData?>(null)
        private set

    var isLoggingIn by mutableStateOf(false)
        private set

    var loginStatus by mutableStateOf("")
        private set

    var errorMessage by mutableStateOf<String?>(null)
        private set

    @Volatile
    private var isExplicitlySignedOut = false

    @Volatile
    private var lastStateChangeAt = 0L

    val isSignedIn: Boolean
        get() = account != null && account?.signedIn == true && !account?.username.isNullOrBlank()

    fun applyAuthHeaders(builder: HttpRequestBuilder) {
        builder.headers.remove("X-Gala-User")
        builder.headers.remove("X-Gala-Token")
        builder.headers.remove("X-Gala-Guest")
        val cur = account
        if (isSignedIn && cur != null && cur.username.isNotBlank()) {
            builder.headers.append("X-Gala-User", cur.username.trim())
            cur.token?.trim()?.takeIf { it.isNotBlank() }?.let {
                builder.headers.append("X-Gala-Token", it)
            }
        } else {
            builder.headers.append("X-Gala-Guest", "1")
        }
    }

    private fun notifyAccountStateChanged(clearCart: Boolean = true, notifySocial: Boolean = true) {
        if (clearCart) MarketplaceCart.entries.clear()
        PolyConnection.reconnectIfInitialized()
        NexGemsService.onAccountChanged()
        CosmeticCatalog.onAccountChanged()
        SkinLibrary.onAccountChanged()
        OutfitLibrary.onAccountChanged()
        DiscordLink.onGalaAccountChanged()
        if (notifySocial) {
            GalaSocialBridge.onAccountChanged()
            ChatIdentity.onAccountChanged()
            FriendsRepository.onAccountChanged()
            GroupsRepository.reset()
            SessionsRepository.onAccountChanged()
            PlayerNamesRepository.onAccountChanged()
            PlayerStatusRepository.onAccountChanged()
        }
    }

    private var pollJob: Job? = null
    private var heartbeatJob: Job? = null

    init {
        load()
        startHeartbeat()
    }

    internal fun launcherDataDirs(): List<File> {
        LauncherEnvironment.launcherDir?.let { active ->
            return listOf(active)
        }
        val list = mutableListOf<File>()
        val roots = linkedSetOf<File>()
        System.getenv("APPDATA")?.takeIf { it.isNotBlank() }?.let { roots.add(File(it)) }
        System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }?.let { roots.add(File(it)) }
        System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() }?.let { roots.add(File(it)) }
        System.getProperty("user.home")?.let { homePath ->
            val home = File(homePath)
            roots.add(File(home, "Library/Application Support"))
            roots.add(File(home, "AppData/Roaming"))
            roots.add(File(home, "AppData/Local"))
            roots.add(File(home, ".local/share"))
        }
        val names = listOf(
            "GalaClient/Main",
            "GalaClient/Dev",
            "org/GalaClient/Main",
            "org/GalaClient/Dev",
            "org.GalaClient.Main",
            "org.GalaClient.Dev",
            "org.stsstudio.nexuslauncher",
            "org.stsstudio.gala.dev",
            "org.stsstudio.gala",
            "GalaLauncher",
            "NexusLauncher",
        )
        for (root in roots) {
            for (name in names) {
                list.add(File(root, name))
            }
        }
        return list
    }

    private fun candidateFiles(): List<File> {
        val list = mutableListOf<File>()
        val gameDir = runCatching { ClientPlatform.gameDirectory() }.getOrNull() ?: File(".")
        list.add(File(gameDir, "gala_account.json"))
        list.add(File(gameDir, "config/gala/account.json"))
        list.add(File(gameDir, "config/gala_account.json"))
        list.add(File(gameDir, "gala_social.json"))
        list.add(File(gameDir, "config/gala_social.json"))

        for (dir in launcherDataDirs()) {
            list.add(File(dir, "gala_account.json"))
        }
        return list
    }

    private fun targetSaveFile(): File {
        val gameDir = runCatching { ClientPlatform.gameDirectory() }.getOrNull() ?: File(".")
        return File(gameDir, "gala_account.json")
    }

    private data class ParsedDiskState(
        val data: GalaAccountData?,
        val explicitlySignedOut: Boolean,
        val timestamp: Long,
    )

    private fun parseCandidateFile(file: File): ParsedDiskState? {
        if (!file.isFile) return null
        return runCatching {
            val text = file.readText()
            val elem = json.parseToJsonElement(text).jsonObject
            val rootSignedIn = elem["signed_in"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull()
            val rootExplicit = elem["explicitly_signed_out"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
            val rootUpdatedAt = elem["updated_at"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: file.lastModified()

            if (rootSignedIn == false || rootExplicit) {
                return@runCatching ParsedDiskState(null, true, rootUpdatedAt)
            }

            val parsed = runCatching {
                json.decodeFromString(GalaAccountData.serializer(), text)
            }.getOrNull()
            val rootGalaUser = elem["gala_username"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            if (parsed != null && parsed.signedIn && (parsed.username.isNotBlank() || rootGalaUser != null)) {
                val resolvedUser = parsed.username.takeIf { it.isNotBlank() } ?: rootGalaUser.orEmpty()
                val resolvedBal = if (parsed.balance != 0) parsed.balance else (elem["nexgems"]?.jsonPrimitive?.intOrNull ?: 0)
                val resolvedId = parsed.id.ifBlank { "gala_${resolvedUser.lowercase()}" }
                val ts = if (parsed.updatedAt > 0L) parsed.updatedAt else file.lastModified()
                return@runCatching ParsedDiskState(
                    parsed.copy(id = resolvedId, username = resolvedUser, balance = resolvedBal, updatedAt = ts),
                    false,
                    ts,
                )
            }

            val galaObj = elem["gala_account"]?.jsonObject
            if (galaObj != null) {
                val signedIn = galaObj["signed_in"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: true
                val explicit = galaObj["explicitly_signed_out"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
                val ts = galaObj["updated_at"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: file.lastModified()
                val username = galaObj["username"]?.jsonPrimitive?.contentOrNull ?: galaObj["gala_username"]?.jsonPrimitive?.contentOrNull
                if (!signedIn || explicit || username.isNullOrBlank()) {
                    return@runCatching ParsedDiskState(null, true, ts)
                }
                val avatarUrl = galaObj["avatar_url"]?.jsonPrimitive?.contentOrNull ?: galaObj["avatarUrl"]?.jsonPrimitive?.contentOrNull
                val token = galaObj["token"]?.jsonPrimitive?.contentOrNull
                val bal = galaObj["balance"]?.jsonPrimitive?.intOrNull ?: 0
                val id = galaObj["id"]?.jsonPrimitive?.contentOrNull ?: "gala_${username.lowercase()}"
                return@runCatching ParsedDiskState(
                    GalaAccountData(
                        id = id,
                        username = username,
                        avatarUrl = avatarUrl,
                        token = token,
                        balance = bal,
                        signedIn = true,
                        updatedAt = ts,
                    ),
                    false,
                    ts,
                )
            }
            null
        }.getOrNull()
    }

    fun load() {
        val states = candidateFiles().mapNotNull { file ->
            parseCandidateFile(file)?.let { file to it }
        }
        val newest = states.maxByOrNull { it.second.timestamp }?.second ?: return
        lastStateChangeAt = newest.timestamp
        if (newest.explicitlySignedOut || newest.data == null) {
            isExplicitlySignedOut = true
            account = null
        } else {
            isExplicitlySignedOut = false
            account = newest.data
        }
        NexGemsService.onAccountChanged()
        if (isSignedIn) {
            NexGemsService.refreshBalanceNow()
        }
        CosmeticCatalog.onAccountChanged()
        SkinLibrary.onAccountChanged()
        OutfitLibrary.onAccountChanged()
        DiscordLink.onGalaAccountChanged()
    }

    fun save() {
        val now = System.currentTimeMillis()
        lastStateChangeAt = now
        val cur = account?.copy(updatedAt = now)
        if (cur != null) account = cur
        val target = targetSaveFile()
        val payload = if (cur == null || !cur.signedIn || cur.username.isBlank()) {
            """{"signed_in":false,"explicitly_signed_out":true,"username":"","token":null,"balance":0,"updated_at":$now}"""
        } else {
            val encoded = json.encodeToJsonElement(GalaAccountData.serializer(), cur).jsonObject.toMutableMap()
            encoded["gala_username"] = JsonPrimitive(cur.username)
            encoded["nexgems"] = JsonPrimitive(cur.balance)
            JsonObject(encoded).toString()
        }
        try {
            target.parentFile?.mkdirs()
            target.writeText(payload)

            val gameDir = runCatching { ClientPlatform.gameDirectory() }.getOrNull() ?: File(".")
            val cfg = File(gameDir, "config/gala/account.json")
            cfg.parentFile?.mkdirs()
            cfg.writeText(payload)

            val cfg2 = File(gameDir, "config/gala_account.json")
            if (cfg2.parentFile?.isDirectory == true || cfg2.isFile) {
                cfg2.writeText(payload)
            }

            // Sync to existing launcher directories and shared files so stale files can never resurrect old accounts
            for (file in candidateFiles()) {
                try {
                    if (!file.isFile && file.parentFile?.isDirectory != true) continue
                    if (file.name == "gala_social.json" && file.isFile) {
                        val elem = runCatching { json.parseToJsonElement(file.readText()).jsonObject }.getOrNull()
                        if (elem != null) {
                            val map = elem.toMutableMap()
                            map["gala_account"] = json.parseToJsonElement(payload)
                            file.writeText(JsonObject(map).toString())
                            continue
                        }
                    }
                    file.writeText(payload)
                } catch (e: Exception) {
                    // ignore
                }
            }
        } catch (e: Exception) {
            LOGGER.warn("Failed saving Gala account: {}", e.message)
        }
    }

    fun startBrowserLogin() {
        if (isLoggingIn) return
        isLoggingIn = true
        loginStatus = "Starting browser sign-in..."
        errorMessage = null

        PolyPlusClient.SCOPE.launch(Dispatchers.IO) {
            try {
                val startUri = URI("https://galaclient.com/api/gala-account/app-session/start")
                val startConn = (startUri.toURL().openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                    connectTimeout = 6000
                    readTimeout = 6000
                }
                val payload = """{"client":"gala-client-ingame"}"""
                startConn.outputStream.use { it.write(payload.toByteArray()) }

                if (startConn.responseCode !in 200..299) {
                    val err = startConn.errorStream?.bufferedReader()?.use { it.readText() } ?: "HTTP ${startConn.responseCode}"
                    isLoggingIn = false
                    errorMessage = "Failed to start sign-in: $err"
                    return@launch
                }

                val body = startConn.inputStream.bufferedReader().use { it.readText() }
                val elem = json.parseToJsonElement(body).jsonObject
                val sessionId = elem["sessionId"]?.jsonPrimitive?.contentOrNull ?: throw IllegalStateException("Missing sessionId")
                val rawAuthUrl = elem["authUrl"]?.jsonPrimitive?.contentOrNull ?: "https://galaclient.com/auth/?app_session=$sessionId"
                val authUrl = if (rawAuthUrl.contains("?")) "$rawAuthUrl&switch=1&prompt=select_account" else "$rawAuthUrl?switch=1&prompt=select_account"

                loginStatus = "Finish sign in in your browser..."
                ClientPlatform.openUri(authUrl)

                pollSession(sessionId)
            } catch (e: Exception) {
                LOGGER.error("Failed to start Gala browser login", e)
                isLoggingIn = false
                errorMessage = "Login failed: ${e.message}"
            }
        }
    }

    private fun pollSession(sessionId: String) {
        pollJob?.cancel()
        pollJob = PolyPlusClient.SCOPE.launch(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            val timeout = 5 * 60 * 1000L // 5 mins
            while (isActive && System.currentTimeMillis() - start < timeout) {
                delay(1500L)
                try {
                    val pollUri = URI("https://galaclient.com/api/gala-account/app-session/$sessionId")
                    val pollConn = (pollUri.toURL().openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 4000
                        readTimeout = 4000
                    }
                    if (pollConn.responseCode == 200) {
                        val respText = pollConn.inputStream.bufferedReader().use { it.readText() }
                        val root = json.parseToJsonElement(respText).jsonObject
                        val status = root["status"]?.jsonPrimitive?.contentOrNull
                        if (status == "completed") {
                            val token = root["token"]?.jsonPrimitive?.contentOrNull
                            val accObj = root["account"]?.jsonObject
                            val username = accObj?.get("galaUsername")?.jsonPrimitive?.contentOrNull ?: "Player"
                            val avatarUrl = accObj?.get("avatarUrl")?.jsonPrimitive?.contentOrNull
                            val id = accObj?.get("id")?.jsonPrimitive?.contentOrNull ?: "gala_$username"

                            val bal = accObj?.get("nexgems")?.jsonPrimitive?.intOrNull
                                ?: accObj?.get("balance")?.jsonPrimitive?.intOrNull
                                ?: accObj?.get("gems")?.jsonPrimitive?.intOrNull
                                ?: 0
                            val newAcc = GalaAccountData(
                                id = id,
                                username = username,
                                avatarUrl = avatarUrl,
                                token = token,
                                balance = bal,
                                signedIn = true,
                            )
                            isExplicitlySignedOut = false
                            account = newAcc
                            save()
                            notifyAccountStateChanged(clearCart = true, notifySocial = true)
                            isLoggingIn = false
                            loginStatus = ""
                            errorMessage = null
                            LOGGER.info("Gala Account successfully signed in: @{}", username)

                            launch(Dispatchers.IO) {
                                refreshMe()
                            }
                            break
                        }
                    }
                } catch (e: Exception) {
                    LOGGER.debug("Polling Gala session {}: {}", sessionId, e.message)
                }
            }
            if (isLoggingIn) {
                isLoggingIn = false
                loginStatus = ""
            }
        }
    }

    fun cancelBrowserLogin() {
        pollJob?.cancel()
        pollJob = null
        isLoggingIn = false
        loginStatus = ""
    }

    fun updateBalance(newBalance: Int) {
        val cur = account ?: return
        account = cur.copy(balance = newBalance)
        save()
    }

    fun signOut() {
        cancelBrowserLogin()
        isExplicitlySignedOut = true
        account = null
        errorMessage = null
        save()
        notifyAccountStateChanged(clearCart = true, notifySocial = true)
        LOGGER.info("Signed out of Gala Account")
    }

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = PolyPlusClient.SCOPE.launch(Dispatchers.IO) {
            while (isActive) {
                delay(5_000L) // every 5 seconds check disk file and token validity

                // Check if account file changed on disk (e.g. from launcher), strictly respecting timestamps
                try {
                    val latestDisk = candidateFiles().mapNotNull { parseCandidateFile(it) }.maxByOrNull { it.timestamp }
                    if (latestDisk != null && latestDisk.timestamp > lastStateChangeAt) {
                        lastStateChangeAt = latestDisk.timestamp
                        if (latestDisk.explicitlySignedOut || latestDisk.data == null) {
                            if (!isExplicitlySignedOut || account != null) {
                                LOGGER.info("Detected Gala Account sign-out on disk (ts={})", latestDisk.timestamp)
                                isExplicitlySignedOut = true
                                account = null
                                notifyAccountStateChanged(clearCart = true, notifySocial = true)
                            }
                        } else {
                            val parsed = latestDisk.data
                            val switched = isExplicitlySignedOut ||
                                account == null ||
                                account?.username?.lowercase() != parsed.username.lowercase() ||
                                account?.token != parsed.token
                            if (switched) {
                                LOGGER.info("Detected Gala Account switch on disk: {} -> {}", account?.username, parsed.username)
                                isExplicitlySignedOut = false
                                account = parsed
                                notifyAccountStateChanged(clearCart = true, notifySocial = true)
                            }
                        }
                    }
                } catch (e: Exception) {
                    // ignore
                }
                MojangSkinService.pollLauncherWardrobeSkin()

                val token = account?.token ?: continue
                try {
                    val meUri = URI("https://galaclient.com/api/gala-account/me")
                    val conn = (meUri.toURL().openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        setRequestProperty("Authorization", "Bearer $token")
                        connectTimeout = 4000
                        readTimeout = 4000
                    }
                    if (conn.responseCode == 401) {
                        val body = conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                        LOGGER.warn("Gala Account token 401 unauthorized: {}. Signing out device.", body)
                        val wasUser = account?.username
                        isExplicitlySignedOut = true
                        account = null
                        save()
                        notifyAccountStateChanged(clearCart = true, notifySocial = true)
                        errorMessage = "Signed out: Gala Account (@$wasUser) was logged in on another device."
                    } else if (conn.responseCode in 200..299) {
                        val body = conn.inputStream.bufferedReader().use { it.readText() }
                        val root = json.parseToJsonElement(body).jsonObject
                        val accObj = root["account"]?.jsonObject
                        if (accObj != null) {
                            val u = accObj["galaUsername"]?.jsonPrimitive?.contentOrNull
                            val av = accObj["avatarUrl"]?.jsonPrimitive?.contentOrNull
                            val bal = accObj["nexgems"]?.jsonPrimitive?.intOrNull
                                ?: accObj["balance"]?.jsonPrimitive?.intOrNull
                                ?: accObj["gems"]?.jsonPrimitive?.intOrNull
                            if (!u.isNullOrBlank() && account != null) {
                                val updated = account!!.copy(
                                    username = u,
                                    avatarUrl = av ?: account!!.avatarUrl,
                                    balance = bal ?: account!!.balance,
                                )
                                if (updated != account) {
                                    account = updated
                                    if (bal != null) NexGemsService.syncServerBalance(bal)
                                    save()
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    // Offline or network error: retain cached offline account!
                    LOGGER.debug("Gala Account heartbeat network check skipped (offline): {}", e.message)
                }
            }
        }
    }

    fun refreshMe() {
        val token = account?.token ?: return
        PolyPlusClient.SCOPE.launch(Dispatchers.IO) {
            try {
                val meUri = URI("https://galaclient.com/api/gala-account/me")
                val conn = (meUri.toURL().openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("Authorization", "Bearer $token")
                    connectTimeout = 5000
                    readTimeout = 5000
                }
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val root = json.parseToJsonElement(body).jsonObject
                    val accObj = root["account"]?.jsonObject
                    if (accObj != null) {
                        val u = accObj["galaUsername"]?.jsonPrimitive?.contentOrNull ?: account?.username ?: ""
                        val av = accObj["avatarUrl"]?.jsonPrimitive?.contentOrNull
                        val bal = accObj["nexgems"]?.jsonPrimitive?.intOrNull
                            ?: accObj["balance"]?.jsonPrimitive?.intOrNull
                            ?: accObj["gems"]?.jsonPrimitive?.intOrNull
                        account = account?.copy(
                            username = u,
                            avatarUrl = av ?: account?.avatarUrl,
                            balance = bal ?: account?.balance ?: 0,
                        )
                        if (bal != null) NexGemsService.syncServerBalance(bal)
                        save()
                    }
                }
            } catch (e: Exception) {
                LOGGER.debug("Gala Account refreshMe: {}", e.message)
            }
        }
    }
}
