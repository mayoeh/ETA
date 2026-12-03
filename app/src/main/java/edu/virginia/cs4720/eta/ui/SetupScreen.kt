package edu.virginia.cs4720.eta.ui

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.firebase.auth.FirebaseAuth
import edu.virginia.cs4720.eta.data.GoogleCalendar
import edu.virginia.cs4720.eta.data.LocationRepository
import edu.virginia.cs4720.eta.data.SettingsRepository
import kotlinx.coroutines.launch

/**
 * "Before you start", shown once per account right after its first sign-in.
 *
 * When ETA asks for what:
 * - Location: here, because the very next screen (Today's leave-by countdown) needs it.
 *   Explaining first, then showing Android's dialog, means the request is never a surprise.
 * - Google Calendar: here, the moment you've just chosen to sign in with Google. It's read-only.
 * - Physical activity (steps): NOT here. It's asked when you first record a walk or start
 *   navigating, the only times steps are counted, so the reason is obvious when you're asked.
 * Everything can be skipped and allowed later from the screen that uses it.
 */
class SetupViewModel(private val app: Application) : AndroidViewModel(app) {
    private val uid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()

    fun connectCalendar() {
        viewModelScope.launch { GoogleCalendar.refresh(app, userAsked = true) }
    }

    fun finishConsent(data: Intent?) {
        viewModelScope.launch { GoogleCalendar.finishConsent(app, data) }
    }

    fun finish(onDone: () -> Unit) {
        viewModelScope.launch {
            if (uid.isNotEmpty()) SettingsRepository(app).markSetupDone(uid)
            onDone()
        }
    }
}

@Composable
fun SetupScreen(onDone: () -> Unit, vm: SetupViewModel = viewModel()) {
    val context = LocalContext.current
    val gStatus by GoogleCalendar.status.collectAsStateWithLifecycle()
    val gError by GoogleCalendar.error.collectAsStateWithLifecycle()
    var locationOn by rememberSaveable { mutableStateOf(LocationRepository.hasPermission(context)) }
    var locationAsked by rememberSaveable { mutableStateOf(false) }
    var calendarAsked by rememberSaveable { mutableStateOf(false) }

    // This screen asks for calendar access, so the Calendar tab shouldn't pop the same screen again.
    LaunchedEffect(Unit) { GoogleCalendar.autoAsked = true }

    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        locationOn = result.values.any { it }
        locationAsked = true
    }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) vm.finishConsent(result.data) else GoogleCalendar.declined()
    }
    // "Connect" first checks silently; if Google needs to ask, open its consent screen.
    LaunchedEffect(gStatus, calendarAsked) {
        val intent = GoogleCalendar.consentIntent
        if (calendarAsked && gStatus == GoogleCalendar.Status.NeedsConsent && intent != null) {
            calendarAsked = false
            consent.launch(IntentSenderRequest.Builder(intent.intentSender).build())
        }
    }
    val calendarOn = gStatus == GoogleCalendar.Status.Connected

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Spacer(Modifier.height(12.dp))
        MapLines(Modifier.fillMaxWidth().height(110.dp).border(1.dp, Line), seed = 26)
        Text("Before you start", fontSize = 34.sp, fontFamily = Alata)
        Text("ETA asks for each thing when it's needed, and tells you why. You can change any of these later.",
            fontSize = 16.sp, color = Quiet)

        AskCard(
            color = Mustard,
            title = "Your location",
            why = "To count down to when you should leave and give directions. Only while ETA is open; " +
                "your position goes to Google Routes to time the trip and isn't saved.",
            done = locationOn,
            doneText = "Allowed",
            note = if (locationAsked && !locationOn) "Not allowed. Plans can still leave from a saved place like Home." else null,
            button = "Allow location",
            onClick = {
                locationLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            },
        )

        AskCard(
            color = Sky,
            title = "Google Calendar",
            why = "Shows your schedule on the Calendar tab so you can turn events into plans. Read-only; " +
                "events are only saved when you make one a plan.",
            done = calendarOn,
            doneText = "Connected",
            note = when {
                gStatus == GoogleCalendar.Status.Loading -> "Connecting…"
                gStatus == GoogleCalendar.Status.Failed -> gError
                else -> null
            },
            button = "Connect Google Calendar",
            onClick = {
                calendarAsked = true
                vm.connectCalendar()
            },
        )

        AskCard(
            color = Sage,
            title = "Physical activity (steps)",
            why = "Counts your steps to learn your walking pace. We'll ask the first time you record a walk " +
                "or start navigating, since that's the only time steps are counted.",
            done = false,
            doneText = "",
            note = null,
            button = null,
            onClick = {},
        )

        PrimaryButton(
            if (locationOn || calendarOn) "Continue" else "Skip for now",
            { vm.finish(onDone) },
            Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 24.dp),
        )
    }
}

@Composable
private fun AskCard(
    color: Color,
    title: String,
    why: String,
    done: Boolean,
    doneText: String,
    note: String?,
    button: String?,
    onClick: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().border(1.dp, Line).background(Paper).height(IntrinsicSize.Min)) {
        Box(Modifier.width(10.dp).fillMaxHeight().background(color))
        Column(Modifier.weight(1f).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, fontFamily = Alata, fontSize = 19.sp)
            Text(why, fontSize = 14.sp, color = Quiet)
            note?.let { Text(it, fontSize = 13.sp, color = Ink) }
            when {
                done -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("✓ $doneText", fontWeight = FontWeight.Bold)
                }
                button != null -> SecondaryButton(button, onClick)
            }
        }
    }
}
