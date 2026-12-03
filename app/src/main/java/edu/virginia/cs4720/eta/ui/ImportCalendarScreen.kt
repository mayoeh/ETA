package edu.virginia.cs4720.eta.ui

import android.Manifest
import android.app.Application
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.firebase.auth.FirebaseAuth
import edu.virginia.cs4720.eta.data.CalendarEvent
import edu.virginia.cs4720.eta.data.CalendarImport
import edu.virginia.cs4720.eta.data.GoogleCalendar
import edu.virginia.cs4720.eta.data.PlanRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The list of upcoming calendar events; lives in a ViewModel so it survives rotation. */
class ImportCalendarViewModel(app: Application) : AndroidViewModel(app) {
    private val uid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
    private val calendar = CalendarImport(app)

    /** Connected to Google Calendar? Then list those events; otherwise the phone's calendars. */
    val fromGoogle: Boolean = GoogleCalendar.status.value == GoogleCalendar.Status.Connected

    val events = MutableStateFlow<List<CalendarEvent>>(emptyList())
    val alreadyAdded = MutableStateFlow<Set<String>>(emptySet())
    val loaded = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)

    fun load() {
        viewModelScope.launch {
            runCatching {
                events.value = if (fromGoogle) {
                    val from = LocalDate.now().atStartOfDay()
                    val to = from.plusDays(15)
                    GoogleCalendar.events.value.filter { !it.begin.isBefore(from) && it.begin.isBefore(to) }
                } else {
                    withContext(Dispatchers.IO) { calendar.upcoming() }
                }
                if (uid.isNotEmpty()) {
                    alreadyAdded.value = PlanRepository.observe(uid).first()
                        .map { it.importKey }.filter { it.isNotBlank() }.toSet()
                }
            }.onFailure { message.value = "Couldn't read your calendar: ${it.message}" }
            loaded.value = true
        }
    }
}

private val dayFormat = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportCalendarScreen(
    onDone: () -> Unit,
    onPick: (CalendarEvent) -> Unit,
    vm: ImportCalendarViewModel = viewModel(),
) {
    val context = LocalContext.current
    val events by vm.events.collectAsStateWithLifecycle()
    val added by vm.alreadyAdded.collectAsStateWithLifecycle()
    val loaded by vm.loaded.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.load()
    }
    val canRead = vm.fromGoogle || CalendarImport.hasPermission(context)
    LaunchedEffect(Unit) {
        if (canRead) {
            if (!vm.loaded.value) vm.load()
        } else {
            permission.launch(Manifest.permission.READ_CALENDAR)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Add from calendar", fontWeight = FontWeight.Bold) },
                navigationIcon = { TextButton(onClick = onDone) { Text("<", color = Ink, fontSize = 18.sp) } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {
            if (!canRead) {
                NoticeBox("Connect Google Calendar on the Calendar tab, or allow access to this phone's calendars.")
                Spacer(Modifier.height(8.dp))
                PrimaryButton("Allow calendar access", { permission.launch(Manifest.permission.READ_CALENDAR) },
                    Modifier.fillMaxWidth())
                return@Column
            }

            Text(
                (if (vm.fromGoogle) "Your Google Calendar, next 2 weeks. " else "This phone's calendars, next 2 weeks. ") +
                    "Tap an event to make it a plan; you'll pick the destination, where you're leaving from, " +
                    "and how you're getting there.",
                fontSize = 14.sp, color = Quiet,
            )
            Spacer(Modifier.height(8.dp))
            message?.let { NoticeBox(it); Spacer(Modifier.height(8.dp)) }

            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (loaded && events.isEmpty()) {
                    item { NoticeBox("No timed events in the next 2 weeks.") }
                }
                items(events, key = { it.importKey }) { e ->
                    EventRow(e, done = e.importKey in added, onClick = { onPick(e) })
                }
                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }
}

@Composable
private fun EventRow(event: CalendarEvent, done: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .border(1.dp, if (done) Quiet else Line)
            .background(if (done) Tint else Paper)
            .clickable(enabled = !done, onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(event.title, fontWeight = FontWeight.Bold, color = if (done) Quiet else Ink,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${event.begin.toLocalDate().format(dayFormat)} · ${Fmt.time(event.begin.toLocalTime())} – " +
                    Fmt.time(event.end.toLocalTime()),
                fontSize = 13.sp, color = Quiet,
            )
            Text(event.location.ifBlank { "No location (you'll choose one)" }, fontSize = 13.sp, color = Quiet,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(if (done) "Added" else "Add >", fontWeight = FontWeight.Bold, fontSize = 13.sp,
            color = if (done) Quiet else Ink, modifier = Modifier.padding(start = 8.dp))
    }
}
