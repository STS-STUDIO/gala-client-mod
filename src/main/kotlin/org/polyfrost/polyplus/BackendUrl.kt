package org.polyfrost.polyplus

enum class BackendUrl(private val defaultUrl: String) {
    PRODUCTION("https://galaclient.com/api"),
    STAGING("https://staging.galaclient.com/api"),
    LOCAL("http://localhost:8080");

    val url: String get() = OVERRIDE ?: defaultUrl

    override fun toString(): String {
        return url
    }

    companion object {
        private val OVERRIDE: String? =
            System.getProperty("polyplus.apiUrl")?.trim()?.takeIf { it.isNotEmpty() }?.trimEnd('/')
    }
}
