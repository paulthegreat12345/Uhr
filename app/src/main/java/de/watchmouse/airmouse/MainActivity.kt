package de.watchmouse.airmouse

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText

/**
 * Wear OS Hauptansicht für Samsung Galaxy Watch 7 (40mm / 44mm rundes Display).
 * Bietet Schnellverbindung zum Galaxy S25, AirMouse-Steuerung und Touch-Backup-Tasten.
 */
class MainActivity : ComponentActivity() {

    private var boundService by mutableStateOf<BluetoothHidMouseService?>(null)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as BluetoothHidMouseService.LocalBinder
            boundService = binder.getService()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            boundService = null
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        startAndBindHidService()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val permissions = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
                add(Manifest.permission.BLUETOOTH_SCAN)
                add(Manifest.permission.BLUETOOTH_ADVERTISE)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        permissionLauncher.launch(permissions.toTypedArray())

        setContent {
            MaterialTheme {
                WatchAirMouseScreen(service = boundService)
            }
        }
    }

    private fun startAndBindHidService() {
        val intent = Intent(this, BluetoothHidMouseService::class.java)
        startForegroundService(intent)
        bindService(intent, connection, Context.BIND_AUTO_CREATE)
    }

    override fun onDestroy() {
        if (boundService != null) {
            unbindService(connection)
        }
        super.onDestroy()
    }
}

@SuppressLint("MissingPermission")
@Composable
fun WatchAirMouseScreen(service: BluetoothHidMouseService?) {
    val uiState = service?.state?.collectAsState()?.value ?: HidServiceState()
    val pairedDevices = service?.getPairedDevices().orEmpty()

    Scaffold(
        timeText = { TimeText() }
    ) {
        ScalingLazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0A0F1A)),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "Watch7 AirMouse",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = uiState.connectedDeviceName?.let { "Verbunden: $it" }
                            ?: "Wähle dein Galaxy S25",
                        fontSize = 11.sp,
                        color = if (uiState.connectedDeviceName != null) Color(0xFF4ADE80) else Color(0xFF94A3B8)
                    )
                }
            }

            if (uiState.connectedDeviceName != null) {
                item {
                    Chip(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            if (uiState.isAirMouseActive) service?.stopAirMouse()
                            else service?.startAirMouse()
                        },
                        label = {
                            Text(if (uiState.isAirMouseActive) "AirMouse pausieren" else "AirMouse starten")
                        },
                        colors = ChipDefaults.primaryChipColors(
                            backgroundColor = if (uiState.isAirMouseActive) Color(0xFF2563EB) else Color(0xFF1E293B)
                        )
                    )
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            modifier = Modifier.weight(1f).height(42.dp),
                            onClick = { service?.triggerManualClick(rightClick = false) },
                            colors = ButtonDefaults.secondaryButtonColors()
                        ) {
                            Text("Links", fontSize = 11.sp)
                        }
                        Button(
                            modifier = Modifier.weight(1f).height(42.dp),
                            onClick = { service?.triggerManualClick(rightClick = true) },
                            colors = ButtonDefaults.secondaryButtonColors()
                        ) {
                            Text("Rechts", fontSize = 11.sp)
                        }
                    }
                }

                item {
                    Chip(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { service?.toggleScrollMode() },
                        label = {
                            Text(if (uiState.scrollMode) "Scroll-Modus: AN" else "Scroll-Modus: AUS")
                        },
                        colors = ChipDefaults.secondaryChipColors()
                    )
                }

                item {
                    Text(
                        text = uiState.lastGestureLabel,
                        fontSize = 11.sp,
                        color = Color(0xFFCBD5E1),
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            } else {
                items(pairedDevices) { device ->
                    Chip(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { service?.connectToHost(device) },
                        label = { Text(device.name ?: device.address, maxLines = 1) },
                        colors = ChipDefaults.secondaryChipColors()
                    )
                }
                if (pairedDevices.isEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Kopple zuerst dein Galaxy S25 in den Bluetooth-Einstellungen der Watch.",
                            fontSize = 11.sp,
                            color = Color(0xFF94A3B8),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}
