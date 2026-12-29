package com.example.network

import com.example.data.GatewaySettings
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

data class ExtraApi(val name: String, val url: String, val token: String, val enabled: Boolean = true) {
    companion object {
        fun parse(raw: String): List<ExtraApi> = runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { arr.getJSONObject(it).run { ExtraApi(getString("name"), getString("url"), getString("token"), optBoolean("enabled", true)) } }
        }.getOrDefault(emptyList())

        fun serialize(list: List<ExtraApi>): String = JSONArray(
            list.map { JSONObject().put("name", it.name).put("url", it.url).put("token", it.token).put("enabled", it.enabled) }
        ).toString()
    }
}

/** Orders of extra APIs are stored as "name~publicId"; the main API keeps the plain publicId. */
object MultiGateway {
    private val offsets = ConcurrentHashMap<String, Long>()

    // All-or-nothing: a partial list would delete orders and hide same-amount ambiguity.
    suspend fun fetchPendingItems(settings: GatewaySettings): PendingFetchResult {
        val main = GatewayApiClient.fetchPendingItems(settings.endpointUrl, settings.gatewayToken)
        val extras = ExtraApi.parse(settings.extraApisRaw).filter { it.enabled }
        if (extras.isEmpty()) return main
        if (main !is PendingFetchResult.Success) {
            return if (main is PendingFetchResult.NotFound404FallbackToSmsIn)
                PendingFetchResult.RetryableError(404, main.message) else main
        }
        val items = main.items.toMutableList()
        for (api in extras) {
            val res = GatewayApiClient.fetchPendingItems(api.url, api.token)
            if (res !is PendingFetchResult.Success) {
                return PendingFetchResult.RetryableError(null, "خطا در دریافت سفارش‌های «${api.name}»")
            }
            offsets[api.name] = res.clockOffsetMs
            // Express order times on the main server's clock, which the matcher uses.
            val diff = main.clockOffsetMs - res.clockOffsetMs
            items += res.items.map { it.copy(publicId = "${api.name}~${it.publicId}", at = it.at + diff) }
        }
        return main.copy(items = items)
    }

    suspend fun sendApproveRequest(
        settings: GatewaySettings, kind: String, publicId: String, fingerprint: String,
        amountMinor: Long, bank: String, rawSms: String, smsReceivedMs: Long, tsMs: Long, manual: Boolean
    ): ApproveResult {
        val name = if ('~' in publicId) publicId.substringBefore('~') else null
        val api = name?.let { n -> ExtraApi.parse(settings.extraApisRaw).find { it.name == n && it.enabled } }
        if (name != null && api == null) {
            return ApproveResult.Conflict409("اتصال «$name» حذف یا خاموش شده است")
        }
        // Re-align timestamps to the clock of the target server.
        val now = System.currentTimeMillis()
        val shift = name?.let { offsets[it] }?.let { now + it - tsMs } ?: 0L
        val result = GatewayApiClient.sendApproveRequest(
            endpointUrl = api?.url ?: settings.endpointUrl,
            token = api?.token ?: settings.gatewayToken,
            kind = kind,
            publicId = if (name == null) publicId else publicId.substringAfter('~'),
            fingerprint = fingerprint, amountMinor = amountMinor, bank = bank, rawSms = rawSms,
            smsReceivedMs = smsReceivedMs + shift, tsMs = tsMs + shift, manual = manual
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
