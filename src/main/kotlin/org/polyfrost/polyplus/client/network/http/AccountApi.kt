// Modified by STS Studio - 2026
package org.polyfrost.polyplus.client.network.http

import org.polyfrost.polyplus.libs.ktor.client.plugins.ClientRequestException
import org.polyfrost.polyplus.libs.ktor.client.plugins.ServerResponseException
import org.polyfrost.polyplus.libs.ktor.client.request.HttpRequestBuilder
import org.polyfrost.polyplus.libs.ktor.client.request.setBody
import org.polyfrost.polyplus.libs.ktor.client.statement.bodyAsText
import org.polyfrost.polyplus.libs.ktor.http.ContentType
import org.polyfrost.polyplus.libs.ktor.http.HttpMethod
import org.polyfrost.polyplus.libs.ktor.http.HttpStatusCode
import org.polyfrost.polyplus.libs.ktor.http.contentType
import org.polyfrost.polyplus.libs.ktor.http.isSuccess
import org.polyfrost.polyplus.client.PolyPlusClient
import org.polyfrost.polyplus.client.PolyPlusConfig
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.polyfrost.polyplus.client.network.http.responses.LinkedAccountInfo
import org.polyfrost.polyplus.client.network.http.responses.PlayerStatus
import org.polyfrost.polyplus.client.network.http.responses.PlayerStatusBody
import org.polyfrost.polyplus.client.network.http.responses.StartLinkResponse
import org.polyfrost.polyplus.client.social.GalaAccountService
import org.polyfrost.polyplus.client.utils.runSuspendCatching
import java.net.URLEncoder

@Serializable
private data class LinkPuidRequest(@SerialName("product_user_id") val productUserId: String)

object AccountApi {
    suspend fun linkPuid(productUserId: String): Result<Unit> = runSuspendCatching {
        PolyPlusClient.HTTP.postAuthorized("${PolyPlusConfig.apiUrl}/account/link-puid") {
            contentType(ContentType.Application.Json)
            setBody(LinkPuidRequest(productUserId))
        }
        Unit
    }

    suspend fun status(): Result<PlayerStatus> =
        PolyPlusClient.HTTP.getBodyAuthorized<PlayerStatusBody>("${PolyPlusConfig.apiUrl}/account/status").map { it.status }

    suspend fun setStatus(status: PlayerStatus): Result<Unit> = runSuspendCatching {
        val response = PolyPlusClient.HTTP.requestAuthorized("${PolyPlusConfig.apiUrl}/account/status", HttpMethod.Put) {
            contentType(ContentType.Application.Json)
            setBody(PlayerStatusBody(status))
        }
        check(response.status.isSuccess()) { "HTTP ${response.status.value}: ${response.bodyAsText()}" }
    }

    private fun HttpRequestBuilder.applyGalaHeaders() {
        val acc = GalaAccountService.account
        val galaUser = acc?.username?.trim()
        if (!galaUser.isNullOrBlank()) {
            headers.append("X-Gala-User", galaUser)
        }
        val token = acc?.token?.trim()
        if (!token.isNullOrBlank()) {
            headers.append("X-Gala-Token", token)
        }
    }

    private fun withGalaQuery(url: String): String {
        val galaUser = GalaAccountService.account?.username?.trim()
        if (galaUser.isNullOrBlank()) return url
        val encoded = URLEncoder.encode(galaUser, "UTF-8")
        val sep = if (url.contains("?")) "&" else "?"
        return "${url}${sep}gala_user=$encoded"
    }

    suspend fun links(): Result<List<LinkedAccountInfo>> =
        PolyPlusClient.HTTP.getBodyAuthorized<List<LinkedAccountInfo>>(withGalaQuery("${PolyPlusConfig.apiUrl}/account/links")) {
            applyGalaHeaders()
        }

    suspend fun startDiscordLink(): Result<String> =
        PolyPlusClient.HTTP.postBodyAuthorized<StartLinkResponse>(withGalaQuery("${PolyPlusConfig.apiUrl}/account/links/discord")) {
            applyGalaHeaders()
        }.map { it.url }

    suspend fun unlink(provider: String): Result<Unit> = runSuspendCatching {
        val response = PolyPlusClient.HTTP.deleteAuthorized(withGalaQuery("${PolyPlusConfig.apiUrl}/account/links/$provider")) {
            applyGalaHeaders()
        }
        if (!response.status.isSuccess() && response.status != HttpStatusCode.NotFound) {
            val text = response.bodyAsText()
            throw if (response.status.value >= 500) ServerResponseException(response, text) else ClientRequestException(response, text)
        }
    }
}
