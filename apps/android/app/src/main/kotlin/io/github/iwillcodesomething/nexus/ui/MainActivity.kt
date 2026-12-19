package io.github.iwillcodesomething.nexus.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.iwillcodesomething.nexus.service.NexusService

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { NexusTheme { Surface(Modifier.fillMaxSize()) { Home() } } }
    }
}

@Composable
private fun NexusTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val accent = Color(0xFF0A84FF)
    MaterialTheme(
        colorScheme = if (dark) darkColorScheme(primary = accent, background = Color.Black, surface = Color.Black)
        else lightColorScheme(primary = accent, background = Color(0xFFF2F2F7), surface = Color(0xFFF2F2F7)),
        content = content,
    )
}

@Composable
private fun Home(vm: PairingViewModel = viewModel()) {
    val context = LocalContext.current
    val hasMac by vm.hasMac.collectAsState()
    val ui by vm.ui.collectAsState()
    val link by NexusService.link.collectAsState()
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (vm.hasMac.value) NexusService.start(context)
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Nexus", fontSize = 34.sp, fontWeight = FontWeight.Bold)
        when (val state = ui) {
            PairingUi.Scanning -> ScanCard(onResult = vm::onQr, onCancel = vm::reset)
            is PairingUi.ConfirmCode -> CodeCard(state)
            is PairingUi.Working -> InfoCard(state.text)
            is PairingUi.Failed -> InfoCard(state.text, action = "Tamam", onAction = vm::reset)
            is PairingUi.Done -> InfoCard("${state.macName} ile eşleşildi.", action = "Tamam", onAction = vm::reset)
            PairingUi.Idle -> if (hasMac) {
                MacCard(vm.macName ?: "Mac", link.text, link.connected, onUnpair = vm::unpair)
                BatteryCard()
            } else {
                PairCard(vm)
            }
        }
    }
}

@Composable
private fun Section(content: @Composable () -> Unit) {
    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }
}

@Composable
private fun MacCard(name: String, status: String, connected: Boolean, onUnpair: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    Section {
        Text(name, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(status, color = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        if (confirm) {
            Text("Eşleşme bu telefondan silinecek. Mac'te de \"Eşleşmeyi kaldır\" demen gerekir.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { confirm = false }) { Text("Vazgeç") }
                Button(onClick = { confirm = false; onUnpair() }) { Text("Kaldır") }
            }
        } else {
            TextButton(onClick = { confirm = true }) { Text("Eşleşmeyi kaldır") }
        }
    }
}

@Composable
private fun PairCard(vm: PairingViewModel) {
    val nearby by vm.nearby.collectAsState()
    val context = LocalContext.current
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) vm.scan() }
    DisposableEffect(Unit) { vm.startDiscovery(); onDispose { vm.stopDiscovery() } }
    Section {
        Text("Mac'e bağlan", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text("Mac'teki Nexus menüsünden \"Yeni cihaz eşle\"yi aç, sonra QR kodu okut.")
        Button(onClick = {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) vm.scan()
            else camera.launch(Manifest.permission.CAMERA)
        }, modifier = Modifier.fillMaxWidth()) { Text("QR kodu okut") }
    }
    // Eşleşme modundakiler önce; mod işareti geç güncellenebildiği için hepsi gösterilir.
    val pairable = nearby.sortedByDescending { it.pairingMode }
    Section {
        Text("Yakındaki Mac'ler", fontWeight = FontWeight.SemiBold)
        if (pairable.isEmpty()) {
            Text("Yakında Nexus açık bir Mac görünmüyor. İki cihaz aynı Wi-Fi'da (ya da telefonun hotspot'unda) olmalı.",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        pairable.forEach { mac ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { vm.pairWithCode(mac) }.padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Mac · ${mac.id16.take(6)}")
                    Text(if (mac.pairingMode) "6 haneli kodla eşleş" else "Önce Mac'te \"Yeni cihaz eşle\"yi aç",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("›", fontSize = 22.sp)
            }
        }
    }
}

@Composable
private fun ScanCard(onResult: (String) -> Unit, onCancel: () -> Unit) {
    Section {
        Text("Mac'teki QR kodunu çerçeveye al")
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp))) { QrScanner(Modifier.fillMaxSize(), onResult) }
        OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Vazgeç") }
    }
}

@Composable
private fun CodeCard(state: PairingUi.ConfirmCode) {
    Section {
        Text("${state.macName} ekranındaki kodla karşılaştır")
        Text(state.code.chunked(3).joinToString(" "), fontSize = 44.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
        Text("İki ekranda da aynı kod görünüyorsa iki tarafta da \"Aynı\"ya bas.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { state.answer.complete(false) }, modifier = Modifier.weight(1f)) { Text("Farklı") }
            Button(onClick = { state.answer.complete(true) }, modifier = Modifier.weight(1f)) { Text("Aynı") }
        }
    }
}

@Composable
private fun InfoCard(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Section {
        Text(text)
        if (action != null) Button(onClick = onAction) { Text(action) }
    }
}

/** Samsung pil yönetimi rehberi (DECISIONS K-10). */
@Composable
private fun BatteryCard() {
    val context = LocalContext.current
    val pm = context.getSystemService(PowerManager::class.java)
    var ignoring by remember { mutableStateOf(pm.isIgnoringBatteryOptimizations(context.packageName)) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        ignoring = pm.isIgnoringBatteryOptimizations(context.packageName)
    }
    Section {
        Text("Arka planda kopmaması için", fontWeight = FontWeight.SemiBold)
        if (!ignoring) {
            Text("Pil kısıtlamasını kaldır, yoksa ekran kapanınca bağlantı kopabilir.")
            Button(onClick = {
                @Suppress("BatteryLife")
                request.launch(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")))
            }) { Text("Kısıtlamayı kaldır") }
        } else {
            Text("Pil kısıtlaması kapalı.", color = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(4.dp))
        Text("Galaxy'de ayrıca: Ayarlar › Pil › Arka plan kullanım sınırları › Hiç uyumayan uygulamalar › Nexus'u ekle.",
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
