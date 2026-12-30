package com.example.network

import com.example.data.GatewaySettings
import com.example.data.SettingsRepo
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject

data class ExtraApi(val name: String, val url: String, val token: String, val enabled: Boolean = true, val appKey: String = "") {
    override fun toString(): String = "ExtraApi(name=$name, url=$url, enabled=$enabled)"

    companion object {
        fun parse(raw: String): List<ExtraApi> = runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { arr.getJSONObject(it).run { ExtraApi(getString("name"), getString("url"), getString("token"), optBoolean("enabled", true), optString("appKey", "")) } }
        }.getOrDefault(emptyList())

        fun serialize(list: List<ExtraApi>): String = JSONArray(
            list.map { JSONObject().put("name", it.name).put("url", it.url).put("token", it.token).put("enabled", it.enabled).put("appKey", it.appKey) }
        ).toString()
    }
}

/** Orders of extra APIs are stored as "name~publicId"; the main API keeps the plain publicId. */
object MultiGateway {
    fun apiNameOf(publicId: String?): String =
        if (publicId != null && '~' in publicId) publicId.substringBefore('~') else ""

    /** Longest match window among the main and enabled extra APIs. */
    fun maxWindowHours(settings: GatewaySettings, repo: SettingsRepo, mainHours: Int): Int =
        ExtraApi.parse(settings.extraApisRaw).filter { it.enabled }
            .mapNotNull { repo.apiWindowHours(it.name) }
            .fold(mainHours) { a, b -> maxOf(a, b) }

    // All-or-nothing: a partial list would delete orders and hide same-amount ambiguity.
    suspend fun fetchPendingItems(settings: GatewaySettings, repo: SettingsRepo): PendingFetchResult {
        val main = GatewayApiClient.fetchPendingItems(settings.endpointUrl, settings.gatewayToken, appKey = settings.appKey)
        // The same panel listed twice would duplicate every order and make each deposit ambiguous.
        val mainBase = GatewayApiClient.extractBasePanelUrl(settings.endpointUrl).lowercase()
        val extras = ExtraApi.parse(settings.extraApisRaw).filter { it.enabled }
            .distinctBy { GatewayApiClient.extractBasePanelUrl(it.url).lowercase() }
            .filter { GatewayApiClient.extractBasePanelUrl(it.url).lowercase() != mainBase }
        if (main is PendingFetchResult.Success) {
            repo.saveApiMeta("", main.clockOffsetMs, main.matchWindowHours, main.autoMaxToman)
        }
        if (extras.isEmpty()) return main
        if (main !is PendingFetchResult.Success) {
            return if (main is PendingFetchResult.NotFound404FallbackToSmsIn)
                PendingFetchResult.RetryableError(404, main.message) else main
        }
        val items = main.items.toMutableList()
        val results = coroutineScope {
            extras.map { api ->
                async { api to GatewayApiClient.fetchPendingItems(api.url, api.token, trackHealth = false, appKey = api.appKey) }
            }.awaitAll()
        }
        for ((api, res) in results) {
            if (res !is PendingFetchResult.Success) {
                val why = when (res) {
                    is PendingFetchResult.Unauthorized401 -> res.message
                    is PendingFetchResult.NotFound404FallbackToSmsIn -> res.message
                    is PendingFetchResult.PermanentError -> res.message
                    is PendingFetchResult.RetryableError -> res.message
                    else -> ""
                }
                return PendingFetchResult.RetryableError(null, "خطا در دریافت سفارش‌های «${api.name}»: $why")
            }
            repo.saveApiMeta(api.name, res.clockOffsetMs, res.matchWindowHours, res.autoMaxToman)
            // Express order times on the main server's clock, which the matcher uses.
            val diff = main.clockOffsetMs - res.clockOffsetMs
            items += res.items.map { it.copy(publicId = "${api.name}~${it.publicId}", at = it.at + diff) }
        }
        return main.copy(items = items)
    }

    suspend fun sendApproveRequest(
        settings: GatewaySettings, repo: SettingsRepo, kind: String, publicId: String, fingerprint: String,
        amountMinor: Long, bank: String, rawSms: String, smsReceivedMs: Long, tsMs: Long, manual: Boolean
    ): ApproveResult {
        val name = if ('~' in publicId) publicId.substringBefore('~') else null
        val api = name?.let { n -> ExtraApi.parse(settings.extraApisRaw).find { it.name == n && it.enabled } }
        if (name != null && api == null) {
            return ApproveResult.Conflict409("اتصال «$name» حذف یا خاموش شده است")
        }
        // Re-align timestamps to the clock of the target server.
        val now = System.currentTimeMillis()
        val shift = name?.let { repo.apiClockOffsetMs(it) }?.let { now + it - tsMs } ?: 0L
        val result = GatewayApiClient.sendApproveRequest(
            endpointUrl = api?.url ?: settings.endpointUrl,
            token = api?.token ?: settings.gatewayToken,
            kind = kind,
            publicId = if (name == null) publicId else publicId.substringAfter('~'),
            fingerprint = fingerprint, amountMinor = amountMinor, bank = bank, rawSms = rawSms,
            smsReceivedMs = smsReceivedMs + shift, tsMs = tsMs + shift, manual = manual,
            appKey = if (api != null) api.appKey else settings.appKey
        )
        // Never fall back to the main server's /sms-in for another server's order.
        // An extra server's bad token must not be reported as the main token failing.
        return when {
            api != null && result is ApproveResult.NotFound404FallbackToSmsIn ->
                ApproveResult.RetryableError(404, "«$name»: ${result.message}")
            api != null && result is ApproveResult.Unauthorized401 ->
                ApproveResult.RetryableError(401, "توکن «$name» نامعتبر است")
            else -> result
        }
    }
}
