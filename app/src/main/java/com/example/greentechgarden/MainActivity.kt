package com.example.greentechgarden

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowDropUp
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.greentechgarden.data.Schedule
import com.example.greentechgarden.data.SensorData
import com.example.greentechgarden.data.SensorTrendPoint
import com.example.greentechgarden.data.SensorTrendSummary
import com.example.greentechgarden.ui.HomeViewModel
import com.example.greentechgarden.ui.theme.GREENTECHGARDENTheme
import androidx.compose.foundation.text.KeyboardOptions
import kotlin.math.roundToInt
import android.content.ContentValues
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.material.icons.filled.Download

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        setContent {
            GREENTECHGARDENTheme {
                MainScreen()
            }
        }
    }
}

@Composable
fun MainScreen() {
    var currentDestination by rememberSaveable { mutableStateOf(AppDestinations.MONITORING) }
    val viewModel: HomeViewModel = viewModel()
    val isAuthenticated by viewModel.isAuthenticated.collectAsState()
    val authLoading by viewModel.authLoading.collectAsState()
    val currentUserEmail by viewModel.currentUserEmail.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    if (authLoading) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF111111)),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = Color(0xFF00E676))
        }
        return
    }

    if (!isAuthenticated) {
        AuthScreen(viewModel)
        return
    }

    Scaffold(
        containerColor = Color(0xFF111111),
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = if (data.visuals.message.startsWith("Gagal")) Color(0xFF4A1F1F) else Color(0xFF163222),
                    contentColor = Color.White,
                    actionColor = Color(0xFF00E676),
                    dismissActionContentColor = Color.White
                )
            }
        },
        bottomBar = {
            ModernBottomNavBar(
                currentDestination = currentDestination,
                onDestinationSelected = { currentDestination = it }
            )
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
            when (currentDestination) {
                AppDestinations.MONITORING -> MonitoringScreen(viewModel)
                AppDestinations.SCHEDULE -> ScheduleScreen(viewModel, snackbarHostState)
                AppDestinations.CONTROL -> ControlScreen(viewModel, snackbarHostState)
                AppDestinations.PROFILE -> ProfileScreen(
                    viewModel = viewModel,
                    email = currentUserEmail.orEmpty(),
                    onLogout = { viewModel.signOut() }
                )
            }
        }
    }
}

@Composable
fun AuthScreen(viewModel: HomeViewModel) {
    val authMessage by viewModel.authMessage.collectAsState()
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var localError by rememberSaveable { mutableStateOf<String?>(null) }
    val authErrorMessage = authMessage?.takeIf { it.startsWith("Login gagal") }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(authMessage) {
        authMessage?.let { msg ->
            if (msg.startsWith("Login gagal")) {
                snackbarHostState.showSnackbar(
                    message = msg,
                    duration = SnackbarDuration.Short,
                    withDismissAction = true
                )
                viewModel.clearAuthMessage()
            }
        }
    }

    Scaffold(
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = Color(0xFF4A1F1F),
                    contentColor = Color.White,
                    actionColor = Color.White,
                    dismissActionContentColor = Color.White
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF111111))
                .padding(innerPadding)
                .padding(24.dp)
        ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.Center),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "GREEN TECH GARDEN",
                color = Color.White,
                fontSize = 28.sp,
                fontWeight = FontWeight.Black
            )
            Text(
                text = "Login untuk masuk ke sistem monitoring, kontrol, dan penjadwalan.",
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 14.sp
            )

            OutlinedTextField(
                value = email,
                onValueChange = {
                    email = it
                    localError = null
                    if (authErrorMessage != null) viewModel.clearAuthMessage()
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Email") },
                singleLine = true,
                colors = darkFieldColors()
            )

            var passwordVisible by rememberSaveable { mutableStateOf(false) }

            OutlinedTextField(
                value = password,
                onValueChange = {
                    password = it
                    localError = null
                    if (authErrorMessage != null) viewModel.clearAuthMessage()
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Password") },
                singleLine = true,
                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    val image = if (passwordVisible) Icons.Filled.Visibility else Icons.Filled.VisibilityOff
                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                        Icon(imageVector = image, contentDescription = "Toggle password visibility", tint = Color.White.copy(alpha = 0.7f))
                    }
                },
                colors = darkFieldColors()
            )

            localError?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 13.sp
                )
            }

            

            Button(
                onClick = {
                    viewModel.clearAuthMessage()
                    localError = when {
                        email.isBlank() -> "Email wajib diisi."
                        password.length < 6 -> "Password minimal 6 karakter."
                        else -> null
                    }
                    if (localError == null) {
                        viewModel.signIn(email, password)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF00E676),
                    contentColor = Color.Black
                )
            ) {
                Text("Login", fontWeight = FontWeight.Bold)
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Copyright © Smart Garden x Universitas Harkat Negeri Tegal",
                color = Color.White.copy(alpha = 0.5f),
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
}
@Composable
private fun darkFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White,
    focusedLabelColor = Color(0xFF00E676),
    unfocusedLabelColor = Color.White.copy(alpha = 0.7f),
    cursorColor = Color(0xFF00E676),
    focusedBorderColor = Color(0xFF00E676),
    unfocusedBorderColor = Color.White.copy(alpha = 0.35f),
    focusedPlaceholderColor = Color.White.copy(alpha = 0.4f),
    unfocusedPlaceholderColor = Color.White.copy(alpha = 0.4f)
)

@Composable
fun ModernBottomNavBar(
    currentDestination: AppDestinations,
    onDestinationSelected: (AppDestinations) -> Unit
) {
    Box(
        modifier = Modifier
            .navigationBarsPadding()
            .fillMaxWidth()
            .padding(bottom = 16.dp, start = 24.dp, end = 24.dp)
            .height(70.dp)
            .clip(RoundedCornerShape(35.dp))
            .background(Color(0xFF1E1E1E)),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            NavBarItem(
                destination = AppDestinations.CONTROL,
                isSelected = currentDestination == AppDestinations.CONTROL,
                onClick = { onDestinationSelected(AppDestinations.CONTROL) }
            )
            NavBarItem(
                destination = AppDestinations.MONITORING,
                isSelected = currentDestination == AppDestinations.MONITORING,
                onClick = { onDestinationSelected(AppDestinations.MONITORING) }
            )

            NavBarItem(
                destination = AppDestinations.SCHEDULE,
                isSelected = currentDestination == AppDestinations.SCHEDULE,
                onClick = { onDestinationSelected(AppDestinations.SCHEDULE) }
            )
            NavBarItem(
                destination = AppDestinations.PROFILE,
                isSelected = currentDestination == AppDestinations.PROFILE,
                onClick = { onDestinationSelected(AppDestinations.PROFILE) }
            )
        }
    }
}

@Composable
fun NavBarItem(
    destination: AppDestinations,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = destination.icon,
            contentDescription = null,
            tint = if (isSelected) Color(0xFF00E676) else Color.White.copy(alpha = 0.6f),
            modifier = Modifier.size(24.dp)
        )
    }
}

@Composable
fun MonitoringScreen(viewModel: HomeViewModel) {
    val sensorData by viewModel.sensorData.collectAsState()
    val sensorTrendSummary by viewModel.sensorTrendSummary.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 40.dp, start = 24.dp, end = 24.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Column(modifier = Modifier.padding(bottom = 40.dp)) {
            Text(
                text = buildAnnotatedString {
                    withStyle(style = SpanStyle(color = Color(0xFF00E676), fontWeight = FontWeight.Black)) {
                        append("GREEN")
                    }
                    withStyle(style = SpanStyle(color = Color.White, fontWeight = FontWeight.Black)) {
                        append(" TECH")
                    }
                },
                fontSize = 34.sp,
                lineHeight = 34.sp,
                letterSpacing = (-1).sp
            )
            Text(
                text = "GARDEN",
                color = Color.White,
                fontSize = 34.sp,
                fontWeight = FontWeight.Black,
                lineHeight = 34.sp,
                letterSpacing = (-1).sp
            )
            
            Spacer(modifier = Modifier.height(16.dp))
            
            // WebSocket Status Indicator
            val wsStatus by viewModel.webSocketStatus.collectAsState()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .background(Color(0xFF1E1E1E), shape = RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(
                            color = if (wsStatus.contains("Terhubung") || wsStatus.contains("ESP32 Ditemukan")) Color(0xFF00E676)
                                    else if (wsStatus.contains("Mencari") || wsStatus.contains("Menghubungkan")) Color(0xFFFFC107)
                                    else Color(0xFFFF5252),
                            shape = CircleShape
                        )
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = wsStatus.replace("🟢 ", "").replace("🔴 ", ""),
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        SensorDisplayItem(
            value = sensorData?.soilmoisture?.toInt()?.toString() ?: "--",
            unit = "%",
            label = "SOIL MOISTURE",
            status = getSoilMoistureStatus(sensorData?.soilmoisture)
        )

        Spacer(modifier = Modifier.height(32.dp))

        SensorDisplayItem(
            value = sensorData?.phlevel?.let { String.format(java.util.Locale.US, "%.2f", it) } ?: "--",
            unit = "",
            label = "PH SENSOR",
            status = getPhStatus(sensorData?.phlevel)
        )

        Spacer(modifier = Modifier.height(28.dp))

        SensorTrendSection(summary = sensorTrendSummary)

        Spacer(modifier = Modifier.height(120.dp))
    }
}

private fun getSoilMoistureStatus(moisture: Float?): String {
    if (moisture == null) return "Offline"
    return when {
        moisture < 60.0f -> "Kering"
        moisture > 80.0f -> "Terlalu Basah"
        else -> "Normal"
    }
}

private fun getPhStatus(ph: Float?): String {
    if (ph == null) return "Offline"
    return when {
        ph < 6.0f -> "Terlalu Asam"
        ph > 7.0f -> "Terlalu Basa"
        else -> "Normal"
    }
}

@Composable
fun SensorTrendSection(summary: SensorTrendSummary) {
    var selectedTab by rememberSaveable { mutableStateOf(SensorTrendTab.ALL) }
    var selectedPeriod by rememberSaveable { mutableStateOf(SensorPeriod.DAILY) }
    var sensorDropdownExpanded by remember { mutableStateOf(false) }
    var periodDropdownExpanded by remember { mutableStateOf(false) }

    val points = when (selectedPeriod) {
        SensorPeriod.DAILY -> summary.daily
        SensorPeriod.MONTHLY -> summary.monthly
        SensorPeriod.YEARLY -> summary.yearly
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "GRAFIK SENSOR",
                color = Color.White,
                fontWeight = FontWeight.Black,
                fontSize = 16.sp
            )
            
            val context = androidx.compose.ui.platform.LocalContext.current
            
            IconButton(
                onClick = {
                    exportTrendToPdf(
                        context = context,
                        periodName = selectedPeriod.label,
                        points = points
                    )
                },
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Download,
                    contentDescription = "Download PDF",
                    tint = Color(0xFF00E676),
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable { sensorDropdownExpanded = !sensorDropdownExpanded }
                        .padding(vertical = 6.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = when (selectedTab) {
                            SensorTrendTab.ALL -> "Semua Sensor"
                            SensorTrendTab.PH -> "pH Sensor"
                            SensorTrendTab.MOISTURE -> "Kelembapan"
                        },
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Icon(
                        imageVector = if (sensorDropdownExpanded) Icons.Default.ArrowDropUp else Icons.Default.ArrowDropDown,
                        contentDescription = "Pilih Sensor",
                        tint = Color(0xFF00E676),
                        modifier = Modifier.size(18.dp)
                    )
                }

                DropdownMenu(
                    expanded = sensorDropdownExpanded,
                    onDismissRequest = { sensorDropdownExpanded = false },
                    modifier = Modifier.background(Color(0xFF1E1E1E))
                ) {
                    SensorTrendTab.entries.forEach { tab ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = when (tab) {
                                        SensorTrendTab.ALL -> "Semua Sensor"
                                        SensorTrendTab.PH -> "pH Sensor"
                                        SensorTrendTab.MOISTURE -> "Kelembapan"
                                    },
                                    color = if (tab == selectedTab) Color(0xFF00E676) else Color.White,
                                    fontSize = 13.sp
                                )
                            },
                            onClick = {
                                selectedTab = tab
                                sensorDropdownExpanded = false
                            }
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .size(width = 1.dp, height = 16.dp)
                    .background(Color.White.copy(alpha = 0.2f))
            )

            Box {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable { periodDropdownExpanded = !periodDropdownExpanded }
                        .padding(vertical = 6.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = selectedPeriod.label,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Icon(
                        imageVector = if (periodDropdownExpanded) Icons.Default.ArrowDropUp else Icons.Default.ArrowDropDown,
                        contentDescription = "Pilih Periode",
                        tint = Color(0xFF00E676),
                        modifier = Modifier.size(18.dp)
                    )
                }

                DropdownMenu(
                    expanded = periodDropdownExpanded,
                    onDismissRequest = { periodDropdownExpanded = false },
                    modifier = Modifier.background(Color(0xFF1E1E1E))
                ) {
                    SensorPeriod.entries.forEach { period ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = period.label,
                                    color = if (period == selectedPeriod) Color(0xFF00E676) else Color.White,
                                    fontSize = 13.sp
                                )
                            },
                            onClick = {
                                selectedPeriod = period
                                periodDropdownExpanded = false
                            }
                        )
                    }
                }
            }
        }



        when (selectedTab) {
            SensorTrendTab.ALL -> {
                DualTrendChartBlock(points = points)
            }

            SensorTrendTab.PH -> {
                TrendChartBlock(
                    points = points,
                    unit = "",
                    maxValue = 14f,
                    color = Color(0xFFFFC857),
                    valueSelector = { it.phLevel }
                )
            }

            SensorTrendTab.MOISTURE -> {
                TrendChartBlock(
                    points = points,
                    unit = "%",
                    maxValue = 100f,
                    color = Color(0xFF00E676),
                    valueSelector = { it.soilMoisture }
                )
            }
        }
    }
}

@Composable
fun DualTrendChartBlock(
    points: List<SensorTrendPoint>
) {
    val moistureAverage = points.mapNotNull { it.soilMoisture }.takeIf { it.isNotEmpty() }?.average()?.toFloat()
    val phAverage = points.mapNotNull { it.phLevel }.takeIf { it.isNotEmpty() }?.average()?.toFloat()

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Rata-rata",
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Normal
            )
            Text(
                text = "pH ${phAverage.formatSensorValue("")}  |  Kelembapan ${moistureAverage.formatSensorValue("%")}",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )
        }

        if (points.all { it.phLevel == null && it.soilMoisture == null }) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White.copy(alpha = 0.04f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Belum ada data",
                    color = Color.White.copy(alpha = 0.45f),
                    fontSize = 12.sp
                )
            }
        } else {
            MultiLineChart(
                points = points,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(points.firstOrNull()?.label.orEmpty(), color = Color.White.copy(alpha = 0.35f), fontSize = 10.sp)
            Text(points.getOrNull(points.lastIndex / 2)?.label.orEmpty(), color = Color.White.copy(alpha = 0.35f), fontSize = 10.sp)
            Text(points.lastOrNull()?.label.orEmpty(), color = Color.White.copy(alpha = 0.35f), fontSize = 10.sp)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            LegendChip(label = "pH", color = Color(0xFFFFC857))
            LegendChip(label = "Kelembapan", color = Color(0xFF00E676))
        }
    }
}

@Composable
fun TrendChartBlock(
    points: List<SensorTrendPoint>,
    unit: String,
    maxValue: Float,
    color: Color,
    valueSelector: (SensorTrendPoint) -> Float?
) {
    val values = points.map(valueSelector)
    val averageValue = values.filterNotNull().takeIf { it.isNotEmpty() }?.average()?.toFloat()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Rata-rata",
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Normal
            )
            Text(
                text = averageValue.formatSensorValue(unit),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
            )
        }

        if (values.all { it == null }) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White.copy(alpha = 0.04f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Belum ada data",
                    color = Color.White.copy(alpha = 0.45f),
                    fontSize = 12.sp
                )
            }
        } else {
            LineChart(
                values = values,
                maxValue = maxValue,
                color = color,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(points.firstOrNull()?.label.orEmpty(), color = Color.White.copy(alpha = 0.35f), fontSize = 10.sp)
            Text(points.getOrNull(points.lastIndex / 2)?.label.orEmpty(), color = Color.White.copy(alpha = 0.35f), fontSize = 10.sp)
            Text(points.lastOrNull()?.label.orEmpty(), color = Color.White.copy(alpha = 0.35f), fontSize = 10.sp)
        }
    }
}

@Composable
fun LineChart(
    values: List<Float?>,
    maxValue: Float,
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .height(110.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.04f))
            .padding(horizontal = 8.dp, vertical = 10.dp)
    ) {
        val chartWidth = size.width
        val chartHeight = size.height
        val usableHeight = chartHeight - 8f

        repeat(4) { index ->
            val y = chartHeight * index / 3f
            drawLine(
                color = Color.White.copy(alpha = 0.08f),
                start = Offset(0f, y),
                end = Offset(chartWidth, y),
                strokeWidth = 1f
            )
        }

        val indexedValues = values.mapIndexedNotNull { index, value ->
            value?.let { index to it.coerceIn(0f, maxValue) }
        }
        if (indexedValues.isEmpty()) return@Canvas

        fun xFor(index: Int): Float {
            return if (values.size <= 1) chartWidth / 2f else (index.toFloat() / (values.size - 1).toFloat()) * chartWidth
        }

        fun yFor(value: Float): Float {
            val ratio = (value / maxValue).coerceIn(0f, 1f)
            return chartHeight - (ratio * usableHeight) - 4f
        }

        val linePath = Path()
        indexedValues.forEachIndexed { idx, (index, value) ->
            val point = Offset(xFor(index), yFor(value))
            if (idx == 0) linePath.moveTo(point.x, point.y) else linePath.lineTo(point.x, point.y)
        }

        drawPath(
            path = linePath,
            color = color.copy(alpha = 0.2f),
            style = Stroke(width = 10f)
        )
        drawPath(
            path = linePath,
            color = color,
            style = Stroke(width = 4f)
        )

        indexedValues.forEach { (index, value) ->
            val point = Offset(xFor(index), yFor(value))
            drawCircle(color = Color(0xFF111111), radius = 7f, center = point)
            drawCircle(color = color, radius = 4f, center = point)
        }
    }
}

@Composable
fun MultiLineChart(
    points: List<SensorTrendPoint>,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .height(110.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.04f))
            .padding(horizontal = 8.dp, vertical = 10.dp)
    ) {
        val chartWidth = size.width
        val chartHeight = size.height

        repeat(4) { index ->
            val y = chartHeight * index / 3f
            drawLine(
                color = Color.White.copy(alpha = 0.08f),
                start = Offset(0f, y),
                end = Offset(chartWidth, y),
                strokeWidth = 1f
            )
        }

        drawSeries(
            values = points.map { it.soilMoisture?.coerceIn(0f, 100f) },
            chartWidth = chartWidth,
            chartHeight = chartHeight,
            maxValue = 100f,
            color = Color(0xFF00E676)
        )
        drawSeries(
            values = points.map { it.phLevel?.coerceIn(0f, 14f)?.let { value -> (value / 14f) * 100f } },
            chartWidth = chartWidth,
            chartHeight = chartHeight,
            maxValue = 100f,
            color = Color(0xFFFFC857)
        )
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSeries(
    values: List<Float?>,
    chartWidth: Float,
    chartHeight: Float,
    maxValue: Float,
    color: Color
) {
    val usableHeight = chartHeight - 8f
    val indexedValues = values.mapIndexedNotNull { index, value -> value?.let { index to it } }
    if (indexedValues.isEmpty()) return

    fun xFor(index: Int): Float {
        return if (values.size <= 1) chartWidth / 2f else (index.toFloat() / (values.size - 1).toFloat()) * chartWidth
    }

    fun yFor(value: Float): Float {
        val ratio = (value / maxValue).coerceIn(0f, 1f)
        return chartHeight - (ratio * usableHeight) - 4f
    }

    val path = Path()
    indexedValues.forEachIndexed { idx, (index, value) ->
        val point = Offset(xFor(index), yFor(value))
        if (idx == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
    }

    drawPath(path = path, color = color.copy(alpha = 0.2f), style = Stroke(width = 8f))
    drawPath(path = path, color = color, style = Stroke(width = 3f))

    indexedValues.forEach { (index, value) ->
        val point = Offset(xFor(index), yFor(value))
        drawCircle(color = Color(0xFF111111), radius = 6f, center = point)
        drawCircle(color = color, radius = 3.5f, center = point)
    }
}

@Composable
fun LegendChip(label: String, color: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(text = label, color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp)
    }
}

enum class SensorTrendTab(val label: String) {
    ALL("Semua"),
    PH("pH"),
    MOISTURE("Kelembapan")
}

enum class SensorPeriod(val label: String, val subtitle: String) {
    DAILY("Harian", "24 jam"),
    MONTHLY("Bulanan", "per tanggal"),
    YEARLY("Tahunan", "per bulan")
}

private fun Float?.formatSensorValue(unit: String): String {
    if (this == null) return "--"
    val valueText = if (this % 1f == 0f) {
        roundToInt().toString()
    } else {
        String.format("%.1f", this)
    }
    return "$valueText$unit"
}

@Composable
fun SensorDisplayItem(value: String, unit: String, label: String, status: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(text = value, color = Color.White, fontSize = 52.sp, fontWeight = FontWeight.Bold, lineHeight = 52.sp, letterSpacing = (-1.5).sp)
            if (unit.isNotEmpty()) {
                Text(text = unit, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 6.dp, start = 4.dp))
            }
            Spacer(modifier = Modifier.width(16.dp))
            Text(text = status, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Normal, modifier = Modifier.padding(bottom = 8.dp))
        }
        Text(text = label, color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.offset(y = (-2).dp))
    }
}
private fun getPumpDisplayName(pumpType: String): String {
    return when (pumpType.lowercase()) {
        "water" -> "POMPA AIR (WATERING)"
        "fertilizer" -> "POMPA PUPUK (FERTILIZER)"
        "both" -> "POMPA AIR + PUPUK"
        "smart_mode" -> "MODE OTOMATIS"
        else -> "POMPA ${pumpType.uppercase()}"
    }
}

@Composable
fun ControlScreen(viewModel: HomeViewModel, snackbarHostState: SnackbarHostState? = null) {
    val relays by viewModel.relayStatuses.collectAsState()
    val controlMessage by viewModel.controlMessage.collectAsState()
    val wsStatus by viewModel.webSocketStatus.collectAsState()
    val isConnected = wsStatus.contains("Terhubung", ignoreCase = true)

    LaunchedEffect(controlMessage) {
        controlMessage?.let { message ->
            snackbarHostState?.showSnackbar(
                message = message,
                duration = SnackbarDuration.Short,
                withDismissAction = true
            )
            viewModel.clearControlMessage()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 40.dp, start = 24.dp, end = 24.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Text(
            text = "MANUAL CONTROL",
            color = Color.White,
            fontSize = 24.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 1.sp,
            modifier = Modifier.padding(bottom = 24.dp)
        )

        if (relays.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isConnected) {
                    // WS sudah terhubung, relay segera dimuat — tampilkan loading spinner
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(
                            color = Color(0xFF00E676),
                            modifier = Modifier.size(32.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("Memuat data relay...", color = Color.Gray, fontSize = 12.sp)
                    }
                } else {
                    // WS belum terhubung ke ESP32
                    Text("Connecting to hardware...", color = Color.Gray, fontSize = 12.sp)
                }
            }
        } else {
            relays.forEachIndexed { index, relay ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(90.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White.copy(alpha = 0.05f))
                        .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(16.dp))
                        .clickable { viewModel.toggleRelay(relay) },
                    colors = CardDefaults.cardColors(containerColor = Color.Transparent)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = getPumpDisplayName(relay.pumptype),
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.5.sp
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(if (relay.ison) Color(0xFF00E676) else Color.White.copy(alpha = 0.3f))
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (relay.ison) "ON (Aktif)" else "OFF (Mati)",
                                    color = if (relay.ison) Color(0xFF00E676) else Color.White.copy(alpha = 0.5f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(16.dp))

                        Switch(
                            checked = relay.ison,
                            onCheckedChange = null, // Supaya tidak double trigger dengan Card
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = Color(0xFF00E676),
                                uncheckedThumbColor = Color.White.copy(alpha = 0.7f),
                                uncheckedTrackColor = Color.White.copy(alpha = 0.1f)
                            )
                        )
                    }
                }
                if (index < relays.lastIndex) {
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }

        Spacer(modifier = Modifier.height(120.dp))
    }
}

@Composable
fun ScheduleScreen(viewModel: HomeViewModel, snackbarHostState: SnackbarHostState? = null) {
    val schedules by viewModel.schedules.collectAsState()
    val scheduleMessage by viewModel.scheduleMessage.collectAsState()
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var editingScheduleId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deletingScheduleId by rememberSaveable { mutableStateOf<Long?>(null) }
    val editingSchedule = schedules.firstOrNull { it.id == editingScheduleId }
    val deletingSchedule = schedules.firstOrNull { it.id == deletingScheduleId }

    LaunchedEffect(scheduleMessage) {
        scheduleMessage?.let { message ->
            snackbarHostState?.showSnackbar(
                message = message,
                duration = SnackbarDuration.Short,
                withDismissAction = true
            )
            viewModel.clearScheduleMessage()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Jadwal Penyiraman", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(
                    "${schedules.size} jadwal tersimpan",
                    color = Color.White.copy(alpha = 0.45f),
                    fontSize = 12.sp
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "Tambah alarm penyiraman berdasarkan jam untuk air, pupuk, atau keduanya.",
                color = Color.White.copy(alpha = 0.65f),
                fontSize = 13.sp
            )
            Spacer(modifier = Modifier.height(16.dp))

            if (schedules.isEmpty()) {
                Text("Belum ada jadwal.", color = Color.Gray)
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 96.dp)
            ) {
                items(schedules.sortedBy { it.time }) { schedule ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
                        shape = RoundedCornerShape(22.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        scheduleLabel(schedule.pumptype),
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF00E676)
                                    )
                                    Text("Jam: ${schedule.time}", color = Color.White)
                                    Text(
                                        "Hari: ${scheduleDaysLabel(schedule.days)}",
                                        color = Color.White.copy(alpha = 0.72f),
                                        fontSize = 12.sp
                                    )
                                    Text(
                                        text = if (schedule.isactive) "Status: Aktif" else "Status: Nonaktif",
                                        color = if (schedule.isactive) Color(0xFF8AF5A2) else Color.White.copy(alpha = 0.45f),
                                        fontSize = 12.sp
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (schedule.isactive) Color(0xFF143824) else Color.White.copy(alpha = 0.08f)
                                    ) {
                                        Text(
                                            text = if (schedule.isactive) "ACTIVE" else "OFF",
                                            color = if (schedule.isactive) Color(0xFF8AF5A2) else Color.White.copy(alpha = 0.6f),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 1.sp,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { editingScheduleId = schedule.id },
                                    enabled = schedule.id != null,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Edit")
                                }

                                Button(
                                    onClick = { deletingScheduleId = schedule.id },
                                    enabled = schedule.id != null,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFFFF8A80),
                                        contentColor = Color.Black
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Hapus", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showAddDialog = true },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding(),
            containerColor = Color(0xFF00E676),
            contentColor = Color.Black
        ) {
            Icon(Icons.Default.Add, contentDescription = "Tambah jadwal")
        }
    }

    if (showAddDialog) {
        AddScheduleDialog(
            onDismiss = { showAddDialog = false },
            onSave = { pumpType, time, days, isActive ->
                viewModel.addSchedule(pumpType = pumpType, time = time, days = days, isActive = isActive)
                showAddDialog = false
            },
            title = "Tambah Jadwal",
            confirmLabel = "Simpan"
        )
    }

    if (editingSchedule != null) {
        AddScheduleDialog(
            initialSchedule = editingSchedule,
            onDismiss = { editingScheduleId = null },
            onSave = { pumpType, time, days, isActive ->
                val scheduleId = editingSchedule.id
                if (scheduleId != null) {
                    viewModel.updateSchedule(
                        scheduleId = scheduleId,
                        pumpType = pumpType,
                        time = time,
                        days = days,
                        isActive = isActive
                    )
                }
                editingScheduleId = null
            },
            title = "Edit Jadwal",
            confirmLabel = "Update"
        )
    }

    if (deletingSchedule != null) {
        DeleteScheduleDialog(
            schedule = deletingSchedule,
            onDismiss = { deletingScheduleId = null },
            onConfirm = {
                deletingSchedule.id?.let(viewModel::deleteSchedule)
                deletingScheduleId = null
            }
        )
    }
}

@Composable
fun DeleteScheduleDialog(
    schedule: Schedule,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1A1A1A),
        titleContentColor = Color.White,
        textContentColor = Color.White.copy(alpha = 0.8f),
        title = {
            Text("Hapus Jadwal?")
        },
        text = {
            Text("Apakah Anda yakin ingin menghapus jadwal penyiraman ini secara permanen?")
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Hapus", color = Color(0xFFFF8A80))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal", color = Color.White)
            }
        }
    )
}

@Composable
fun ProfileScreen(viewModel: HomeViewModel, email: String, onLogout: () -> Unit) {
    val espIp by viewModel.espIpAddress.collectAsState()
    
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Spacer(modifier = Modifier.height(24.dp))

        Text(
            text = "Profile",
            color = Color.White,
            fontSize = 28.sp,
            fontWeight = FontWeight.Black
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E))
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Login sebagai",
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 13.sp
                )
                Text(
                    text = email.ifBlank { "-" },
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E))
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Pengaturan Hardware",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                val wsStatus by viewModel.webSocketStatus.collectAsState()
                val controlMessage by viewModel.controlMessage.collectAsState()
                var isEditingIp by remember { mutableStateOf(false) }
                
                LaunchedEffect(controlMessage) {
                    if (controlMessage == "ESP32_IP_FOUND") {
                        isEditingIp = false
                        viewModel.clearControlMessage()
                    }
                }
                
                if (isEditingIp) {
                    Text(
                        text = "Masukkan IP Address ESP32 (contoh: 192.168.1.5 atau 192.168.43.15) agar aplikasi bisa terhubung secara real-time via WebSocket lokal.",
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 13.sp,
                        lineHeight = 20.sp
                    )
                    
                    // IP Input Field
                    var ipText by remember(espIp) { mutableStateOf(espIp) }
                    OutlinedTextField(
                        value = ipText,
                        onValueChange = { ipText = it },
                        label = { Text("IP Address ESP32", color = Color.White.copy(alpha = 0.6f)) },
                        colors = darkFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    
                    if (wsStatus.contains("Mencari") || wsStatus.contains("Gagal")) {
                        Text(
                            text = wsStatus.replace("🟢 ", "").replace("🔴 ", ""),
                            color = if (wsStatus.contains("Gagal")) Color(0xFFFF5252) else Color(0xFFFFC107),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Button(
                            onClick = { viewModel.discoverEsp32Ip() },
                            modifier = Modifier.weight(1f).height(48.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2196F3))
                        ) {
                            Text("Cari Otomatis", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        
                        Button(
                            onClick = { 
                                viewModel.setEspIpAddress(ipText)
                                isEditingIp = false
                            },
                            modifier = Modifier.weight(1f).height(48.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676))
                        ) {
                            Text("Simpan Manual", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "IP Alat Terhubung",
                                color = Color.White.copy(alpha = 0.6f),
                                fontSize = 13.sp
                            )
                            Text(
                                text = espIp,
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        
                        OutlinedButton(
                            onClick = { isEditingIp = true },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                        ) {
                            Text("Ubah Hardware")
                        }
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E))
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Tentang Produk",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Green Tech Garden adalah sistem kebun pintar berbasis IoT yang memantau kelembapan tanah dan level pH secara real-time. Sistem ini dilengkapi otomasi pompa cerdas, pemutus arus instan saat tanah kelebihan air, dan penyiraman terjadwal untuk menjaga pertumbuhan tanaman secara optimal dari mana saja.",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 13.sp,
                    lineHeight = 20.sp
                )
                Text(
                    text = "Versi 1.0.0",
                    color = Color(0xFF00E676),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E))
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "Komponen Hardware",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    HardwareItem(name = "ESP32 Controller", desc = "Otak utama sistem yang mengelola sensor, Wi-Fi lokal, server WebSocket, dan modul otomatisasi pompa.")
                    HardwareItem(name = "Sensor Kelembapan Tanah", desc = "Mendeteksi tingkat kadar air tanah secara real-time untuk menentukan kapan tanaman butuh disiram.")
                    HardwareItem(name = "Sensor pH Tanah", desc = "Mengukur keasaman tanah guna memastikan kualitas penyerapan pupuk dan nutrisi optimal.")
                    HardwareItem(name = "Pompa Air & Pupuk", desc = "Relay aktuator untuk menyalurkan air dan pupuk cair secara terjadwal maupun otomatis.")
                    HardwareItem(name = "LED Status Fisik", desc = "Lampu indikator langsung di sirkuit untuk melihat status hidup/mati pompa secara visual.")
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E))
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "Fitur Utama",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    FeatureItem(
                        title = "Local WebSocket Stream",
                        desc = "Transmisi data sensor instan per 2 detik langsung dari ESP32 tanpa delay internet.",
                        detail = "Fitur ini menggunakan protokol WebSocket pada port 81 jaringan lokal. Koneksi tetap terbuka secara dua arah, membuat transmisi data sensor kelembapan dan pH mengalir instan tiap 2 detik tanpa delay internet dan 100% bebas biaya kuota karena data mengalir murni melalui router Wi-Fi rumah."
                    )
                    FeatureItem(
                        title = "Dual Mode Control",
                        desc = "Kontrol pompa instan via WebSocket lokal dengan fallback otomatis ke Supabase cloud.",
                        detail = "Saat HP dan alat berada di Wi-Fi yang sama, perintah kontrol pompa dikirim instan via WebSocket (latensi < 50ms). Jika Anda di luar rumah, sistem otomatis mengalihkan jalur perintah (fallback) lewat server Supabase Cloud agar pompa tetap bisa dikontrol dari jarak jauh."
                    )
                    FeatureItem(
                        title = "Offline Irrigation Schedule",
                        desc = "Jadwal disinkronkan ke memori Flash ESP32, tetap berjalan saat HP tidak ada.",
                        detail = "Semua jadwal penyiraman dikirim dari HP ke memori Flash internal (Preferences) ESP32. ESP32 membaca waktu presisi dari server NTP internet, sehingga penjadwalan penyiraman tetap berjalan tepat waktu secara otomatis meskipun HP Anda mati atau dibawa bepergian."
                    )
                    FeatureItem(
                        title = "Smart Safety Limit & Timeout",
                        desc = "Pompa otomatis mati saat tanah basah (>80%) atau melebihi durasi batas aman (60s/10s).",
                        detail = "Sebagai perlindungan keras (hard-limit), ESP32 otomatis mematikan Pompa Air jika kelembapan tanah terdeteksi > 80% atau menyalakan jika < 60%. Dilengkapi juga batas waktu (Safety Timeout) yang mematikan Pompa Air dalam 60 detik dan Pompa Pupuk dalam 10 detik guna menghindari banjir atau kelebihan pupuk."
                    )
                    FeatureItem(
                        title = "Throttled Cloud Sync",
                        desc = "Data diunggah efisien tiap 60 detik ke Supabase untuk analisis tren grafik jangka panjang.",
                        detail = "Menghemat kuota database cloud Supabase hingga 96%. HP Android menerima data sensor cepat (tiap 2 detik) dari WebSocket lokal untuk tampilan UI instan, namun hanya melakukan unggah berkala (throttling) ke Supabase Cloud setiap 60 detik untuk analisis grafik tren."
                    )
                }
            }
        }

        Button(
            onClick = onLogout,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF00E676),
                contentColor = Color.Black
            )
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Logout,
                contentDescription = "Logout"
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text("Logout", fontWeight = FontWeight.Bold)
        }
        
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
fun HardwareItem(name: String, desc: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .padding(top = 5.dp)
                .size(6.dp)
                .clip(CircleShape)
                .background(Color(0xFF00E676))
        )
        Column {
            Text(
                text = name,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = desc,
                color = Color.White.copy(alpha = 0.65f),
                fontSize = 12.sp,
                lineHeight = 18.sp
            )
        }
    }
}

@Composable
fun FeatureItem(title: String, desc: String, detail: String) {
    var expanded by remember { mutableStateOf(false) }
    
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { expanded = !expanded }
            .animateContentSize()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 5.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFFFC857))
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Default.ArrowDropUp else Icons.Default.ArrowDropDown,
                        contentDescription = "Expand Detail",
                        tint = Color.White.copy(alpha = 0.5f),
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = desc,
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 12.sp,
                    lineHeight = 18.sp
                )
                if (expanded) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = detail,
                        color = Color(0xFFFFC857).copy(alpha = 0.9f),
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.White.copy(alpha = 0.04f), RoundedCornerShape(8.dp))
                            .padding(10.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun AddScheduleDialog(
    initialSchedule: Schedule? = null,
    onDismiss: () -> Unit,
    onSave: (pumpType: String, time: String, days: List<String>, isActive: Boolean) -> Unit,
    title: String = "Tambah Jadwal",
    confirmLabel: String = "Simpan"
) {
    val pumpOptions = listOf(
        "water" to "Air",
        "fertilizer" to "Pupuk",
        "both" to "Air + Pupuk"
    )
    val dayOptions = listOf("Sen", "Sel", "Rab", "Kam", "Jum", "Sab", "Min")
    val initialTimeParts = initialSchedule?.time?.split(":").orEmpty()

    var selectedPumpType by rememberSaveable(initialSchedule?.id) { mutableStateOf(initialSchedule?.pumptype ?: "water") }
    var hourText by rememberSaveable(initialSchedule?.id) { mutableStateOf(initialTimeParts.getOrNull(0).orEmpty()) }
    var minuteText by rememberSaveable(initialSchedule?.id) { mutableStateOf(initialTimeParts.getOrNull(1).orEmpty()) }
    var selectedDays by rememberSaveable(initialSchedule?.id) { mutableStateOf(initialSchedule?.days ?: dayOptions) }
    var isActive by rememberSaveable(initialSchedule?.id) { mutableStateOf(initialSchedule?.isactive ?: true) }
    var validationMessage by rememberSaveable(initialSchedule?.id) { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1A1A1A),
        title = {
            Text(title, color = Color.White)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Pilih jenis penyiraman", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    pumpOptions.forEach { (value, label) ->
                        FilterChip(
                            selected = selectedPumpType == value,
                            onClick = { selectedPumpType = value },
                            label = { Text(label) }
                        )
                    }
                }

                Text("Atur waktu alarm", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = hourText,
                        onValueChange = { hourText = it.filter(Char::isDigit).take(2) },
                        modifier = Modifier.weight(1f),
                        label = { Text("Jam") },
                        placeholder = { Text("07") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedLabelColor = Color(0xFF00E676),
                            unfocusedLabelColor = Color.White.copy(alpha = 0.7f),
                            cursorColor = Color(0xFF00E676),
                            focusedBorderColor = Color(0xFF00E676),
                            unfocusedBorderColor = Color.White.copy(alpha = 0.35f),
                            focusedPlaceholderColor = Color.White.copy(alpha = 0.4f),
                            unfocusedPlaceholderColor = Color.White.copy(alpha = 0.4f)
                        )
                    )
                    OutlinedTextField(
                        value = minuteText,
                        onValueChange = { minuteText = it.filter(Char::isDigit).take(2) },
                        modifier = Modifier.weight(1f),
                        label = { Text("Menit") },
                        placeholder = { Text("30") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedLabelColor = Color(0xFF00E676),
                            unfocusedLabelColor = Color.White.copy(alpha = 0.7f),
                            cursorColor = Color(0xFF00E676),
                            focusedBorderColor = Color(0xFF00E676),
                            unfocusedBorderColor = Color.White.copy(alpha = 0.35f),
                            focusedPlaceholderColor = Color.White.copy(alpha = 0.4f),
                            unfocusedPlaceholderColor = Color.White.copy(alpha = 0.4f)
                        )
                    )
                }

                Text("Pilih hari aktif", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    dayOptions.forEach { day ->
                        FilterChip(
                            selected = day in selectedDays,
                            onClick = {
                                selectedDays = if (day in selectedDays) {
                                    selectedDays - day
                                } else {
                                    selectedDays + day
                                }
                            },
                            label = { Text(day) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Status jadwal", color = Color.White, fontSize = 13.sp)
                        Text(
                            if (isActive) "Aktif dan siap dijalankan" else "Nonaktif sementara",
                            color = Color.White.copy(alpha = 0.6f),
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = isActive,
                        onCheckedChange = { isActive = it }
                    )
                }

                validationMessage?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val formattedTime = formatScheduleTime(hourText, minuteText)
                    when {
                        formattedTime == null -> validationMessage = "Jam harus di antara 00-23 dan menit 00-59."
                        selectedDays.isEmpty() -> validationMessage = "Pilih minimal satu hari."
                        else -> onSave(selectedPumpType, formattedTime, selectedDays, isActive)
                    }
                }
            ) {
                Text(confirmLabel, color = Color(0xFF00E676))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal", color = Color.White.copy(alpha = 0.7f))
            }
        }
    )
}

private fun formatScheduleTime(hourText: String, minuteText: String): String? {
    val hour = hourText.toIntOrNull() ?: return null
    val minute = minuteText.toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return String.format(java.util.Locale.getDefault(), "%02d:%02d", hour, minute)
}

private fun scheduleLabel(pumpType: String): String {
    return when (pumpType.lowercase()) {
        "water" -> "AIR"
        "fertilizer" -> "PUPUK"
        "both" -> "AIR + PUPUK"
        else -> pumpType.uppercase()
    }
}

private fun scheduleDaysLabel(days: List<String>): String {
    val allDays = listOf("Sen", "Sel", "Rab", "Kam", "Jum", "Sab", "Min")
    val normalizedDays = days.distinct()
    return if (normalizedDays.size == allDays.size && normalizedDays.containsAll(allDays)) {
        "Setiap hari"
    } else {
        normalizedDays.joinToString(", ")
    }
}



enum class AppDestinations(val label: String, val icon: ImageVector) {
    CONTROL("Manual", Icons.Default.Settings),
    MONITORING("Home", Icons.Default.Home),
    SCHEDULE("Jadwal", Icons.AutoMirrored.Filled.List),
    PROFILE("Profile", Icons.Default.Person)
}

fun exportTrendToPdf(context: android.content.Context, periodName: String, points: List<SensorTrendPoint>) {
    try {
        val pdfDocument = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
        val page = pdfDocument.startPage(pageInfo)
        val canvas = page.canvas

        val titlePaint = Paint().apply {
            color = AndroidColor.rgb(17, 17, 17)
            textSize = 18f
            isFakeBoldText = true
        }
        
        val subtitlePaint = Paint().apply {
            color = AndroidColor.rgb(100, 100, 100)
            textSize = 11f
        }
        
        val textPaint = Paint().apply {
            color = AndroidColor.rgb(30, 30, 30)
            textSize = 10f
        }

        val headerPaint = Paint().apply {
            color = AndroidColor.rgb(17, 17, 17)
            textSize = 11f
            isFakeBoldText = true
        }
        
        val linePaint = Paint().apply {
            color = AndroidColor.rgb(200, 200, 200)
            strokeWidth = 1f
        }

        var y = 50f
        canvas.drawText("LAPORAN RIWAYAT SENSOR - GREEN TECH GARDEN", 50f, y, titlePaint)
        y += 25f
        canvas.drawText("Kategori Periode: $periodName", 50f, y, subtitlePaint)
        
        val currentDateTime = SimpleDateFormat("dd-MM-yyyy HH:mm:ss", Locale.getDefault()).format(Date())
        y += 18f
        canvas.drawText("Waktu Cetak: $currentDateTime WIB", 50f, y, subtitlePaint)
        y += 35f

        // Draw Table Header
        canvas.drawText("Label / Waktu", 60f, y, headerPaint)
        canvas.drawText("Kelembapan Tanah", 220f, y, headerPaint)
        canvas.drawText("Tingkat pH", 420f, y, headerPaint)
        y += 8f
        canvas.drawLine(50f, y, 545f, y, linePaint)
        y += 20f

        // Filter and Draw Data Rows
        val validPoints = points.filter { it.soilMoisture != null || it.phLevel != null }
        if (validPoints.isEmpty()) {
            canvas.drawText("Belum ada data sensor tercatat pada periode ini.", 60f, y, textPaint)
        } else {
            for (point in validPoints.take(35)) { // Limit to 35 to fit on 1 page comfortably
                val moistureText = point.soilMoisture?.let { String.format(Locale.US, "%.1f %%", it) } ?: "--"
                val phText = point.phLevel?.let { String.format(Locale.US, "%.2f", it) } ?: "--"
                
                canvas.drawText(point.label, 60f, y, textPaint)
                canvas.drawText(moistureText, 220f, y, textPaint)
                canvas.drawText(phText, 420f, y, textPaint)
                
                y += 6f
                canvas.drawLine(50f, y, 545f, y, Paint().apply {
                    color = AndroidColor.rgb(240, 240, 240)
                    strokeWidth = 0.5f
                })
                y += 16f
            }
        }

        // Draw footer
        y = 800f
        canvas.drawLine(50f, y, 545f, y, linePaint)
        y += 15f
        canvas.drawText("© Smart Garden x Universitas Harkat Negeri Tegal - Dokumen Resmi IoT", 50f, y, Paint().apply {
            color = AndroidColor.GRAY
            textSize = 9f
            textAlign = Paint.Align.LEFT
        })

        pdfDocument.finishPage(page)

        val fileName = "smartgarden_history_${periodName.lowercase()}_${System.currentTimeMillis()}.pdf"
        var outputStream: OutputStream? = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri: Uri? = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
            if (uri != null) {
                outputStream = resolver.openOutputStream(uri)
            }
        } else {
            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val file = File(downloadsDir, fileName)
            outputStream = FileOutputStream(file)
        }

        if (outputStream != null) {
            pdfDocument.writeTo(outputStream)
            pdfDocument.close()
            outputStream.close()
            Toast.makeText(context, "PDF berhasil disimpan di folder Download:\n$fileName", Toast.LENGTH_LONG).show()
        } else {
            pdfDocument.close()
            Toast.makeText(context, "Gagal membuka folder Download untuk menyimpan PDF", Toast.LENGTH_SHORT).show()
        }
    } catch (e: Exception) {
        e.printStackTrace()
        Toast.makeText(context, "Gagal ekspor PDF: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}
