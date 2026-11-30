package com.d10ng.qrcode.demo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.d10ng.qrcode.BarcodeFormat
import com.d10ng.qrcode.ScanContract
import com.d10ng.qrcode.ScanOptions
import com.d10ng.qrcode.ScanResult

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                var input by rememberSaveable { mutableStateOf("") }
                var status by rememberSaveable { mutableStateOf("尚未扫描") }
                var scanning by rememberSaveable { mutableStateOf(false) }
                val launcher = rememberLauncherForActivityResult(ScanContract()) { result ->
                    scanning = false
                    status = when (result) {
                        is ScanResult.Success -> {
                            input = result.barcode.rawText
                            "识别成功 · ${result.barcode.format}"
                        }
                        ScanResult.Cancelled -> "已取消，保留原输入"
                        is ScanResult.Failure -> "扫描失败 · ${result.error}"
                    }
                }
                Scaffold { padding ->
                    Column(
                        modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        Text("DLQRCodeUtil", style = MaterialTheme.typography.headlineMedium)
                        Text("1.0.1 · 离线扫码", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it },
                            label = { Text("SN / 扫描内容") },
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            enabled = !scanning,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { scanning = true; launcher.launch(ScanOptions()) },
                        ) { Text("扫描二维码或条形码") }
                        OutlinedButton(
                            enabled = !scanning,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                scanning = true
                                launcher.launch(ScanOptions(formats = setOf(BarcodeFormat.CODE_128)))
                            },
                        ) { Text("仅扫描 Code 128") }
                        SelectionContainer { Text(status) }
                    }
                }
            }
        }
    }
}
