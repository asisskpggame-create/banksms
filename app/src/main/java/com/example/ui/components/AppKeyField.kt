package com.example.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.network.GatewayApiClient

/** Second credential (X-App-Key). Stateless: the caller decides when to save. */
@Composable
fun AppKeyField(value: String, onValueChange: (String) -> Unit, error: String?) {
    var visible by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value, onValueChange, Modifier.fillMaxWidth(),
            label = { Text("کلید اختصاصی برنامه (X-App-Key)") },
            supportingText = { Text(error ?: "همین کلید را در تنظیمات افزونه هم وارد کنید.") },
            isError = error != null,
            singleLine = true,
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { onValueChange(GatewayApiClient.generateAppKey()); visible = true }) { Text("ساخت کلید") }
            TextButton(onClick = { clipboard.setText(AnnotatedString(value)) }, enabled = value.isNotBlank()) { Text("کپی") }
            TextButton(onClick = { visible = !visible }) { Text(if (visible) "مخفی" else "نمایش") }
        }
    }
}
