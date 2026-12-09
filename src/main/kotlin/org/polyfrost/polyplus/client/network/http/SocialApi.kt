package org.polyfrost.polyplus.client.network.http

import org.polyfrost.polyplus.client.PolyPlusClient
import org.polyfrost.polyplus.client.PolyPlusConfig
import org.polyfrost.polyplus.client.network.http.responses.BlockedPlayer
import org.polyfrost.polyplus.client.network.http.responses.Friend
import org.polyfrost.polyplus.client.network.http.responses.FriendRequest
import org.polyfrost.polyplus.client.social.GalaAccountService
import org.polyfrost.polyplus.client.social.GalaSocialBridge
import org.polyfrost.polyplus.client.utils.runSuspendCatching
import java.net.URLEncoder

object SocialApi {
    private fun enc(value: String): String = URLEncoder.encode(value.trim(), "UTF-8").replace("+", "%20")

    suspend fun friendsPage(cursor: String?): Result<CursorPage<Friend>> {
        return GalaSocialBridge.friendsPage(cursor)
    }

    suspend fun removeFriend(player: String): Result<Unit> = runSuspendCatching {
        check(GalaAccountService.isSignedIn) { "Sign in with your Gala Account first" }
        PolyPlusClient.HTTP.deleteAuthorized("${PolyPlusConfig.apiUrl}/social/friends/${enc(player)}")
        Unit
    }

    suspend fun incomingRequestsPage(cursor: String?): Result<CursorPage<FriendRequest>> =
        if (!GalaAccountService.isSignedIn) Result.success(CursorPage(emptyList(), null))
        else PolyPlusClient.HTTP.pageAuthorized("${PolyPlusConfig.apiUrl}/v1/social/requests/incoming", cursor)

    suspend fun outgoingRequestsPage(cursor: String?): Result<CursorPage<FriendRequest>> =
        if (!GalaAccountService.isSignedIn) Result.success(CursorPage(emptyList(), null))
        else PolyPlusClient.HTTP.pageAuthorized("${PolyPlusConfig.apiUrl}/v1/social/requests/outgoing", cursor)

    suspend fun sendRequest(player: String): Result<FriendRequest?> =
        if (!GalaAccountService.isSignedIn) Result.failure(IllegalStateException("Sign in with your Gala Account first"))
        else PolyPlusClient.HTTP.postBodyAuthorized("${PolyPlusConfig.apiUrl}/social/requests/${enc(player)}")

    suspend fun acceptRequest(id: Int): Result<Unit> = runSuspendCatching {
        check(GalaAccountService.isSignedIn) { "Sign in with your Gala Account first" }
        PolyPlusClient.HTTP.postAuthorized("${PolyPlusConfig.apiUrl}/social/requests/$id/accept")
        Unit
    }

    suspend fun declineRequest(id: Int): Result<Unit> = runSuspendCatching {
        check(GalaAccountService.isSignedIn) { "Sign in with your Gala Account first" }
        PolyPlusClient.HTTP.postAuthorized("${PolyPlusConfig.apiUrl}/social/requests/$id/decline")
        Unit
    }

    suspend fun cancelRequest(id: Int): Result<Unit> = runSuspendCatching {
        check(GalaAccountService.isSignedIn) { "Sign in with your Gala Account first" }
        PolyPlusClient.HTTP.deleteAuthorized("${PolyPlusConfig.apiUrl}/social/requests/$id")
        Unit
    }

    suspend fun blockedPage(cursor: String?): Result<CursorPage<BlockedPlayer>> =
        if (!GalaAccountService.isSignedIn) Result.success(CursorPage(emptyList(), null))
        else PolyPlusClient.HTTP.pageAuthorized("${PolyPlusConfig.apiUrl}/v1/social/blocked", cursor)

    suspend fun block(player: String): Result<Unit> = runSuspendCatching {
        check(GalaAccountService.isSignedIn) { "Sign in with your Gala Account first" }
        PolyPlusClient.HTTP.postAuthorized("${PolyPlusConfig.apiUrl}/social/blocked/${enc(player)}")
        Unit
    }

    suspend fun unblock(player: String): Result<Unit> = runSuspendCatching {
        check(GalaAccountService.isSignedIn) { "Sign in with your Gala Account first" }
        PolyPlusClient.HTTP.deleteAuthorized("${PolyPlusConfig.apiUrl}/social/blocked/${enc(player)}")
        Unit
    }
}
