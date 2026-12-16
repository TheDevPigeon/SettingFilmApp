package com.settingfilm.meter

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.abs

private val Ink = Color(0xFF0D0D0D)
private val Paper = Color(0xFFEDEAE4)
private val Muted = Color(0xFF8C8984)
private val Amber = Color(0xFFFFB000)
private val Warn = Color(0xFFFF5A3C)
private val Num = TextStyle(fontFeatureSettings = "tnum")

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(darkColorScheme(primary = Amber, background = Ink, surface = Ink, onSurface = Paper)) {
                Box(Modifier.fillMaxSize().background(Ink)) { PermissionGate { MeterScreen() } }
            }
        }
    }
}

@Composable
private fun PermissionGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }
    if (granted) content() else Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("The meter reads light through the phone camera.", color = Paper, fontSize = 18.sp)
        Spacer(Modifier.height(16.dp))
        TextButton(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text("Allow camera", fontSize = 16.sp) }
    }
}

/** What the phone's auto-exposure settled on, as EV at ISO 100 (before calibration). */
private class Reading(val ev100: Double, val stable: Boolean)

private enum class Fixed { APERTURE, SHUTTER }

@Composable
private fun MeterScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("meter", Context.MODE_PRIVATE) }

    var filmIso by rememberSaveable { mutableIntStateOf(400) }
    var aperture by rememberSaveable { mutableDoubleStateOf(8.0) }
    var shutter by rememberSaveable { mutableDoubleStateOf(1 / 125.0) }
    var fixed by rememberSaveable { mutableStateOf(Fixed.APERTURE) }
    var compensation by rememberSaveable { mutableDoubleStateOf(0.0) }
    var calibration by remember { mutableDoubleStateOf(prefs.getFloat("calibration", 0f).toDouble()) }
    var reading by remember { mutableStateOf<Reading?>(null) }
    var spot by remember { mutableStateOf<Offset?>(null) }
    var showCalibration by remember { mutableStateOf(false) }
    var showCustomIso by remember { mutableStateOf(false) }

    // Last converged reading, kept while AE is still searching so the numbers don't jump.
    var lastStable by remember { mutableStateOf<Reading?>(null) }
    val shown = if (reading?.stable == true) reading else lastStable ?: reading

    Box(Modifier.fillMaxSize()) {
        CameraPreview(
            spot = spot,
            onReading = { r -> reading = r; if (r.stable) lastStable = r },
            onSpot = { spot = it },
        )

        Row(
            Modifier.align(Alignment.TopStart).fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val ev = shown?.let { "EV ${"%.1f".format(it.ev100 + calibration)}" } ?: "Metering…"
            val mode = if (spot == null) "center" else "spot · double-tap to reset"
            Text(
                "$ev  ·  $mode",
                color = if (reading?.stable == true) Paper else Muted,
                style = Num, fontSize = 14.sp,
                modifier = Modifier.background(Ink.copy(alpha = 0.6f)).padding(horizontal = 8.dp, vertical = 4.dp),
            )
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = { showCalibration = true },
                modifier = Modifier.background(Ink.copy(alpha = 0.6f)),
            ) { Text(if (calibration == 0.0) "Calibrate" else "Cal ${Exposure.formatStops(calibration)}", color = Paper) }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Ink.copy(alpha = 0.92f))
                .navigationBarsPadding().padding(top = 16.dp, bottom = 8.dp),
        ) {
            if (shown == null) {
                Text("Point at the scene", color = Muted, fontSize = 20.sp, modifier = Modifier.padding(horizontal = 20.dp))
            } else {
                val ev = Exposure.evSet(shown.ev100 + calibration, filmIso, compensation)
                val result = when (fixed) {
                    Fixed.APERTURE -> {
                        val exact = Exposure.shutterFor(ev, aperture)
                        val snapped = Exposure.nearest(Exposure.SHUTTERS, exact)
                        Triple(Exposure.formatShutter(snapped), Exposure.formatAperture(aperture), Exposure.shutterError(snapped, exact))
                    }
                    Fixed.SHUTTER -> {
                        val exact = Exposure.apertureFor(ev, shutter)
                        val snapped = Exposure.nearest(Exposure.APERTURES, exact)
                        Triple(Exposure.formatShutter(shutter), Exposure.formatAperture(snapped), Exposure.apertureError(snapped, exact))
                    }
                }
                Readout(result.first, result.second, filmIso, fixed, result.third, stale = reading?.stable != true)

                // Snapped value of the computed setting, highlighted in its row.
                val computedShutter = if (fixed == Fixed.APERTURE) Exposure.nearest(Exposure.SHUTTERS, Exposure.shutterFor(ev, aperture)) else null
                val computedAperture = if (fixed == Fixed.SHUTTER) Exposure.nearest(Exposure.APERTURES, Exposure.apertureFor(ev, shutter)) else null

                Spacer(Modifier.height(12.dp))
                ValueRow(
                    "Aperture", Exposure.APERTURES.map(Exposure::formatAperture),
                    selected = Exposure.APERTURES.indexOf(computedAperture ?: aperture),
                    computed = fixed == Fixed.SHUTTER,
                ) { aperture = Exposure.APERTURES[it]; fixed = Fixed.APERTURE }
                ValueRow(
                    "Shutter", Exposure.SHUTTERS.map(Exposure::formatShutter),
                    selected = Exposure.SHUTTERS.indexOf(computedShutter ?: shutter),
                    computed = fixed == Fixed.APERTURE,
                ) { shutter = Exposure.SHUTTERS[it]; fixed = Fixed.SHUTTER }
            }

            val isos = (Exposure.ISOS + filmIso).distinct().sorted()
            ValueRow(
                "Film ISO", isos.map { "$it" } + "Other",
                selected = isos.indexOf(filmIso), computed = false,
            ) { if (it == isos.size) showCustomIso = true else filmIso = isos[it] }

            Compensation(compensation) { compensation = it }
        }
    }

    if (showCalibration) CalibrationDialog(calibration, onDismiss = { showCalibration = false }) {
        calibration = it
        prefs.edit().putFloat("calibration", it.toFloat()).apply()
    }
    if (showCustomIso) CustomIsoDialog(onDismiss = { showCustomIso = false }) { filmIso = it }
}

@Composable
private fun Readout(shutter: String, aperture: String, iso: Int, fixed: Fixed, error: Double, stale: Boolean) {
    val base = if (stale) Muted else Paper
    Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.Bottom) {
        Text(shutter, color = if (fixed == Fixed.APERTURE) Amber else base, fontSize = 56.sp, style = Num)
        Spacer(Modifier.width(20.dp))
        Text(aperture, color = if (fixed == Fixed.SHUTTER) Amber else base, fontSize = 56.sp, style = Num)
    }
    val (text, color) = when {
        abs(error) < 1 / 6.0 -> "Balanced at ISO $iso" to Muted
        error > 0 -> "${Exposure.formatStops(error)} over at ISO $iso" to (if (error >= 0.5) Warn else Muted)
        else -> "${Exposure.formatStops(error)} under at ISO $iso" to (if (error <= -0.5) Warn else Muted)
    }
    Text(text, color = color, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 20.dp))
}

@Composable
private fun ValueRow(label: String, values: List<String>, selected: Int, computed: Boolean, onPick: (Int) -> Unit) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (selected - 2).coerceAtLeast(0))
    LaunchedEffect(selected) { if (selected >= 0) state.animateScrollToItem((selected - 2).coerceAtLeast(0)) }
    Column(Modifier.padding(top = 8.dp)) {
        Text(label.uppercase(), color = Muted, fontSize = 11.sp, letterSpacing = 1.5.sp, modifier = Modifier.padding(horizontal = 20.dp))
        LazyRow(state = state, contentPadding = PaddingValues(horizontal = 14.dp)) {
            itemsIndexed(values) { i, v ->
                val isSel = i == selected
                Box(
                    Modifier
                        .padding(horizontal = 3.dp)
                        .defaultMinSize(minWidth = 56.dp, minHeight = 48.dp)
                        .then(
                            when {
                                isSel && computed -> Modifier.border(BorderStroke(1.5.dp, Amber))
                                isSel -> Modifier.background(Paper)
                                else -> Modifier
                            },
                        )
                        .semantics { this.selected = isSel; contentDescription = "$label $v" }
                        .clickable(role = Role.Button) { onPick(i) }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        v, style = Num, fontSize = 17.sp,
                        color = when { isSel && computed -> Amber; isSel -> Ink; else -> Paper },
                    )
                }
            }
        }
    }
}

@Composable
private fun Compensation(value: Double, onChange: (Double) -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp).padding(top = 8.dp)) {
        Row {
            Text("COMPENSATION", color = Muted, fontSize = 11.sp, letterSpacing = 1.5.sp)
            Spacer(Modifier.weight(1f))
            Text(
                if (value == 0.0) "0" else "${Exposure.formatStops(value)} stop",
                color = if (value == 0.0) Muted else Amber, fontSize = 13.sp, style = Num,
                modifier = Modifier.clickable { onChange(0.0) }.semantics { contentDescription = "Reset compensation" },
            )
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(Math.round(it * 3) / 3.0) },
            valueRange = -3f..3f,
            steps = 17,
            colors = SliderDefaults.colors(thumbColor = Paper, activeTrackColor = Muted, inactiveTrackColor = Muted.copy(alpha = 0.4f), activeTickColor = Ink, inactiveTickColor = Paper.copy(alpha = 0.35f)),
            modifier = Modifier.semantics { contentDescription = "Exposure compensation in stops" },
        )
    }
}

@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
@Composable
private fun CameraPreview(spot: Offset?, onReading: (Reading) -> Unit, onSpot: (Offset?) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val view = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    var camera by remember { mutableStateOf<Camera?>(null) }

    DisposableEffect(lifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            val provider = future.get()
            val builder = Preview.Builder()
            Camera2Interop.Extender(builder).setSessionCaptureCallback(object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                    val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: return
                    val ns = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: return
                    val n = result.get(CaptureResult.LENS_APERTURE) ?: return
                    // Some phones add digital gain on top of sensor ISO; 100 means none.
                    val boost = result.get(CaptureResult.CONTROL_POST_RAW_SENSITIVITY_BOOST) ?: 100
                    val ae = result.get(CaptureResult.CONTROL_AE_STATE)
                    val stable = ae == null || ae == CaptureResult.CONTROL_AE_STATE_CONVERGED ||
                        ae == CaptureResult.CONTROL_AE_STATE_LOCKED || ae == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED
                    onReading(Reading(Exposure.ev100(n.toDouble(), ns / 1e9, iso * boost / 100.0), stable))
                }
            })
            val preview = builder.build().also { it.surfaceProvider = view.surfaceProvider }
            provider.unbindAll()
            camera = provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview)
        }, ContextCompat.getMainExecutor(context))
        onDispose { runCatching { future.get().unbindAll() } }
    }

    Box(
        Modifier.fillMaxSize().pointerInput(camera) {
            detectTapGestures(
                onTap = { p ->
                    val point = view.meteringPointFactory.createPoint(p.x, p.y)
                    camera?.cameraControl?.startFocusAndMetering(
                        FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AF)
                            .disableAutoCancel().build(),
                    )
                    onSpot(p)
                },
                onDoubleTap = { camera?.cameraControl?.cancelFocusAndMetering(); onSpot(null) },
            )
        },
    ) {
        AndroidView({ view }, Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize()) {
            spot?.let {
                drawCircle(Amber, radius = 36.dp.toPx(), center = it, style = Stroke(1.5.dp.toPx()))
                drawCircle(Amber, radius = 2.dp.toPx(), center = it)
            }
        }
    }
}

@Composable
private fun CalibrationDialog(current: Double, onDismiss: () -> Unit, onSave: (Double) -> Unit) {
    var value by remember { mutableDoubleStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink,
        title = { Text("Meter calibration", color = Paper) },
        text = {
            Column {
                Text(
                    "Meter a plain, evenly lit surface with this app and with a light meter you trust, at the same ISO. " +
                        "If this app reads brighter, use a minus offset.",
                    color = Muted, fontSize = 14.sp,
                )
                Spacer(Modifier.height(16.dp))
                Text("${Exposure.formatStops(value)} EV", color = Paper, fontSize = 28.sp, style = Num)
                Slider(
                    value = value.toFloat(), onValueChange = { value = Math.round(it * 3) / 3.0 },
                    valueRange = -2f..2f, steps = 11,
                    colors = SliderDefaults.colors(thumbColor = Paper, activeTrackColor = Muted, inactiveTrackColor = Muted.copy(alpha = 0.4f), activeTickColor = Ink, inactiveTickColor = Paper.copy(alpha = 0.35f)),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(value); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Muted) } },
    )
}

@Composable
private fun CustomIsoDialog(onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var text by remember { mutableStateOf("") }
    val iso = text.toIntOrNull()?.takeIf { it in 1..25600 }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink,
        title = { Text("Film ISO", color = Paper) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it.filter(Char::isDigit).take(5) },
                singleLine = true, label = { Text("ISO") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        },
        confirmButton = { TextButton(enabled = iso != null, onClick = { onSave(iso!!); onDismiss() }) { Text("Use") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Muted) } },
    )
}
