package edu.virginia.cs4720.eta.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import edu.virginia.cs4720.eta.data.GoogleCalendar
import edu.virginia.cs4720.eta.data.LocationRepository
import edu.virginia.cs4720.eta.data.StepCounter
import kotlinx.coroutines.launch

/**
 * Settings → Privacy & permissions: what ETA can use right now, why, and a way to change each.
 * Android doesn't let apps turn their own permissions off, so "Android settings" opens ETA's
 * page in the system settings. Statuses re-check whenever you come back to the app.
 */
@Composable
fun PrivacySection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val gStatus by GoogleCalendar.status.collectAsStateWithLifecycle()

    // Bumped on resume so the statuses below are read again (you may have changed them in Android settings).
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val locationOn = remember(tick) { LocationRepository.hasPermission(context) }
    val stepsOn = remember(tick) { StepCounter.hasPermission(context) }
    var note by rememberSaveable { mutableStateOf<String?>(null) }
    // Check Calendar quietly so the status is right even if you haven't opened the Calendar tab yet.
    LaunchedEffect(Unit) { if (gStatus == GoogleCalendar.Status.Off) GoogleCalendar.refresh(context) }

    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        tick++
        if (r.values.none { it }) note = "Location wasn't allowed. If no dialog appeared, Android has stopped asking: use Android settings."
    }
    val stepsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        tick++
        if (!granted) note = "Physical activity wasn't allowed. If no dialog appeared, Android has stopped asking: use Android settings."
    }
    fun openAppSettings() {
        context.startActivity(
            Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
    fun openGoogleConnections() {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://myaccount.google.com/connections")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Privacy & permissions", fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Text("What ETA can use, and why. Nothing here is shared with friends unless you share a plan or route.",
            fontSize = 13.sp, color = Quiet)
        note?.let { NoticeBox(it) }

        PermissionRow(
            color = Mustard,
            title = "Location",
            status = if (locationOn) "Allowed" else "Not allowed",
            why = "Leave-by countdowns, directions and recording routes. Only while ETA is open; never in the background.",
        ) {
            if (!locationOn) {
                SecondaryButton("Allow", {
                    locationLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                })
            }
            TextButton(onClick = ::openAppSettings) { Text("Android settings", color = Ink) }
        }

        PermissionRow(
            color = Sage,
            title = "Physical activity (steps)",
            status = if (stepsOn) "Allowed" else "Not allowed",
            why = "Counts steps only while you record a walk or navigate, to learn your walking pace. Pace stays on this phone.",
        ) {
            if (!stepsOn && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                SecondaryButton("Allow", { stepsLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION) })
            }
            TextButton(onClick = ::openAppSettings) { Text("Android settings", color = Ink) }
        }

        val calendarOn = gStatus == GoogleCalendar.Status.Connected
        PermissionRow(
            color = Sky,
            title = "Google Calendar",
            status = when (gStatus) {
                GoogleCalendar.Status.Connected -> "Connected (read-only)"
                GoogleCalendar.Status.Loading -> "Checking…"
                GoogleCalendar.Status.Disconnected -> "Off"
                else -> "Not connected"
            },
            why = "Shows your events on the Calendar tab. Read-only, kept in memory; an event is saved only when you make it a plan.",
        ) {
            if (calendarOn) {
                SecondaryButton("Disconnect", { scope.launch { GoogleCalendar.disconnect(context) } })
            } else {
                Text("Connect from the Calendar tab", fontSize = 13.sp, color = Quiet, modifier = Modifier.padding(end = 8.dp))
            }
            TextButton(onClick = ::openGoogleConnections) { Text("Google Account", color = Ink) }
        }
    }
}

@Composable
private fun PermissionRow(
    color: Color,
    title: String,
    status: String,
    why: String,
    actions: @Composable () -> Unit,
) {
    Row(Modifier.fillMaxWidth().border(1.dp, Line).background(Paper).height(IntrinsicSize.Min)) {
        Box(Modifier.width(8.dp).fillMaxHeight().background(color))
        Column(Modifier.weight(1f).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(status, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    color = if (status.startsWith("Allowed") || status.startsWith("Connected")) Ink else Quiet)
            }
            Text(why, fontSize = 13.sp, color = Quiet)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                actions()
            }
        }
    }
}
