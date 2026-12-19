package com.ghibli.carlauncher

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.location.Location
import android.os.Bundle
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.batoulapps.adhan2.*
import com.batoulapps.adhan2.data.DateComponents
import com.google.android.gms.location.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.cos
import kotlin.math.sin

val DeepTwilightBg = Color(0xFF0B1021)
val IndigoMist = Color(0xFF16213E)
val GlassSurface = Color(0x22FFFFFF)
val GlassBorder = Color(0x44A5B4FC)
val PastelMint = Color(0xFF6EE7B7)
val PastelLavender = Color(0xFFC4B5FD)
val CelestialGold = Color(0xFFFDE68A)

data class PrayerUiModel(val name: String, val timeFormatted: String, val isNext: Boolean)
data class InstalledAppModel(val label: String, val packageName: String)
data class CarLiveState(
    val speedKmh: Int = 0,
    val qiblaDirection: Float = 157f,
    val nextPrayerText: String = "🕌 جاري تحديد الموقع...",
    val prayersList: List<PrayerUiModel> = listOf(
        PrayerUiModel("الفجر", "05:12", false),
        PrayerUiModel("الظهر", "11:48", false),
        PrayerUiModel("العصر", "14:32", false),
        PrayerUiModel("المغرب", "16:45", true),
        PrayerUiModel("العشاء", "18:10", false)
    )
)

class CarTelemetryManager(context: Context) {
    private val fusedLocationClient = LocationServices.getFusedLocationProviderClient(context)
    private val _liveState = MutableStateFlow(CarLiveState())
    val liveState: StateFlow<CarLiveState> = _liveState

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let { updateTelemetryFromLocation(it) }
        }
    }

    @SuppressLint("MissingPermission")
    fun startTracking() {
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
            .setMinUpdateIntervalMillis(500L)
            .build()
        fusedLocationClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
    }

    fun stopTracking() {
        fusedLocationClient.removeLocationUpdates(locationCallback)
    }

    private fun updateTelemetryFromLocation(location: Location) {
        val speedKmh = if (location.hasSpeed()) (location.speed * 3.6f).toInt() else 0
        val coordinates = Coordinates(location.latitude, location.longitude)
        val date = DateComponents.from(Date())
        val params = CalculationMethod.MUSLIM_WORLD_LEAGUE.parameters
        val prayerTimes = PrayerTimes(coordinates, date, params)
        val qibla = Qibla(coordinates).direction.toFloat()

        val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
        val nextPrayer = prayerTimes.nextPrayer()

        val list = listOf(
            PrayerUiModel("الفجر", timeFormat.format(Date(prayerTimes.fajr.toEpochMilliseconds())), nextPrayer == Prayer.FAJR),
            PrayerUiModel("الظهر", timeFormat.format(Date(prayerTimes.dhuhr.toEpochMilliseconds())), nextPrayer == Prayer.DUHR),
            PrayerUiModel("العصر", timeFormat.format(Date(prayerTimes.asr.toEpochMilliseconds())), nextPrayer == Prayer.ASR),
            PrayerUiModel("المغرب", timeFormat.format(Date(prayerTimes.maghrib.toEpochMilliseconds())), nextPrayer == Prayer.MAGHRIB),
            PrayerUiModel("العشاء", timeFormat.format(Date(prayerTimes.isha.toEpochMilliseconds())), nextPrayer == Prayer.ISHA)
        )

        val nextModel = list.find { it.isNext } ?: list.first()
        _liveState.value = CarLiveState(
            speedKmh = speedKmh,
            qiblaDirection = qibla,
            nextPrayerText = "🕌 ${nextModel.name} ${nextModel.timeFormatted}",
            prayersList = list
        )
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { GhibliCarLauncherApp() }
    }
}

@Composable
fun GhibliCarLauncherApp() {
    val context = LocalContext.current
    val telemetryManager = remember { CarTelemetryManager(context) }
    val liveState by telemetryManager.liveState.collectAsState()

    var activeTab by remember { mutableStateOf("HOME") }
    var acTemp by remember { mutableStateOf(21.5) }
    var currentTime by remember { mutableStateOf(Calendar.getInstance()) }

    val installedApps = remember {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN, null).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
        pm.queryIntentActivities(intent, 0)
            .map { InstalledAppModel(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .filter { it.packageName != context.packageName }
            .take(24)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        if (perms[Manifest.permission.ACCESS_FINE_LOCATION] == true) telemetryManager.startTracking()
    }

    LaunchedEffect(Unit) {
        permissionLauncher.launch(
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        )
        while (true) {
            currentTime = Calendar.getInstance()
            delay(1000L)
        }
    }

    DisposableEffect(Unit) {
        onDispose { telemetryManager.stopTracking() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.radialGradient(colors = listOf(IndigoMist, DeepTwilightBg), radius = 1400f))
            .padding(16.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopStatusBarLive(
                currentTime = currentTime,
                athanText = liveState.nextPrayerText,
                onAthanClick = { activeTab = if (activeTab == "ATHAN") "HOME" else "ATHAN" }
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                SpeedometerCard(
                    speed = liveState.speedKmh,
                    modifier = Modifier
                        .weight(0.28f)
                        .fillMaxHeight()
                )

                when (activeTab) {
                    "ATHAN" -> AthanFullScreenCardLive(
                        prayers = liveState.prayersList,
                        qiblaAngle = liveState.qiblaDirection,
                        modifier = Modifier
                            .weight(0.72f)
                            .fillMaxHeight()
                    )
                    "APPS" -> AppsGridCard(
                        apps = installedApps,
                        onAppClick = { pkg ->
                            context.packageManager.getLaunchIntentForPackage(pkg)?.let { context.startActivity(it) }
                        },
                        modifier = Modifier
                            .weight(0.72f)
                            .fillMaxHeight()
                    )
                    else -> {
                        MapCard(
                            onOpenMaps = {
                                context.packageManager.getLaunchIntentForPackage("com.google.android.apps.maps")
                                    ?.let { context.startActivity(it) }
                            },
                            modifier = Modifier
                                .weight(0.44f)
                                .fillMaxHeight()
                        )
                        CelestialAnalogClockCard(
                            calendar = currentTime,
                            modifier = Modifier
                                .weight(0.28f)
                                .fillMaxHeight()
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            BottomDockBar(
                activeTab = activeTab,
                onTabSelect = { activeTab = it },
                acTemp = acTemp,
                onTempChange = { acTemp = it },
                onOpenMusic = {
                    val spotify = context.packageManager.getLaunchIntentForPackage("com.spotify.music")
                    val ytMusic = context.packageManager.getLaunchIntentForPackage("com.google.android.apps.youtube.music")
                    (spotify ?: ytMusic)?.let { context.startActivity(it) }
                }
            )
        }
    }
}

@Composable
fun TopStatusBarLive(currentTime: Calendar, athanText: String, onAthanClick: () -> Unit) {
    val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(21.dp))
            .background(GlassSurface)
            .border(1.dp, GlassBorder, RoundedCornerShape(21.dp))
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(timeFormat.format(currentTime.time), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(modifier = Modifier.width(12.dp))
            Text("🌙 16°C", color = PastelLavender, fontSize = 14.sp)
        }

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0x33FDE68A))
                .border(1.dp, CelestialGold.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                .clickable { onAthanClick() }
                .padding(horizontal = 16.dp, vertical = 4.dp)
        ) {
            Text(athanText, color = CelestialGold, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        }

        Text("GPS نشط  •  OBD2 متصل", color = PastelMint, fontSize = 13.sp)
    }
}

@Composable
fun SpeedometerCard(speed: Int, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(28.dp))
            .background(GlassSurface)
            .border(1.dp, GlassBorder, RoundedCornerShape(28.dp))
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2.2f
            drawCircle(color = Color.White.copy(alpha = 0.1f), radius = radius, style = Stroke(width = 18f))
            val sweep = (speed.coerceIn(0, 220) / 220f) * 270f
            drawArc(
                brush = Brush.sweepGradient(listOf(PastelMint, PastelLavender, CelestialGold)),
                startAngle = 135f,
                sweepAngle = sweep,
                useCenter = false,
                style = Stroke(width = 18f, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$speed", color = Color.White, fontSize = 54.sp, fontWeight = FontWeight.ExtraBold)
            Text("km/h", color = PastelMint, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
fun MapCard(onOpenMaps: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(28.dp))
            .background(Color(0xFF111936))
            .border(1.dp, GlassBorder, RoundedCornerShape(28.dp))
            .clickable { onOpenMaps() }
            .padding(16.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val path = Path().apply {
                moveTo(size.width * 0.2f, size.height * 0.9f)
                quadraticBezierTo(size.width * 0.45f, size.height * 0.5f, size.width * 0.75f, size.height * 0.2f)
            }
            drawPath(
                path = path,
                brush = Brush.linearGradient(listOf(PastelMint, CelestialGold)),
                style = Stroke(width = 12f, cap = StrokeCap.Round)
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xAA0B1021))
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text("اضغط لفتح خرائط Google Maps", color = Color.White, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
fun CelestialAnalogClockCard(calendar: Calendar, modifier: Modifier = Modifier) {
    val hours = calendar.get(Calendar.HOUR)
    val minutes = calendar.get(Calendar.MINUTE)
    val seconds = calendar.get(Calendar.SECOND)

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(28.dp))
            .background(GlassSurface)
            .border(1.dp, GlassBorder, RoundedCornerShape(28.dp))
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2, size.height / 2)
            val radius = size.minDimension / 2.2f
            drawCircle(color = CelestialGold.copy(alpha = 0.4f), radius = radius, style = Stroke(width = 4f))

            for (i in 0 until 12) {
                val angle = Math.toRadians((i * 30 - 90).toDouble())
                val start = Offset(center.x + cos(angle).toFloat() * (radius - 18f), center.y + sin(angle).toFloat() * (radius - 18f))
                val end = Offset(center.x + cos(angle).toFloat() * (radius - 6f), center.y + sin(angle).toFloat() * (radius - 6f))
                drawLine(CelestialGold, start, end, strokeWidth = 4f)
            }

            rotate(degrees = (hours + minutes / 60f) * 30f, pivot = center) {
                drawLine(Color.White, center, Offset(center.x, center.y - radius * 0.5f), strokeWidth = 8f, cap = StrokeCap.Round)
            }
            rotate(degrees = minutes * 6f, pivot = center) {
                drawLine(PastelMint, center, Offset(center.x, center.y - radius * 0.72f), strokeWidth = 5f, cap = StrokeCap.Round)
            }
            rotate(degrees = seconds * 6f, pivot = center) {
                drawLine(CelestialGold, center, Offset(center.x, center.y - radius * 0.85f), strokeWidth = 2.5f, cap = StrokeCap.Round)
            }
            drawCircle(color = CelestialGold, radius = 8f, center = center)
        }
    }
}

@Composable
fun AthanFullScreenCardLive(prayers: List<PrayerUiModel>, qiblaAngle: Float, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(28.dp))
            .background(GlassSurface)
            .border(1.dp, CelestialGold.copy(alpha = 0.5f), RoundedCornerShape(28.dp))
            .padding(20.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Box(modifier = Modifier.weight(0.45f).fillMaxHeight(), contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.size(180.dp)) {
                drawCircle(color = CelestialGold.copy(alpha = 0.3f), style = Stroke(width = 6f))
                rotate(degrees = qiblaAngle) {
                    drawLine(CelestialGold, center, Offset(center.x, 20f), strokeWidth = 8f, cap = StrokeCap.Round)
                }
            }
            Text(
                text = "اتجاه القبلة (${qiblaAngle.toInt()}°) 🕋",
                color = CelestialGold,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }

        Column(
            modifier = Modifier.weight(0.55f).fillMaxHeight(),
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            prayers.forEach { prayer ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (prayer.isNext) CelestialGold.copy(alpha = 0.25f) else Color.Transparent)
                        .border(1.dp, if (prayer.isNext) CelestialGold else Color.Transparent, RoundedCornerShape(14.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = prayer.name,
                        color = if (prayer.isNext) CelestialGold else Color.White,
                        fontWeight = if (prayer.isNext) FontWeight.Bold else FontWeight.Normal,
                        fontSize = 18.sp
                    )
                    Text(
                        text = prayer.timeFormatted,
                        color = if (prayer.isNext) CelestialGold else PastelLavender,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                }
            }
        }
    }
}

@Composable
fun AppsGridCard(apps: List<InstalledAppModel>, onAppClick: (String) -> Unit, modifier: Modifier = Modifier) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        modifier = modifier
            .clip(RoundedCornerShape(28.dp))
            .background(GlassSurface)
            .border(1.dp, GlassBorder, RoundedCornerShape(28.dp))
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(apps) { app ->
            Box(
                modifier = Modifier
                    .height(72.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0x3316213E))
                    .border(1.dp, GlassBorder, RoundedCornerShape(18.dp))
                    .clickable { onAppClick(app.packageName) }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = app.label,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun BottomDockBar(
    activeTab: String,
    onTabSelect: (String) -> Unit,
    acTemp: Double,
    onTempChange: (Double) -> Unit,
    onOpenMusic: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(GlassSurface)
            .border(1.dp, GlassBorder, RoundedCornerShape(28.dp))
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("−", color = PastelMint, fontSize = 24.sp, modifier = Modifier.clickable { onTempChange(acTemp - 0.5) }.padding(horizontal = 8.dp))
            Text("${String.format("%.1f", acTemp)}°C", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text("+", color = CelestialGold, fontSize = 24.sp, modifier = Modifier.clickable { onTempChange(acTemp + 0.5) }.padding(horizontal = 8.dp))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            IconButton(onClick = { onTabSelect("HOME") }) {
                Icon(Icons.Default.Navigation, contentDescription = "الرئيسية", tint = if (activeTab == "HOME") PastelMint else Color.White)
            }
            IconButton(onClick = { onTabSelect("ATHAN") }) {
                Icon(Icons.Default.NightsStay, contentDescription = "الأذان", tint = if (activeTab == "ATHAN") CelestialGold else Color.White)
            }
            IconButton(onClick = onOpenMusic) {
                Icon(Icons.Default.MusicNote, contentDescription = "الموسيقى", tint = Color.White)
            }
            IconButton(onClick = { onTabSelect(if (activeTab == "APPS") "HOME" else "APPS") }) {
                Icon(Icons.Default.Apps, contentDescription = "التطبيقات", tint = if (activeTab == "APPS") PastelLavender else Color.White)
            }
        }

        Text("2,250 RPM  •  86°C  •  32 PSI", color = PastelLavender, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}
