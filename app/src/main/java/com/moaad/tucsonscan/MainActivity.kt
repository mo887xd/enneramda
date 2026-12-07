package com.moaad.tucsonscan

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { TucsonTheme { Surface(Modifier.fillMaxSize(), color = Bg) { ScanScreen() } } }
    }
}

class ScanViewModel : ViewModel() {
    private val obd = ObdClient()
    var status by mutableStateOf("Not connected"); private set
    var connected by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var mil by mutableStateOf<MilStatus?>(null); private set
    var dtcs by mutableStateOf<List<Dtc>?>(null); private set
    var live by mutableStateOf<LiveReadings?>(null); private set
    var liveOn by mutableStateOf(false); private set
    private var liveJob: Job? = null

    private fun launchBusy(block: suspend () -> Unit) {
        viewModelScope.launch {
            busy = true
            try { block() } catch (e: Exception) { status = "Error: ${e.message}" } finally { busy = false }
        }
    }

    private suspend fun scanInternal() {
        status = "Reading codes…"
        mil = obd.milStatus()
        val found = obd.readAll()
        dtcs = found
        status = if (found.isEmpty()) "Connected · no fault codes" else "Connected · ${found.size} code(s) found"
    }

    fun connect(name: String, device: BluetoothDevice) = launchBusy {
        status = "Connecting to $name…"
        obd.connect(device)
        connected = true
        scanInternal()
    }

    fun scan() = launchBusy { scanInternal() }

    fun clear() = launchBusy {
        stopLive()
        status = "Clearing codes…"
        if (obd.clearCodes()) {
            dtcs = null
            mil = obd.milStatus()
            status = "Clear accepted · tap Read codes to confirm"
        } else status = "Clear failed (turn ignition ON, engine off)"
    }

    fun toggleLive() {
        if (liveOn) { stopLive(); return }
        liveOn = true
        liveJob = viewModelScope.launch {
            while (isActive) {
                try { live = obd.readLive() } catch (e: Exception) {
                    status = "Live data stopped: ${e.message}"; liveOn = false; break
                }
                delay(300)
            }
        }
    }

    private fun stopLive() { liveJob?.cancel(); liveOn = false; live = null }

    fun disconnect() {
        viewModelScope.launch {
            stopLive(); obd.close()
            connected = false; status = "Disconnected"; dtcs = null; mil = null
        }
    }

    override fun onCleared() { liveJob?.cancel(); obd.closeNow() }
}

@Composable
fun ParametricHeader(connected: Boolean, status: String) {
    Box(
        Modifier.fillMaxWidth().height(150.dp)
            .background(Brush.verticalGradient(listOf(Navy, Bg)))
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val step = 36.dp.toPx()
            val c = Cyan.copy(alpha = 0.12f)
            var x = -size.height
            while (x < size.width + size.height) {
                drawLine(c, Offset(x, 0f), Offset(x + size.height, size.height), 1.5f)
                drawLine(c, Offset(x + size.height, 0f), Offset(x, size.height), 1.5f)
                x += step
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 20.dp, vertical = 16.dp)) {
            Text("MOAAD’S", color = Cyan, fontSize = 13.sp, letterSpacing = 4.sp, fontWeight = FontWeight.SemiBold)
            Text("TUCSON 2023", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(if (connected) Good else Muted, CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(status, color = Silver, fontSize = 13.sp, maxLines = 1)
            }
        }
    }
}

@Composable
fun ArcGauge(value: Int?, max: Int, label: String, unit: String, modifier: Modifier = Modifier, warnAt: Float = 2f, redAt: Float = 2f) {
    val frac by animateFloatAsState(
        targetValue = ((value ?: 0).toFloat() / max).coerceIn(0f, 1f),
        animationSpec = tween(250), label = "gauge"
    )
    val color = when { frac >= redAt -> Alert; frac >= warnAt -> Amber; else -> Cyan }
    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(8.dp)) {
            val stroke = 14.dp.toPx()
            val sz = Size(size.width - stroke, size.height - stroke)
            val tl = Offset(stroke / 2, stroke / 2)
            drawArc(PanelHi, 135f, 270f, false, tl, sz, style = Stroke(stroke, cap = StrokeCap.Round))
            if (frac > 0f) drawArc(color, 135f, 270f * frac, false, tl, sz, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value?.toString() ?: "–", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text(unit, color = Muted, fontSize = 12.sp)
            Text(label, color = Silver, fontSize = 11.sp, letterSpacing = 2.sp)
        }
    }
}

@Composable
fun Tile(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(Panel).padding(12.dp)) {
        Text(label, color = Muted, fontSize = 12.sp)
        Text(value, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun DtcCard(d: Dtc) {
    val stripe = when (d.kind) { "Stored" -> Alert; "Pending" -> Amber; else -> Cyan }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel).height(IntrinsicSize.Min)) {
        Box(Modifier.width(5.dp).fillMaxHeight().background(stripe))
        Column(Modifier.padding(12.dp)) {
            Text("${d.code}  ·  ${d.kind}", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(d.description, color = Silver, fontSize = 14.sp)
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
fun ScanScreen(vm: ScanViewModel = viewModel()) {
    val ctx = LocalContext.current
    var granted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 31 ||
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        )
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    var devices by remember { mutableStateOf(listOf<BluetoothDevice>()) }
    var confirmClear by remember { mutableStateOf(false) }

    LaunchedEffect(granted, vm.connected) {
        if (granted && !vm.connected) {
            val adapter = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
            devices = adapter?.bondedDevices?.toList() ?: emptyList()
        }
    }

    Column(Modifier.fillMaxSize().background(Bg)) {
        ParametricHeader(vm.connected, vm.status)
        if (vm.busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Cyan, trackColor = PanelHi)

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!granted) {
                item {
                    Button(
                        onClick = { launcher.launch(Manifest.permission.BLUETOOTH_CONNECT) },
                        colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Bg)
                    ) { Text("Allow Bluetooth") }
                }
            } else if (!vm.connected) {
                item {
                    Text(
                        "Pick your OBD-II adapter. Pair it first in Android Bluetooth settings (PIN usually 1234 or 0000), with the car’s ignition ON.",
                        color = Silver, fontSize = 14.sp
                    )
                }
                if (devices.isEmpty()) item { Text("No paired devices found.", color = Muted) }
                items(devices) { d ->
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel)
                            .clickable(enabled = !vm.busy) { vm.connect(d.name ?: d.address, d) }
                            .padding(14.dp)
                    ) {
                        Text(d.name ?: "Unknown device", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text(d.address, color = Muted, fontSize = 12.sp)
                    }
                }
            } else {
                vm.mil?.let { m ->
                    item {
                        val c = if (m.milOn) Amber else Good
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel).padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(12.dp).background(c, CircleShape))
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "CHECK ENGINE · ${if (m.milOn) "ON" else "OFF"}   ·   ${m.count} code(s) reported",
                                color = c, fontWeight = FontWeight.SemiBold, fontSize = 14.sp
                            )
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = vm::scan, enabled = !vm.busy,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Bg)
                        ) { Text("Read codes") }
                        OutlinedButton(
                            onClick = { confirmClear = true }, enabled = !vm.busy,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, Alert),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Alert)
                        ) { Text("Clear codes") }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = vm::toggleLive,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, Cyan),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Cyan)
                        ) { Text(if (vm.liveOn) "Stop live data" else "Live data") }
                        TextButton(onClick = { vm.disconnect() }) { Text("Disconnect", color = Muted) }
                    }
                }
                item {
                    val l = vm.live
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ArcGauge(l?.rpm, 7000, "ENGINE", "rpm", Modifier.weight(1f), warnAt = 0.72f, redAt = 0.9f)
                        ArcGauge(l?.speed, 220, "SPEED", "km/h", Modifier.weight(1f))
                    }
                }
                item {
                    val l = vm.live
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Tile("Coolant", "${l?.coolant ?: "–"} °C", Modifier.weight(1f))
                            Tile("Intake air", "${l?.intake ?: "–"} °C", Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Tile("Engine load", "${l?.load ?: "–"} %", Modifier.weight(1f))
                            Tile("Throttle", "${l?.throttle ?: "–"} %", Modifier.weight(1f))
                        }
                    }
                }
                vm.dtcs?.let { list ->
                    if (list.isEmpty()) item { Text("No fault codes stored.", color = Good, fontWeight = FontWeight.SemiBold) }
                    items(list) { DtcCard(it) }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = Panel,
            title = { Text("Clear fault codes?", color = Color.White) },
            text = {
                Text(
                    "This erases stored codes and freeze-frame data and resets the emissions readiness monitors, " +
                        "so the car may fail an inspection until it completes a drive cycle. " +
                        "If the fault isn’t fixed it will come back. Permanent codes can’t be cleared this way.",
                    color = Silver
                )
            },
            confirmButton = { TextButton(onClick = { confirmClear = false; vm.clear() }) { Text("Clear", color = Alert) } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel", color = Cyan) } }
        )
    }
}
