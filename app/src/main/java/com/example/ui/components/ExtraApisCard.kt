package com.example.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.network.PendingFetchResult
import kotlinx.coroutines.launch
import com.example.data.SettingsRepo
import com.example.network.ExtraApi
import com.example.network.GatewayApiClient

@Composable
fun ExtraApisCard() {
    val context = LocalContext.current
    val repo = remember { SettingsRepo.getInstance(context) }
    var apis by remember { mutableStateOf(ExtraApi.parse(repo.readSettings().extraApisRaw)) }
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var appKey by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    val scope = rememberCoroutineScope()
    var testResult by remember { mutableStateOf<String?>(null) }
    var showForm by remember { mutableStateOf(false) }

    fun save(list: List<ExtraApi>) {
        repo.setExtraApisRaw(ExtraApi.serialize(list))
        apis = list
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("درگاه‌های اضافه", style = MaterialTheme.typography.titleMedium)
            if (apis.isEmpty()) Text("هنوز درگاه دومی اضافه نشده است.", style = MaterialTheme.typography.bodySmall)
            apis.forEach { api ->
                HorizontalDivider()
                Text(api.name, style = MaterialTheme.typography.titleSmall)
                Text(api.url, style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(api.enabled, { on -> save(apis.map { if (it.name == api.name) it.copy(enabled = on) else it }) })
                    Spacer(Modifier.width(8.dp))
                    Text(if (api.enabled) "روشن" else "خاموش", Modifier.weight(1f))
                    TextButton(onClick = {
                        testResult = "در حال تست…"
                        scope.launch {
                            val res = GatewayApiClient.fetchPendingItems(api.url, api.token, trackHealth = false, appKey = api.appKey)
                            testResult = "${api.name}: " + if (res is PendingFetchResult.Success) "متصل، ${res.items.size} سفارش منتظر" else when (res) {
                                is PendingFetchResult.Unauthorized401 -> res.message
                                is PendingFetchResult.NotFound404FallbackToSmsIn -> "این سرور /sms-pending ندارد"
                                is PendingFetchResult.PermanentError -> res.message
                                is PendingFetchResult.RetryableError -> res.message
                                else -> "ناموفق"
                            }
                        }
                    }) { Text("تست") }
                    TextButton(onClick = { save(apis - api) }) { Text("حذف") }
                }
            }
            testResult?.let { Text(it) }
            HorizontalDivider()
            TextButton(onClick = { showForm = !showForm; error = null }) {
                Text(if (showForm) "بستن فرم" else "+ افزودن درگاه")
            }
            if (showForm) {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("نام (مثلاً فروشگاه ۲)") }, singleLine = true)
                OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("آدرس API") }, singleLine = true)
                OutlinedTextField(token, { token = it }, Modifier.fillMaxWidth(), label = { Text("توکن") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation())
                AppKeyField(appKey, { appKey = it }, GatewayApiClient.validateAppKey(appKey, token))
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Button(onClick = {
                    val n = name.replace("~", "").trim()
                    error = when {
                        n.isEmpty() || apis.any { it.name == n } -> "نام خالی یا تکراری است"
                        (apis.map { it.url } + repo.readSettings().endpointUrl).any {
                            GatewayApiClient.extractBasePanelUrl(it).equals(GatewayApiClient.extractBasePanelUrl(url), ignoreCase = true)
                        } -> "این آدرس قبلاً ثبت شده است"
                        else -> GatewayApiClient.validateInputConfig(url, token) ?: GatewayApiClient.validateAppKey(appKey, token)
                    }
                    if (error == null) {
                        save(apis + ExtraApi(n, GatewayApiClient.cleanCredentialString(url), GatewayApiClient.cleanCredentialString(token), appKey = appKey.trim()))
                        name = ""; url = ""; token = ""; appKey = ""; showForm = false
                    }
                }) { Text("افزودن") }
            }
        }
    }
}
