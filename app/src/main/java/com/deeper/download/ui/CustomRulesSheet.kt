package com.deeper.download.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.deeper.download.R
import com.deeper.download.browser.ProtectionManager
import com.deeper.download.core.invalidRuleLineNumbers

/**
 * The custom-rules editor (Settings → Privacy): the user's own Adblock-syntax
 * rules, validated live line by line, with .txt import/export through the
 * system document pickers. Invalid lines are flagged here and ignored by
 * the filter engine.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomRulesSheet(protection: ProtectionManager, onDismiss: () -> Unit) {
    val c = Deeper.colors
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var text by remember { mutableStateOf(protection.userRulesText()) }
    val invalid = remember(text) { invalidRuleLineNumbers(text) }

    val importError = stringResource(R.string.rules_import_error)
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.onSuccess { loaded ->
                if (loaded != null) text = loaded
            }.onFailure {
                Toast.makeText(context, importError, Toast.LENGTH_LONG).show()
            }
        }
    }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { it.write(text) }
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = c.surface) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.privacy_custom_rules), style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
            Text(stringResource(R.string.rules_hint), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth().height(220.dp),
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, color = c.textPrimary),
                placeholder = { Text("||ads.example.com^") },
            )
            if (invalid.isNotEmpty()) {
                Text(
                    stringResource(R.string.rules_invalid, invalid.joinToString(", ")),
                    style = MaterialTheme.typography.bodySmall,
                    color = c.error,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { importPicker.launch(arrayOf("text/plain")) }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.rules_import))
                }
                OutlinedButton(onClick = { exportPicker.launch("deeper-rules.txt") }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.rules_export))
                }
            }
            Button(
                onClick = { protection.setUserRules(text); onDismiss() },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.rules_save))
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
