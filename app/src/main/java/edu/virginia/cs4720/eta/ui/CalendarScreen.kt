package edu.virginia.cs4720.eta.ui

import kotlinx.coroutines.CancellationException
import edu.virginia.cs4720.eta.data.SharedPlanActions
import edu.virginia.cs4720.eta.data.SharedPlan
import edu.virginia.cs4720.eta.data.ShareResponse
import edu.virginia.cs4720.eta.data.ShareRepository
import edu.virginia.cs4720.eta.data.Share
import edu.virginia.cs4720.eta.data.SettingsRepository
import edu.virginia.cs4720.eta.data.Settings
import edu.virginia.cs4720.eta.data.FriendRepository
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.AlertDialog
import android.app.Activity
import android.app.Application
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.firebase.auth.FirebaseAuth
import edu.virginia.cs4720.eta.data.CalendarEvent
import edu.virginia.cs4720.eta.data.GoogleCalendar
import edu.virginia.cs4720.eta.data.Plan
import edu.virginia.cs4720.eta.data.PlanRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

class CalendarViewModel(private val app: Application) : AndroidViewModel(app) {
    private val uid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
    val plans = MutableStateFlow<List<Plan>>(emptyList())
    val error = MutableStateFlow<String?>(null)
    private val settingsRepo = SettingsRepository(app)
    val settings = MutableStateFlow(Settings())
    /** Plans friends shared with you (live) and who your friends are, for the "shared" blocks. */
    val shares = MutableStateFlow<List<Share>>(emptyList())
    val friendIds = MutableStateFlow<Set<String>>(emptySet())
    val notice = MutableStateFlow<String?>(null)

    init {
        if (uid.isNotEmpty()) {
            viewModelScope.launch {
                PlanRepository.observe(uid)
                    .catch { error.value = it.message }
                    .collect { plans.value = it }
            }
            viewModelScope.launch { settingsRepo.settings.collect { settings.value = it } }
            viewModelScope.launch {
                ShareRepository.observeSharedWithMe(uid).catch { }.collect { shares.value = it }
            }
            viewModelScope.launch {
                FriendRepository.observeFriends(uid).catch { }.collect { f -> friendIds.value = f.map { it.uid }.toSet() }
            }
        }
    }

    /** Add a friend's shared plan to your own plans (gets your leave-by countdown). */
    fun accept(sp: SharedPlan) {
        viewModelScope.launch {
            try {
                SharedPlanActions.accept(uid, sp, settings.value)
                settingsRepo.undeclineShare(sp.share.id)
                notice.value = "Added \"${sp.plan.title}\" to your plans. It leaves from your location; open it to change that."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice.value = "Couldn't add it: ${e.message}"
            }
        }
    }

    /** Hide a friend's shared plan from your calendar (it stays in Friends → Shared with me). */
    fun decline(sp: SharedPlan) {
        viewModelScope.launch {
            settingsRepo.declineShare(sp.share.id)
            notice.value = "Declined \"${sp.plan.title}\". You can still add it from Friends → Shared with me."
        }
    }

    fun dismissNotice() { notice.value = null }

    /** Signed in with Google (not email/password)? Then we ask for calendar access on our own. */
    val isGoogleUser: Boolean =
        FirebaseAuth.getInstance().currentUser?.providerData?.any { it.providerId == "google.com" } == true

    fun refreshGoogle(userAsked: Boolean = false) {
        viewModelScope.launch { GoogleCalendar.refresh(app, userAsked) }
    }

    fun finishConsent(data: Intent?) {
        viewModelScope.launch { GoogleCalendar.finishConsent(app, data) }
    }
}

private const val FIRST_HOUR = 7     // week grid shows 7 AM ...
private const val LAST_HOUR = 22     // ... to 10 PM
private val HOUR_HEIGHT = 44.dp
private val TIME_COL = 44.dp

private val monthTitle = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)
private val dayTitle = DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.US)
private val shortDay = DateTimeFormatter.ofPattern("MMM d", Locale.US)
private val dowShort = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")

/** Sunday that starts the week containing [d]. */
private fun weekStart(d: LocalDate): LocalDate = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))

private fun hourLabel(h: Int): String = when {
    h == 0 -> "12 AM"
    h < 12 -> "$h AM"
    h == 12 -> "12 PM"
    else -> "${h - 12} PM"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(
    onAddPlan: (String) -> Unit,
    onOpenPlan: (String) -> Unit,
    onImport: () -> Unit,
    onImportEvent: (CalendarEvent) -> Unit,
    vm: CalendarViewModel = viewModel(),
) {
    val plans by vm.plans.collectAsStateWithLifecycle()
    val gStatus by GoogleCalendar.status.collectAsStateWithLifecycle()
    val gAll by GoogleCalendar.events.collectAsStateWithLifecycle()
    val gError by GoogleCalendar.error.collectAsStateWithLifecycle()
    // Hide Google events you've already turned into plans, so they don't show twice.
    val importedKeys = plans.map { it.importKey }.filter { it.isNotBlank() }.toSet()
    val gEvents = gAll.filter { it.importKey !in importedKeys }
    // Friends' shared plans you haven't added or declined yet.
    val shares by vm.shares.collectAsStateWithLifecycle()
    val friendIds by vm.friendIds.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    val pendingShared = SharedPlan.from(shares, friendIds, plans, settings.declinedShares)
        .filter { it.second == ShareResponse.Pending }.map { it.first }
    var openShareId by rememberSaveable { mutableStateOf<String?>(null) }
    val openShared = pendingShared.firstOrNull { it.share.id == openShareId }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) vm.finishConsent(result.data) else GoogleCalendar.declined()
    }
    // Set when you tap Connect, so Google's consent screen opens once the check says it's needed.
    var connectRequested by remember { mutableStateOf(false) }
    fun connect() {
        val intent = GoogleCalendar.consentIntent
        if (gStatus == GoogleCalendar.Status.NeedsConsent && intent != null) {
            consent.launch(IntentSenderRequest.Builder(intent.intentSender).build())
        } else {
            connectRequested = true
            vm.refreshGoogle(userAsked = true)
        }
    }
    LaunchedEffect(gStatus, connectRequested) {
        val intent = GoogleCalendar.consentIntent
        if (connectRequested && gStatus == GoogleCalendar.Status.NeedsConsent && intent != null) {
            connectRequested = false
            consent.launch(IntentSenderRequest.Builder(intent.intentSender).build())
        }
    }
    // Every time the Calendar opens: quietly refresh (no UI if you've already allowed access).
    LaunchedEffect(Unit) { vm.refreshGoogle() }
    // Signed in with Google: show the "allow calendar access" screen once, without a tap.
    LaunchedEffect(gStatus) {
        if (gStatus == GoogleCalendar.Status.NeedsConsent && vm.isGoogleUser && !GoogleCalendar.autoAsked) {
            GoogleCalendar.autoAsked = true
            connect()
        }
    }
    val error by vm.error.collectAsStateWithLifecycle()
    var view by rememberSaveable { mutableStateOf("week") }
    // Selected day, kept as text so rememberSaveable can store it.
    var selectedIso by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    val selected = LocalDate.parse(selectedIso)
    val today = LocalDate.now()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Calendar", fontWeight = FontWeight.Bold) },
                actions = { TextButton(onClick = onImport) { Text("Import", color = Ink, fontWeight = FontWeight.Bold) } },
            )
        },
        floatingActionButton = { PrimaryButton("+ Add plan", { onAddPlan(selectedIso) }) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {
            error?.let { NoticeBox(it) }
            notice?.let { Box(Modifier.clickable(onClick = vm::dismissNotice).padding(bottom = 6.dp)) { NoticeBox(it) } }
            ChoiceRow(listOf("week" to "Week", "month" to "Month"), view, { view = it })
            GoogleCalendarBar(gStatus, gAll.size, gError, onConnect = ::connect, onRefresh = vm::refreshGoogle)

            // Previous / next week or month, with the range in the middle.
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                SecondaryButton("<", {
                    selectedIso = (if (view == "week") selected.minusWeeks(1) else selected.minusMonths(1)).toString()
                })
                val title = if (view == "week") {
                    val s = weekStart(selected)
                    "${s.format(shortDay)} – ${s.plusDays(6).format(shortDay)}"
                } else {
                    YearMonth.from(selected).format(monthTitle)
                }
                Text(title, modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 17.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                SecondaryButton(">", {
                    selectedIso = (if (view == "week") selected.plusWeeks(1) else selected.plusMonths(1)).toString()
                })
            }
            if (selected != today) {
                TextButton(onClick = { selectedIso = today.toString() }) { Text("Jump to today", color = Ink) }
            }

            if (view == "week") {
                WeekGrid(plans, gEvents, pendingShared, weekStart(selected), today, onOpenPlan, onImportEvent,
                    onOpenShared = { openShareId = it.share.id })
            } else {
                MonthGrid(plans, gEvents, pendingShared, selected, today, onSelect = { selectedIso = it.toString() })
                DayList(plans, gEvents, pendingShared, selected, onOpenPlan, onImportEvent,
                    onOpenShared = { openShareId = it.share.id })
            }
        }
    }

    openShared?.let { sp ->
        SharedPlanDialog(
            sp = sp,
            onAccept = { vm.accept(sp); openShareId = null },
            onDecline = { vm.decline(sp); openShareId = null },
            onLeave = { openShareId = null },
        )
    }
}

/** First name only, to keep calendar blocks short. */
private fun firstName(name: String) = name.trim().substringBefore(' ').ifBlank { "Friend" }

/** A friend's shared plan: add it, decline it, or leave it on your calendar undecided. */
@Composable
private fun SharedPlanDialog(sp: SharedPlan, onAccept: () -> Unit, onDecline: () -> Unit, onLeave: () -> Unit) {
    val p = sp.plan
    val whenText = if (p.repeatDays.isNotEmpty()) "Every " + p.repeatDays.joinToString(", ") { it.lowercase().replaceFirstChar(Char::uppercase) }
    else runCatching { LocalDate.parse(p.date).format(dayTitle) }.getOrDefault(p.date)
    AlertDialog(
        onDismissRequest = onLeave,
        containerColor = Cream,
        title = { Text(p.title, fontFamily = Alata) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${sp.share.ownerName} shared this plan with you.", color = Quiet, fontSize = 14.sp)
                Text("$whenText · ${Fmt.time(p.localTime())} – ${Fmt.time(p.localEndTime())}", fontWeight = FontWeight.Bold)
                Text("${p.destName} · ${p.category}", fontSize = 14.sp)
                Spacer(Modifier.height(4.dp))
                Text("Add it to get your own leave-by countdown from where you are. Decline hides it from your calendar. " +
                    "Not sure yet? Leave it here.", fontSize = 13.sp, color = Quiet)
            }
        },
        confirmButton = { PrimaryButton("Add to my plans", onAccept) },
        dismissButton = {
            Row {
                TextButton(onClick = onDecline) { Text("Decline", color = Ink) }
                TextButton(onClick = onLeave) { Text("Leave it", color = Ink) }
            }
        },
    )
}

@Composable
private fun WeekGrid(
    plans: List<Plan>,
    gEvents: List<CalendarEvent>,
    shared: List<SharedPlan>,
    start: LocalDate,
    today: LocalDate,
    onOpenPlan: (String) -> Unit,
    onImportEvent: (CalendarEvent) -> Unit,
    onOpenShared: (SharedPlan) -> Unit,
) {
    val days = (0..6).map { start.plusDays(it.toLong()) }
    Column(Modifier.fillMaxSize()) {
        // Day headers
        Row(Modifier.fillMaxWidth().border(1.dp, Line)) {
            Box(Modifier.width(TIME_COL))
            days.forEachIndexed { i, d ->
                val isToday = d == today
                Column(
                    Modifier.weight(1f).background(if (isToday) Fill else Paper).padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(dowShort[i], fontSize = 11.sp, color = if (isToday) OnFill else Quiet)
                    Text("${d.dayOfMonth}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (isToday) OnFill else Ink)
                }
            }
        }
        // Hour grid with plan blocks, scrolls vertically.
        val hours = LAST_HOUR - FIRST_HOUR
        BoxWithConstraints(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
        ) {
            val colWidth: Dp = (maxWidth - TIME_COL) / 7
            Box(Modifier.fillMaxWidth().height(HOUR_HEIGHT * hours + 72.dp)) {
                for (h in 0 until hours) {
                    Box(
                        Modifier
                            .offset(y = HOUR_HEIGHT * h)
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(GridLine),
                    )
                    Text(
                        hourLabel(FIRST_HOUR + h),
                        modifier = Modifier.offset(x = 2.dp, y = HOUR_HEIGHT * h + 2.dp),
                        fontSize = 10.sp,
                        color = Quiet,
                    )
                }
                // Google Calendar events first (outlined, grey text), so ETA plans draw on top.
                days.forEachIndexed { i, d ->
                    gEvents.filter { it.begin.toLocalDate() == d }.forEach { e ->
                        val startH = e.begin.hour + e.begin.minute / 60f
                        val endH = if (e.end.toLocalDate() == d) e.end.hour + e.end.minute / 60f else 24f
                        val top = (startH - FIRST_HOUR).coerceIn(0f, hours.toFloat())
                        val bottom = (endH - FIRST_HOUR).coerceIn(top + 0.4f, hours.toFloat() + 1f)
                        Box(
                            Modifier
                                .offset(x = TIME_COL + colWidth * i + 1.dp, y = HOUR_HEIGHT * top + 1.dp)
                                .width(colWidth - 2.dp)
                                .height(HOUR_HEIGHT * (bottom - top) - 2.dp)
                                .border(1.dp, Quiet)
                                .background(Paper)
                                .clickable { onImportEvent(e) }
                                .padding(2.dp),
                        ) {
                            Text("G · ${e.title}", fontSize = 10.sp, color = Quiet, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                // Friends' shared plans waiting for an answer: paper with a category stripe and their name.
                days.forEachIndexed { i, d ->
                    shared.filter { it.plan.occursOn(d) }.forEach { sp ->
                        val p = sp.plan
                        val startH = p.localTime().hour + p.localTime().minute / 60f
                        val endH = p.localEndTime().hour + p.localEndTime().minute / 60f
                        val top = (startH - FIRST_HOUR).coerceIn(0f, hours.toFloat())
                        val bottom = (endH - FIRST_HOUR).coerceIn(top + 0.4f, hours.toFloat() + 1f)
                        Row(
                            Modifier
                                .offset(x = TIME_COL + colWidth * i + 1.dp, y = HOUR_HEIGHT * top + 1.dp)
                                .width(colWidth - 2.dp)
                                .height(HOUR_HEIGHT * (bottom - top) - 2.dp)
                                .border(1.dp, Line)
                                .background(Paper)
                                .clickable { onOpenShared(sp) },
                        ) {
                            Box(Modifier.width(3.dp).fillMaxHeight().background(categoryColor(p.category)))
                            Text("${firstName(sp.share.ownerName)} · ${p.title}", fontSize = 10.sp, maxLines = 3,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(2.dp))
                        }
                    }
                }
                days.forEachIndexed { i, d ->
                    plans.filter { it.occursOn(d) }.forEach { p ->
                        val startH = p.localTime().hour + p.localTime().minute / 60f
                        val endH = p.localEndTime().hour + p.localEndTime().minute / 60f
                        val top = (startH - FIRST_HOUR).coerceIn(0f, hours.toFloat())
                        val bottom = (endH - FIRST_HOUR).coerceIn(top + 0.4f, hours.toFloat() + 1f)
                        Box(
                            Modifier
                                .offset(x = TIME_COL + colWidth * i + 1.dp, y = HOUR_HEIGHT * top + 1.dp)
                                .width(colWidth - 2.dp)
                                .height(HOUR_HEIGHT * (bottom - top) - 2.dp)
                                .border(1.dp, Line)
                                .background(categoryColor(p.category))
                                .clickable { onOpenPlan(p.id) }
                                .padding(2.dp),
                        ) {
                            Text(p.title, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthGrid(plans: List<Plan>, gEvents: List<CalendarEvent>, shared: List<SharedPlan>, selected: LocalDate, today: LocalDate, onSelect: (LocalDate) -> Unit) {
    val month = YearMonth.from(selected)
    val first = month.atDay(1)
    val leading = first.dayOfWeek.value % 7   // blanks before day 1 (Sunday-first)
    val cells: List<LocalDate?> = List(leading) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth()) {
            listOf("S", "M", "T", "W", "T", "F", "S").forEach {
                Text(it, modifier = Modifier.weight(1f), fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for (i in 0 until 7) {
                    val d = week.getOrNull(i)
                    if (d == null) {
                        Box(Modifier.weight(1f).height(44.dp))
                    } else {
                        val on = d == selected
                        val count = plans.count { it.occursOn(d) } + gEvents.count { it.begin.toLocalDate() == d } +
                            shared.count { it.plan.occursOn(d) }
                        Column(
                            Modifier
                                .weight(1f)
                                .height(44.dp)
                                .border(if (d == today) 2.dp else 1.dp, if (on || d == today) Line else GridLine)
                                .background(if (on) Fill else Paper)
                                .selectable(selected = on, onClick = { onSelect(d) }, role = Role.Button),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text("${d.dayOfMonth}", fontSize = 14.sp, color = if (on) OnFill else Ink)
                            Text("•".repeat(count.coerceAtMost(3)), fontSize = 10.sp, color = if (on) OnFill else Ink)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayList(
    plans: List<Plan>,
    gEvents: List<CalendarEvent>,
    shared: List<SharedPlan>,
    day: LocalDate,
    onOpenPlan: (String) -> Unit,
    onImportEvent: (CalendarEvent) -> Unit,
    onOpenShared: (SharedPlan) -> Unit,
) {
    val dayPlans = plans.filter { it.occursOn(day) }.sortedBy { it.startTime }
    val dayEvents = gEvents.filter { it.begin.toLocalDate() == day }
    val dayShared = shared.filter { it.plan.occursOn(day) }.sortedBy { it.plan.startTime }
    Column(
        Modifier.fillMaxWidth().padding(top = 12.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(day.format(dayTitle), fontWeight = FontWeight.Bold, fontSize = 16.sp)
        if (dayPlans.isEmpty() && dayEvents.isEmpty() && dayShared.isEmpty()) Text("No plans this day.", color = Quiet)
        dayPlans.forEach { p ->
            Row(
                Modifier.fillMaxWidth().border(1.dp, Line).clickable { onOpenPlan(p.id) }.padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${Fmt.time(p.localTime())} – ${Fmt.time(p.localEndTime())}", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text("  ${p.title}", modifier = Modifier.weight(1f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(p.destName, fontSize = 12.sp, color = Quiet, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(110.dp))
            }
        }
        dayShared.forEach { sp ->
            val p = sp.plan
            Row(
                Modifier.fillMaxWidth().border(1.dp, Line).background(Paper).clickable { onOpenShared(sp) }.padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${Fmt.time(p.localTime())} – ${Fmt.time(p.localEndTime())}", fontSize = 14.sp)
                Text("  ${firstName(sp.share.ownerName)} · ${p.title}", modifier = Modifier.weight(1f), fontSize = 14.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Respond", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink)
            }
        }
        dayEvents.forEach { e ->
            Row(
                Modifier.fillMaxWidth().border(1.dp, Quiet).clickable { onImportEvent(e) }.padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${Fmt.time(e.begin.toLocalTime())} – ${Fmt.time(e.end.toLocalTime())}", fontSize = 14.sp, color = Quiet)
                Text("  G · ${e.title}", modifier = Modifier.weight(1f), fontSize = 14.sp, color = Quiet,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Add", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink)
            }
        }
        Box(Modifier.height(80.dp))   // room above the Add button
    }
}

/** One line under Week/Month: connect, loading, or how many Google events are showing. */
@Composable
private fun GoogleCalendarBar(
    status: GoogleCalendar.Status,
    count: Int,
    error: String?,
    onConnect: () -> Unit,
    onRefresh: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            when (status) {
                GoogleCalendar.Status.Connected -> {
                    Text("Google Calendar · $count events (G). Tap one to make it a plan.", fontSize = 13.sp, color = Quiet,
                        modifier = Modifier.weight(1f))
                    TextButton(onClick = onRefresh) { Text("Refresh", color = Ink, fontSize = 13.sp) }
                }
                GoogleCalendar.Status.Loading, GoogleCalendar.Status.Off -> {
                    Text("Checking Google Calendar…", fontSize = 13.sp, color = Quiet, modifier = Modifier.weight(1f))
                }
                GoogleCalendar.Status.NeedsConsent, GoogleCalendar.Status.Failed, GoogleCalendar.Status.Disconnected -> {
                    Text("Show your Google Calendar here", fontSize = 13.sp, color = Quiet, modifier = Modifier.weight(1f))
                    TextButton(onClick = onConnect) { Text("Connect", color = Ink, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                }
            }
        }
        if (status == GoogleCalendar.Status.Failed && error != null) NoticeBox(error)
    }
}
