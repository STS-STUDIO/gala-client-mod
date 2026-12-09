// Modified by STS Studio - 2026
package org.polyfrost.polyplus.client.cosmetics

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import net.minecraft.client.Minecraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.fabricmc.loader.api.FabricLoader
import org.apache.logging.log4j.LogManager
import org.polyfrost.polyplus.client.PolyPlusClient
import org.polyfrost.polyplus.client.PolyPlusConfig
import org.polyfrost.polyplus.client.social.GalaAccountService
import org.polyfrost.polyplus.client.utils.ClientPlatform
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder

data class NexGemsTier(
    val id: String,
    val name: String,
    val gems: Int,
    val priceUsd: Double,
    val priceLabel: String,
    val bonus: String? = null,
)

object NexGemsService {
    private val LOGGER = LogManager.getLogger("Gala/NexGems")

    val TIERS = listOf(
        NexGemsTier("gems_500", "Handful of Gems", 500, 4.99, "Buy $4.99"),
        NexGemsTier("gems_1200", "Pouch of Gems", 1200, 9.99, "Buy $9.99", bonus = "POPULAR"),
        NexGemsTier("gems_2600", "Chest of Gems", 2600, 19.99, "Buy $19.99"),
        NexGemsTier("gems_7000", "Vault of Gems", 7000, 49.99, "Buy $49.99"),
        NexGemsTier("gems_15000", "Dragon Hoard", 15000, 99.99, "Buy $99.99"),
    )

    var balance by mutableIntStateOf(0)
        private set

    var modalOpen by mutableStateOf(false)
    var modalRequiredGems by mutableIntStateOf(0)
    var modalItemName by mutableStateOf("")

    var selectedCheckoutTier by mutableStateOf<NexGemsTier?>(null)
    var isWaitingPayment by mutableStateOf(false)
    var activeCheckoutTier by mutableStateOf<NexGemsTier?>(null)
    var statusMessage by mutableStateOf("")
    var errorMessage by mutableStateOf<String?>(null)

    private var pollJob: Job? = null

    private fun accountScope(): String {
        val galaUser = GalaAccountService.account?.username?.trim()
        if (!galaUser.isNullOrBlank()) return galaUser.lowercase()
        return "guest"
    }

    private fun getSaveFile(): File {
        val gameDir = FabricLoader.getInstance().gameDir.toFile()
        val scope = accountScope()
        return File(gameDir, "config/gala/nexgems_$scope.json")
    }

    private val unlockedVariants = mutableSetOf<Int>()

    init {
        load()
    }

    fun syncServerBalance(serverBal: Int) {
        if (serverBal >= 0 && balance != serverBal) {
            balance = serverBal
            save()
        }
    }

    fun onAccountChanged() {
        unlockedVariants.clear()
        balance = 0
        if (!GalaAccountService.isSignedIn) {
            LOGGER.info("NexGems cleared on Gala Account sign-out")
            return
        }
        load()
        val galaBal = GalaAccountService.account?.balance
        if (galaBal != null && galaBal > 0) balance = galaBal
        refreshBalanceNow()
        LOGGER.info("NexGems account switched to scope '{}', balance: {}, unlocked: {}", accountScope(), balance, unlockedVariants.size)
    }

    private fun load() {
        try {
            val file = getSaveFile()
            if (file.exists()) {
                val text = file.readText()
                val balMatch = Regex("\"balance\":\\s*(\\d+)").find(text)
                if (balMatch != null) {
                    balance = balMatch.groupValues[1].toInt()
                }
                val unlMatch = Regex("\"unlocked\":\\s*\\[([0-9,\\s]*)\\]").find(text)
                if (unlMatch != null) {
                    val raw = unlMatch.groupValues[1]
                    raw.split(",").mapNotNull { it.trim().toIntOrNull() }.forEach {
                        unlockedVariants.add(it)
                    }
                }
            } else {
                // If legacy nexgems.json exists and this is the default/initial user, migrate it once
                val legacy = File(FabricLoader.getInstance().gameDir.toFile(), "config/gala/nexgems.json")
                if (legacy.exists() && accountScope() != "guest") {
                    val text = legacy.readText()
                    val balMatch = Regex("\"balance\":\\s*(\\d+)").find(text)
                    if (balMatch != null) balance = balMatch.groupValues[1].toInt()
                    val unlMatch = Regex("\"unlocked\":\\s*\\[([0-9,\\s]*)\\]").find(text)
                    if (unlMatch != null) {
                        unlMatch.groupValues[1].split(",").mapNotNull { it.trim().toIntOrNull() }.forEach {
                            unlockedVariants.add(it)
                        }
                    }
                }
                save()
            }
        } catch (e: Exception) {
            LOGGER.warn("Failed to load nexgems data: {}", e.message)
        }
    }

    private fun save() {
        try {
            val file = getSaveFile()
            file.parentFile?.mkdirs()
            val unlockedArray = unlockedVariants.joinToString(",") { it.toString() }
            val json = "{\"balance\":$balance,\"unlocked\":[$unlockedArray]}"
            file.writeText(json)
        } catch (e: Exception) {
            LOGGER.warn("Failed to save nexgems data: {}", e.message)
        }
    }

    fun hasEnough(gems: Int): Boolean {
        val galaBal = GalaAccountService.account?.balance
        if (galaBal != null) balance = galaBal
        return balance >= gems
    }

    fun deduct(gems: Int): Boolean {
        val galaBal = GalaAccountService.account?.balance
        if (galaBal != null) balance = galaBal
        if (balance >= gems) {
            balance -= gems
            GalaAccountService.updateBalance(balance)
            save()
            return true
        }
        return false
    }

    fun credit(gems: Int) {
        val galaBal = GalaAccountService.account?.balance
        if (galaBal != null) balance = galaBal
        balance += gems
        GalaAccountService.updateBalance(balance)
        save()
    }

    fun unlock(variantId: Int) {
        unlockedVariants.add(variantId)
        save()
    }

    fun isUnlocked(variantId: Int): Boolean = unlockedVariants.contains(variantId)

    fun unlockedIds(): Set<Int> = unlockedVariants.toSet()

    fun openModal(required: Int = 0, itemName: String = "") {
        modalRequiredGems = required
        modalItemName = itemName
        selectedCheckoutTier = null
        isWaitingPayment = false
        activeCheckoutTier = null
        statusMessage = ""
        errorMessage = null
        modalOpen = true
    }

    fun closeModal() {
        modalOpen = false
        selectedCheckoutTier = null
        isWaitingPayment = false
        activeCheckoutTier = null
        pollJob?.cancel()
        pollJob = null
    }

    fun startCheckout(tier: NexGemsTier) {
        val galaAcc = GalaAccountService.account
        if (!GalaAccountService.isSignedIn || galaAcc == null || galaAcc.username.isBlank()) {
            errorMessage = "Please sign in to your Gala Account first so your NexGems can be linked!"
            statusMessage = ""
            isWaitingPayment = false
            GalaAccountService.startBrowserLogin()
            return
        }

        activeCheckoutTier = tier
        isWaitingPayment = true
        statusMessage = "Connecting to PayNow checkout..."
        errorMessage = null

        val username = galaAcc.username.trim()
        val slug = tier.id.replace("_", "-")
        val playerUuid = ClientPlatform.localPlayerUuid().toString()

        PolyPlusClient.SCOPE.launch(Dispatchers.IO) {
            var checkoutUrl = "https://galaclient.com/store"
            try {
                val uri = URI("https://galaclient.com/api/paynow/create-checkout")
                val conn = (uri.toURL().openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                    connectTimeout = 6000
                    readTimeout = 6000
                }
                val payload = """{"username":"$username","galaUsername":"$username","galaAccountCheckout":true,"slug":"$slug","edition":"java","return_url":"https://galaclient.com/store/?n=paid","cancel_url":"https://galaclient.com/store"}"""
                conn.outputStream.use { it.write(payload.toByteArray()) }
                if (conn.responseCode in 200..299) {
                    val resp = conn.inputStream.bufferedReader().use { it.readText() }
                    val urlMatch = Regex("\"url\":\\s*\"([^\"]+)\"").find(resp)
                    if (urlMatch != null) {
                        checkoutUrl = urlMatch.groupValues[1]
                    }
                }
            } catch (e: Exception) {
                LOGGER.warn("Direct PayNow checkout endpoint fallback: {}", e.message)
            }
            ClientPlatform.openUri(checkoutUrl)
            statusMessage = "Complete payment in the PayNow checkout window. Your NexGems will update automatically."
            startPollingBalance(tier, username)
        }
    }

    private fun startPollingBalance(tier: NexGemsTier, galaUsername: String) {
        pollJob?.cancel()
        val initialBalance = balance
        pollJob = PolyPlusClient.SCOPE.launch(Dispatchers.IO) {
            val startTime = System.currentTimeMillis()
            val timeoutMs = 180_000L // 3 minutes polling timeout
            while (isActive && System.currentTimeMillis() - startTime < timeoutMs) {
                delay(3000L)
                try {
                    val encoded = URLEncoder.encode(galaUsername, "UTF-8")
                    val uri = URI("https://galaclient.com/api/account/nexgems/$encoded")
                    val conn = (uri.toURL().openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 4000
                        readTimeout = 4000
                    }
                    if (conn.responseCode in 200..299) {
                        val body = conn.inputStream.bufferedReader().use { it.readText() }
                        val match = Regex("\"nexgems\":\\s*(\\d+)").find(body)
                            ?: Regex("\"gems\":\\s*(\\d+)").find(body)
                            ?: Regex("\"balance\":\\s*(\\d+)").find(body)
                        if (match != null) {
                            val serverBalance = match.groupValues[1].toInt()
                            if (serverBalance > initialBalance || serverBalance >= initialBalance + tier.gems) {
                                balance = serverBalance
                                GalaAccountService.updateBalance(serverBalance)
                                save()
                                statusMessage = "Payment complete! Deposited ${tier.gems} NexGems."
                                delay(2000L)
                                isWaitingPayment = false
                                activeCheckoutTier = null
                                break
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    LOGGER.debug("Polling balance check: {}", e.message)
                }
            }
        }
    }

    data class PurchaseItemPayload(
        val itemId: Int,
        val variantId: Int,
        val groupId: Int? = null,
        val name: String? = null,
        val priceGems: Int = 0,
    )

    data class PurchaseResponse(
        val balance: Int,
        val unlockedIds: Set<Int>,
        val message: String,
    )

    class InsufficientGemsException(val requiredGems: Int, message: String) : Exception(message)

    suspend fun purchaseItems(
        items: List<PurchaseItemPayload>,
        bundleId: Int? = null,
        bundleVariantIds: List<Int> = emptyList(),
        fallbackCostGems: Int = 0,
        label: String = "",
    ): Result<PurchaseResponse> = withContext(Dispatchers.IO) {
        val galaAcc = GalaAccountService.account
        val token = galaAcc?.token?.trim()
        if (!GalaAccountService.isSignedIn || galaAcc == null || galaAcc.username.isBlank() || token.isNullOrBlank()) {
            return@withContext Result.failure(IllegalStateException("Please sign in to your Gala Account first."))
        }
        runCatching {
            val endpoint = if (bundleId != null) "${PolyPlusConfig.apiUrl}/store/buy-bundle" else "${PolyPlusConfig.apiUrl}/store/buy-item"
            val conn = (URI(endpoint).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("X-Gala-User", galaAcc.username.trim())
                setRequestProperty("X-Gala-Token", token)
                setRequestProperty("Authorization", "Bearer $token")
                doOutput = true
                connectTimeout = 8000
                readTimeout = 8000
            }
            val safeLabel = label.replace("\\", "\\\\").replace("\"", "\\\"")
            val payload = when {
                bundleId != null -> {
                    val vArr = bundleVariantIds.joinToString(",")
                    """{"bundleId":$bundleId,"variantIds":[$vArr],"priceGems":$fallbackCostGems,"name":"$safeLabel"}"""
                }
                items.size == 1 -> {
                    val it = items[0]
                    val n = (it.name ?: label).replace("\\", "\\\\").replace("\"", "\\\"")
                    """{"itemId":${it.itemId},"variantId":${it.variantId},"priceGems":${it.priceGems},"name":"$n"}"""
                }
                else -> {
                    val arr = items.joinToString(",") { it ->
                        val n = (it.name ?: "").replace("\\", "\\\\").replace("\"", "\\\"")
                        val gPart = it.groupId?.let { g -> ""","groupId":$g""" } ?: ""
                        """{"itemId":${it.itemId},"variantId":${it.variantId}$gPart,"priceGems":${it.priceGems},"name":"$n"}"""
                    }
                    """{"items":[$arr],"priceGems":$fallbackCostGems,"name":"$safeLabel"}"""
                }
            }
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val respText = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            val obj = runCatching { Json.parseToJsonElement(respText).jsonObject }.getOrNull()
            val ok = (obj?.get("success")?.jsonPrimitive?.booleanOrNull == true) ||
                (obj?.get("ok")?.jsonPrimitive?.booleanOrNull == true)
            if (code !in 200..299 || !ok) {
                val errMsg = obj?.get("error")?.jsonPrimitive?.contentOrNull ?: "Purchase failed (HTTP $code)"
                val required = obj?.get("required")?.jsonPrimitive?.intOrNull
                val serverBal = obj?.get("balance")?.jsonPrimitive?.intOrNull
                if (serverBal != null) {
                    ClientPlatform.runOnMain { syncServerBalance(serverBal) }
                }
                if (required != null) {
                    throw InsufficientGemsException(required, errMsg)
                }
                throw IllegalStateException(errMsg)
            }
            val newBalance = obj?.get("balance")?.jsonPrimitive?.intOrNull ?: balance
            val unlocked = obj?.get("ownedCosmetics")?.jsonArray
                ?.mapNotNull { it.jsonPrimitive.intOrNull }?.toSet().orEmpty() +
                items.map { it.variantId }
            val msg = obj?.get("message")?.jsonPrimitive?.contentOrNull ?: "Purchased $label!"

            ClientPlatform.runOnMain {
                balance = newBalance
                GalaAccountService.updateBalance(newBalance)
                unlocked.forEach { unlockedVariants.add(it) }
                save()
            }
            CosmeticCatalog.refreshPlayer()
            CosmeticService.syncLocalActive()
            PurchaseResponse(newBalance, unlocked, msg)
        }
    }

    fun refreshBalanceNow() {
        val galaUser = GalaAccountService.account?.username?.trim()
        if (galaUser.isNullOrBlank()) return
        PolyPlusClient.SCOPE.launch(Dispatchers.IO) {
            try {
                val encoded = URLEncoder.encode(galaUser, "UTF-8")
                val uri = URI("https://galaclient.com/api/account/nexgems/$encoded")
                val conn = (uri.toURL().openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 4000
                    readTimeout = 4000
                }
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val match = Regex("\"nexgems\":\\s*(\\d+)").find(body)
                        ?: Regex("\"gems\":\\s*(\\d+)").find(body)
                        ?: Regex("\"balance\":\\s*(\\d+)").find(body)
                    if (match != null) {
                        val serverBalance = match.groupValues[1].toInt()
                        balance = serverBalance
                        GalaAccountService.updateBalance(serverBalance)
                        save()
                    }
                }
            } catch (e: Exception) {
                LOGGER.debug("Refresh balance failed: {}", e.message)
            }
        }
    }
}
