package com.example.network

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

data class GatewayStatus(
    val name: String,
    val host: String,
    val ok: Boolean,
    val detail: String
)

/** Tests the main gateway and every enabled extra API, each one independently. */
object GatewayProbe {
    const val MAIN_NAME = "درگاه اصلی"

    fun hostOf(url: String): String =
        GatewayApiClient.extractBasePanelUrl(url).substringAfter("://").substringBefore('/')

    /** Main first, then enabled extras; a duplicate URL is skipped, same as MultiGateway does. */
    fun targets(mainUrl: String, mainToken: String, extraApisRaw: String, mainAppKey: String = ""): List<ExtraApi> =
        (listOf(ExtraApi(MAIN_NAME, mainUrl, mainToken, appKey = mainAppKey)) + ExtraApi.parse(extraApisRaw).filter { it.enabled })
            .distinctBy { GatewayApiClient.extractBasePanelUrl(it.url).lowercase() }

    fun summary(results: List<GatewayStatus>): String {
        val ok = results.count { it.ok }
        return if (ok == results.size) "هر $ok درگاه متصل است" else "$ok از ${results.size} درگاه متصل است"
    }

    suspend fun testAll(mainUrl: String, mainToken: String, extraApisRaw: String, mainAppKey: String = ""): List<GatewayStatus> =
        coroutineScope {
            targets(mainUrl, mainToken, extraApisRaw, mainAppKey).map { api ->
                async { test(api) }
            }.awaitAll()
        }

    private suspend fun test(api: ExtraApi): GatewayStatus {
        val start = System.currentTimeMillis()
        val res = GatewayApiClient.fetchPendingItems(api.url, api.token, trackHealth = false, appKey = api.appKey)
        val ms = System.currentTimeMillis() - start
        val (ok, detail) = when (res) {
            is PendingFetchResult.Success -> true to "$ms ms • ${res.items.size} سفارش منتظر"
            is PendingFetchResult.Unauthorized401 -> false to res.message
            is PendingFetchResult.NotFound404FallbackToSmsIn -> false to "مسیر /sms-pending پیدا نشد"
            is PendingFetchResult.PermanentError -> false to res.message
            is PendingFetchResult.RetryableError -> false to res.message
        }
        return GatewayStatus(api.name, hostOf(api.url), ok, detail)
    }
}
