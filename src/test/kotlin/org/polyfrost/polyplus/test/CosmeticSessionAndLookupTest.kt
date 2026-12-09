package org.polyfrost.polyplus.test

import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.polyfrost.polyplus.client.cosmetics.requestedDefinitions
import org.polyfrost.polyplus.client.network.eos.EosOidcUnsupportedException
import org.polyfrost.polyplus.client.network.http.responses.BodySlot
import org.polyfrost.polyplus.client.network.http.responses.CosmeticList
import org.polyfrost.polyplus.client.utils.SessionTokens

class CosmeticSessionAndLookupTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `offline and placeholder tokens are not mistaken for Mojang JWTs`() {
        assertFalse(SessionTokens.isLikelyMojangToken(null))
        assertFalse(SessionTokens.isLikelyMojangToken(""))
        assertFalse(SessionTokens.isLikelyMojangToken("0"))
        assertFalse(SessionTokens.isLikelyMojangToken("offline"))
        assertFalse(SessionTokens.isLikelyMojangToken("gala_access_token_1796600000"))
        assertFalse(SessionTokens.isLikelyMojangToken("only.two"))
        assertFalse(SessionTokens.isLikelyMojangToken("too.many.dots.here.now"))
        assertTrue(SessionTokens.isLikelyMojangToken("eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.c2lnbmF0dXJlMTIzNDU2Nzg5MA"))
    }

    @Test
    fun `unsupported OIDC marker exception preserves message`() {
        val ex = EosOidcUnsupportedException("EOS Connect OIDC disabled")
        assertEquals("EOS Connect OIDC disabled", ex.message)
    }

    @Test
    fun `definition lookup accepts tail slot and new cape bundles`() {
        val payload = """
            {
              "cosmetics": [
                {
                  "id": 174,
                  "type": "backpack",
                  "name": "Cat Tail",
                  "allowed_slots": ["tail"],
                  "variants": [
                    { "id": 174, "name": "Cat Tail", "allowed_slots": ["tail"], "hash": "abc", "url": "https://galaclient.com/api/asset/588" }
                  ]
                },
                {
                  "id": 292,
                  "type": "cape",
                  "name": "Dark Matter Cape",
                  "allowed_slots": ["cape"],
                  "variants": [
                    { "id": 292, "name": "Dark Matter Cape", "hash": "def", "url": "https://galaclient.com/api/asset/794" }
                  ]
                }
              ]
            }
        """.trimIndent()

        val list = json.decodeFromString<CosmeticList>(payload)
        val found = requestedDefinitions(list, setOf(174, 292))
        assertEquals(listOf(174, 292), found.map { it.id })
        assertEquals(listOf(BodySlot.Tail), found[0].allowedSlots)
        assertEquals(listOf(BodySlot.Cape), found[1].allowedSlots)
    }
}
