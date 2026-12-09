package org.polyfrost.polyplus.client.cosmetics

import org.polyfrost.polyplus.libs.ktor.client.plugins.ClientRequestException
import org.polyfrost.polyplus.libs.ktor.client.request.setBody
import org.polyfrost.polyplus.libs.ktor.http.ContentType
import org.polyfrost.polyplus.libs.ktor.http.HttpStatusCode
import org.polyfrost.polyplus.libs.ktor.http.contentType
import org.apache.logging.log4j.LogManager
import org.polyfrost.polyplus.client.PolyPlusClient
import org.polyfrost.polyplus.client.PolyPlusConfig
import org.polyfrost.polyplus.client.network.http.getBodyAuthorized
import org.polyfrost.polyplus.client.network.http.postBodyAuthorized
import org.polyfrost.polyplus.client.network.http.responses.CreateCheckoutRequest
import org.polyfrost.polyplus.client.network.http.responses.CreateCheckoutResponse
import org.polyfrost.polyplus.client.network.http.responses.TransactionInfo
import org.polyfrost.polyplus.client.network.http.responses.TransactionsResponse
import org.polyfrost.polyplus.client.social.GalaAccountService
import org.polyfrost.polyplus.client.utils.ClientPlatform
import java.net.URLEncoder

object BillingService {
    private val LOGGER = LogManager.getLogger()

    class AlreadyOwnedException(message: String) : Exception(message)

    enum class CheckoutOutcome { Opened, Completed }

    private fun requireGalaUsername(): String? {
        val u = GalaAccountService.account?.username?.trim()
        return if (GalaAccountService.isSignedIn && !u.isNullOrBlank()) u else null
    }

    private fun storeCheckoutUrl(galaUser: String, productIds: List<String>): String {
        val encUser = URLEncoder.encode(galaUser, "UTF-8")
        val encProducts = URLEncoder.encode(productIds.joinToString(","), "UTF-8")
        return "https://store.galaclient.com/checkout?username=$encUser&products=$encProducts"
    }

    suspend fun createCheckout(productIds: List<String>): Result<CreateCheckoutResponse> {
        val products = productIds.filter { it.isNotBlank() }
        if (products.isEmpty()) {
            return Result.failure(IllegalArgumentException("Nothing to check out"))
        }
        val galaUser = requireGalaUsername() ?: run {
            GalaAccountService.startBrowserLogin()
            return Result.failure(IllegalStateException("Please sign in to your Gala Account first."))
        }
        val galaToken = GalaAccountService.account?.token?.trim()
        val result = PolyPlusClient.HTTP.postBodyAuthorized<CreateCheckoutResponse>(
            "${PolyPlusConfig.apiUrl}/v1/checkout/create",
        ) {
            contentType(ContentType.Application.Json)
            headers.append("X-Gala-User", galaUser)
            if (!galaToken.isNullOrBlank()) {
                headers.append("X-Gala-Token", galaToken)
            }
            setBody(CreateCheckoutRequest(player = galaUser, products = products, buyer = galaUser))
        }

        val error = result.exceptionOrNull() ?: return result
        alreadyOwned(error)?.let { message ->
            LOGGER.info("Checkout refused by the backend: {}", message)
            return Result.failure(AlreadyOwnedException(message))
        }
        LOGGER.error("Failed to create checkout", error)
        return result
    }

    private fun alreadyOwned(error: Throwable): String? {
        val conflict = error as? ClientRequestException ?: return null
        if (conflict.response.status != HttpStatusCode.Conflict) return null
        return conflict.message.substringAfter("Text: \"", "").substringBeforeLast('"')
            .takeIf { it.isNotBlank() }
            ?: "You already own this item."
    }

    suspend fun checkoutAndOpen(productIds: List<String>): Result<CheckoutOutcome> {
        val galaUser = requireGalaUsername() ?: run {
            GalaAccountService.startBrowserLogin()
            return Result.failure(IllegalStateException("Sign in with your Gala account first."))
        }
        return createCheckout(productIds).fold(
            onSuccess = { response ->
                if (response.completed) {
                    PolyPlusClient.refreshCosmetics()
                    Result.success(CheckoutOutcome.Completed)
                } else {
                    val targetUrl = if (response.url.isBlank() || response.url.contains("polyfrost")) {
                        storeCheckoutUrl(galaUser, productIds)
                    } else {
                        response.url
                    }
                    ClientPlatform.openUri(targetUrl)
                    Result.success(CheckoutOutcome.Opened)
                }
            },
            onFailure = { error ->
                if (error is AlreadyOwnedException) {
                    Result.failure(error)
                } else {
                    ClientPlatform.openUri(storeCheckoutUrl(galaUser, productIds))
                    Result.success(CheckoutOutcome.Opened)
                }
            }
        )
    }

    suspend fun fetchTransactions(): Result<List<TransactionInfo>> =
        PolyPlusClient.HTTP
            .getBodyAuthorized<TransactionsResponse>("${PolyPlusConfig.apiUrl}/transactions/player")
            .map { it.transactions.sortedByDescending { tx -> tx.id } }
            .onFailure { LOGGER.error("Failed to fetch transactions", it) }
}
