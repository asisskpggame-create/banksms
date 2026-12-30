package com.example.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.network.GatewayProbe
import com.example.network.GatewayStatus
import kotlinx.coroutines.launch

@Composable
fun GatewaysStatusCard(mainUrl: String, mainToken: String, extraApisRaw: String, mainAppKey: String = "") {
    var results by remember(mainUrl, mainToken, extraApisRaw, mainAppKey) { mutableStateOf<List<GatewayStatus>>(emptyList()) }
    var testing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    suspend fun run() {
        testing = true
        try {
            results = GatewayProbe.testAll(mainUrl, mainToken, extraApisRaw, mainAppKey)
        } finally {
            testing = false
        }
    }

    LaunchedEffect(mainUrl, mainToken, extraApisRaw, mainAppKey) { run() }

    Card(Modifier.fillMaxWidth().testTag("gateways_status_card")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                if (results.isEmpty()) "در حال تست درگاه‌ها…" else GatewayProbe.summary(results),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            results.forEach { gateway ->
                val color = if (gateway.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (gateway.ok) Icons.Default.CheckCircle else Icons.Default.Error,
                        contentDescription = if (gateway.ok) "متصل" else "قطع",
                        tint = color
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${gateway.name} • ${gateway.host}", style = MaterialTheme.typography.bodyMedium)
                        Text(gateway.detail, style = MaterialTheme.typography.bodySmall, color = color)
                    }
                }
            }
            if (results.size > 1 && results.any { !it.ok }) {
                Text(
                    "تا وقتی یک درگاه فعال قطع است، تأیید خودکار برای همه متوقف می‌ماند. آن را درست یا خاموش کنید.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Button(
                onClick = { scope.launch { run() } },
                enabled = !testing,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (testing) "در حال تست…" else "تست همهٔ درگاه‌ها") }
        }
    }
}
