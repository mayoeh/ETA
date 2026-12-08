package edu.virginia.cs4720.eta.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.android.gms.maps.model.CameraPosition
import com.google.firebase.auth.FirebaseAuth
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState
import edu.virginia.cs4720.eta.data.Friend
import edu.virginia.cs4720.eta.data.FriendRepository
import edu.virginia.cs4720.eta.data.FriendRequest
import edu.virginia.cs4720.eta.data.Geo
import edu.virginia.cs4720.eta.data.Plan
import edu.virginia.cs4720.eta.data.SavedRoute
import edu.virginia.cs4720.eta.data.SavedRouteRepository
import edu.virginia.cs4720.eta.data.Share
import edu.virginia.cs4720.eta.data.SharedPlanActions
import edu.virginia.cs4720.eta.data.SharedPlan
import edu.virginia.cs4720.eta.data.ShareResponse
import edu.virginia.cs4720.eta.data.SettingsRepository
import edu.virginia.cs4720.eta.data.Settings
import edu.virginia.cs4720.eta.data.PlanRepository
import edu.virginia.cs4720.eta.data.ShareRepository
import edu.virginia.cs4720.eta.data.UserProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

class FriendsViewModel(app: Application) : AndroidViewModel(app) {
    private val auth = FirebaseAuth.getInstance()
    private val uid = auth.currentUser?.uid.orEmpty()

    val incoming = MutableStateFlow<List<FriendRequest>>(emptyList())
    val outgoing = MutableStateFlow<List<FriendRequest>>(emptyList())
    val friends = MutableStateFlow<List<Friend>>(emptyList())
    val shared = MutableStateFlow<List<Share>>(emptyList())
    /** Your own plans and settings, to tell which shared plans you've added or declined. */
    val myPlans = MutableStateFlow<List<Plan>>(emptyList())
    val settings = MutableStateFlow(Settings())
    private val settingsRepo = SettingsRepository(app)

    // Compose state in the ViewModel, so rotation keeps it.
    var email by mutableStateOf("")
        private set
    /** Result of the last exact-email lookup; null = not looked up yet. */
    var found by mutableStateOf<UserProfile?>(null)
        private set
    var notFound by mutableStateOf(false)
        private set
    var searching by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var expandedShare by mutableStateOf<String?>(null)
        private set

    private var me: UserProfile? = null

    init {
        if (uid.isNotEmpty()) {
            viewModelScope.launch {
                me = runCatching { FriendRepository.myProfile(uid) }.getOrNull()
                    ?: UserProfile(uid, auth.currentUser?.displayName.orEmpty(), auth.currentUser?.email.orEmpty())
            }
            viewModelScope.launch {
                FriendRepository.observeIncoming(uid).catch { message = "Requests: ${it.message}" }.collect { incoming.value = it }
            }
            viewModelScope.launch {
                FriendRepository.observeOutgoing(uid).catch { message = "Sent requests: ${it.message}" }.collect { outgoing.value = it }
            }
            viewModelScope.launch {
                FriendRepository.observeFriends(uid).catch { message = "Friends: ${it.message}" }.collect { friends.value = it }
            }
            viewModelScope.launch { PlanRepository.observe(uid).catch { }.collect { myPlans.value = it } }
            viewModelScope.launch { settingsRepo.settings.collect { settings.value = it } }
            viewModelScope.launch {
                ShareRepository.observeSharedWithMe(uid).catch { message = "Shared with me: ${it.message}" }
                    .collect { shared.value = it }
            }
        }
    }

    fun onEmail(text: String) {
        email = text
        found = null
        notFound = false
    }

    /** Looks up one exact email; nothing is suggested while typing. */
    fun find() = act("Search failed") {
        searching = true
        try {
            val hit = FriendRepository.findByEmail(email, uid)
            found = hit
            notFound = hit == null
        } finally {
            searching = false
        }
    }

    fun send(to: UserProfile) = act("Couldn't send the request") {
        FriendRepository.sendRequest(myProfile(), to)
        message = "Request sent to ${to.displayName.ifBlank { "them" }}."
        onEmail("")
    }

    fun accept(req: FriendRequest) = act("Couldn't accept") {
        val sender = FriendRepository.profile(req.fromUid) ?: UserProfile(req.fromUid, req.fromName, "")
        FriendRepository.accept(req, myProfile(), sender)
        message = "You and ${sender.displayName.ifBlank { "your friend" }} are now friends."
    }

    fun decline(req: FriendRequest) = act("Couldn't decline") { FriendRepository.decline(req) }

    fun cancel(req: FriendRequest) = act("Couldn't cancel") { FriendRepository.cancel(req) }

    fun unfriend(f: Friend) = act("Couldn't remove") { FriendRepository.unfriend(uid, f.uid) }

    fun toggleShare(id: String) {
        expandedShare = if (expandedShare == id) null else id
    }

    /** Copies a friend's shared route into your own saved routes. */
    fun saveRoute(share: Share) = act("Couldn't save the route") {
        val r = share.route ?: return@act
        SavedRouteRepository.save(uid, r.copy(id = "", name = "${r.name} (from ${share.ownerName})"))
        message = "Saved to your Routes."
    }

    fun acceptPlan(sp: SharedPlan) = act("Couldn't add it") {
        SharedPlanActions.accept(uid, sp, settings.value)
        settingsRepo.undeclineShare(sp.share.id)
        message = "Added \"${sp.plan.title}\" to your plans."
    }

    fun declinePlan(sp: SharedPlan) = act("Couldn't decline") {
        settingsRepo.declineShare(sp.share.id)
    }

    fun dismissMessage() { message = null }

    private suspend fun myProfile(): UserProfile =
        me ?: FriendRepository.myProfile(uid)?.also { me = it }
        ?: UserProfile(uid, auth.currentUser?.displayName.orEmpty(), auth.currentUser?.email.orEmpty())

    /** Runs a Firestore action, showing [failure] plus the reason if it throws. */
    private fun act(failure: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "$failure: ${e.message}"
            }
        }
    }
}

private val friendDay = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)
private val dayNames = mapOf("SUN" to "Sun", "MON" to "Mon", "TUE" to "Tue", "WED" to "Wed", "THU" to "Thu", "FRI" to "Fri", "SAT" to "Sat")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FriendsScreen(vm: FriendsViewModel = viewModel()) {
    val incoming by vm.incoming.collectAsStateWithLifecycle()
    val outgoing by vm.outgoing.collectAsStateWithLifecycle()
    val friends by vm.friends.collectAsStateWithLifecycle()
    val allShared by vm.shared.collectAsStateWithLifecycle()
    val myPlans by vm.myPlans.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val friendIds = friends.map { it.uid }.toSet()
    // Only show things from people who are still your friends.
    val shared = allShared.filter { it.ownerUid in friendIds }
    var page by rememberSaveable { mutableStateOf("friends") }

    Scaffold(topBar = { TopAppBar(title = { Text("Friends", fontWeight = FontWeight.Bold) }) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            ChoiceRow(
                options = listOf(
                    "friends" to "Friends" + if (incoming.isNotEmpty()) " (${incoming.size})" else "",
                    "shared" to "Shared with me" + if (shared.isNotEmpty()) " (${shared.size})" else "",
                ),
                selected = page,
                onSelect = { page = it },
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                vm.message?.let { m -> item { Box(Modifier.clickable(onClick = vm::dismissMessage)) { NoticeBox(m) } } }
                if (page == "friends") {
                    friendsPage(vm, incoming, outgoing, friends, friendIds)
                } else {
                    val responses = SharedPlan.from(shared, friendIds, myPlans, settings.declinedShares)
                        .associate { it.first.share.id to it.second }
                    sharedPage(vm, shared, responses)
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.friendsPage(
    vm: FriendsViewModel,
    incoming: List<FriendRequest>,
    outgoing: List<FriendRequest>,
    friends: List<Friend>,
    friendIds: Set<String>,
) {
    // ---- Add a friend: exact email only ----
    item {
        SectionTitle("Add a friend")
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = vm.email,
                onValueChange = vm::onEmail,
                label = { Text("Their exact email") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Search,
                ),
                keyboardActions = KeyboardActions(onSearch = { vm.find() }),
                modifier = Modifier.weight(1f),
            )
            PrimaryButton("Find", { vm.find() }, Modifier.padding(start = 8.dp), enabled = vm.email.contains('@') && !vm.searching)
        }
        Text("For privacy, people can only be found by their full email address.",
            fontSize = 13.sp, color = Quiet, modifier = Modifier.padding(top = 4.dp))
    }
    if (vm.notFound) item { Text("No ETA account uses that email.", color = Quiet) }
    vm.found?.let { u ->
        item {
            val sentTo = outgoing.any { it.toUid == u.uid }
            val fromThem = incoming.firstOrNull { it.fromUid == u.uid }
            PersonRow(name = u.displayName.ifBlank { "ETA user" }, detail = vm.email.trim()) {
                when {
                    u.uid in friendIds -> Text("Friends", fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 12.dp))
                    fromThem != null -> PrimaryButton("Accept", { vm.accept(fromThem) })
                    sentTo -> Text("Requested", color = Quiet, modifier = Modifier.padding(end = 12.dp))
                    else -> PrimaryButton("Add", { vm.send(u) })
                }
            }
        }
    }

    // ---- Requests ----
    if (incoming.isNotEmpty()) {
        item { SectionTitle("Requests") }
        items(incoming, key = { "in-" + it.id }) { r ->
            PersonRow(name = r.fromName, detail = "wants to be friends") {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PrimaryButton("Accept", { vm.accept(r) })
                    SecondaryButton("Decline", { vm.decline(r) })
                }
            }
        }
    }
    if (outgoing.isNotEmpty()) {
        item { SectionTitle("Sent") }
        items(outgoing, key = { "out-" + it.id }) { r ->
            PersonRow(name = r.toName, detail = "Waiting for them to accept") {
                TextButton(onClick = { vm.cancel(r) }) { Text("Cancel", color = Ink) }
            }
        }
    }

    // ---- Friends ----
    item { SectionTitle("Your friends", Modifier.padding(top = 8.dp)) }
    if (friends.isEmpty()) {
        item { NoticeBox("No friends yet. Add someone by email above.") }
    }
    items(friends, key = { "f-" + it.uid }) { f ->
        PersonRow(name = f.displayName.ifBlank { "Friend" }, detail = "") {
            TextButton(onClick = { vm.unfriend(f) }) { Text("Remove", color = Ink) }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.sharedPage(
    vm: FriendsViewModel,
    shared: List<Share>,
    responses: Map<String, ShareResponse>,
) {
    item {
        Text("Plans and routes your friends chose to share with you. New ones appear here as soon as they're shared.",
            fontSize = 14.sp, color = Quiet)
    }
    if (shared.isEmpty()) {
        item { NoticeBox("Nothing shared with you yet.") }
    }
    items(shared, key = { it.id }) { s ->
        val open = vm.expandedShare == s.id
        when (s.type) {
            Share.PLAN -> s.plan?.let { p ->
                val sp = SharedPlan(s, p)
                SharedPlanCard(s.ownerName, p, responses[s.id] ?: ShareResponse.Pending,
                    onAccept = { vm.acceptPlan(sp) }, onDecline = { vm.declinePlan(sp) })
            }
            Share.ROUTE -> s.route?.let {
                SharedRouteCard(s.ownerName, it, open, onToggle = { vm.toggleShare(s.id) }, onSave = { vm.saveRoute(s) })
            }
        }
    }
}

@Composable
private fun SharedPlanCard(owner: String, p: Plan, response: ShareResponse, onAccept: () -> Unit, onDecline: () -> Unit) {
    val today = LocalDate.now()
    val whenText = if (p.repeatDays.isNotEmpty()) {
        "Every " + p.repeatDays.mapNotNull { dayNames[it] }.joinToString(", ")
    } else {
        runCatching { LocalDate.parse(p.date) }.getOrNull()
            ?.let { if (it == today) "Today" else it.format(friendDay) } ?: p.date
    }
    Row(Modifier.fillMaxWidth().border(1.dp, Line).background(Paper).height(IntrinsicSize.Min)) {
        Box(Modifier.width(8.dp).fillMaxHeight().background(categoryColor(p.category)))
        Column(Modifier.weight(1f).padding(12.dp)) {
            Text("$owner · plan", fontSize = 12.sp, color = Quiet)
            Text(p.title, fontFamily = Alata, fontSize = 18.sp)
            Text("$whenText · ${Fmt.time(p.localTime())}–${Fmt.time(p.localEndTime())}", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text("${p.destName} · ${p.category} · ${Fmt.mode(p.travelMode)}", fontSize = 13.sp, color = Quiet,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            when (response) {
                ShareResponse.Accepted -> Text("✓ In your plans", fontWeight = FontWeight.Bold, fontSize = 13.sp,
                    modifier = Modifier.padding(top = 6.dp))
                ShareResponse.Declined -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    Text("Declined", color = Quiet, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = onAccept) { Text("Add anyway", color = Ink) }
                }
                ShareResponse.Pending -> Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton("Add to my plans", onAccept)
                    SecondaryButton("Decline", onDecline)
                }
            }
        }
    }
}

@Composable
private fun SharedRouteCard(owner: String, r: SavedRoute, open: Boolean, onToggle: () -> Unit, onSave: () -> Unit) {
    Column(Modifier.fillMaxWidth().border(if (open) 2.dp else 1.dp, Line).background(Paper)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onToggle).height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(8.dp).fillMaxHeight().background(Sage))
            Column(Modifier.weight(1f).padding(12.dp)) {
                Text("$owner · route", fontSize = 12.sp, color = Quiet)
                Text(r.name, fontFamily = Alata, fontSize = 18.sp)
                Text("${Fmt.distance(r.distanceM.toDouble())} · ${Fmt.minutes(r.durationSec)} · ${Fmt.mode(r.travelMode)}",
                    fontSize = 14.sp, fontWeight = FontWeight.Bold)
                val ends = listOf(r.startName, r.endName).filter { it.isNotBlank() }.joinToString(" → ")
                if (ends.isNotBlank()) Text(ends, fontSize = 13.sp, color = Quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(if (open) "▲" else "Map ▼", fontSize = 13.sp, modifier = Modifier.padding(end = 12.dp))
        }
        if (open) {
            val path = r.path
            val camera = rememberCameraPositionState {
                position = CameraPosition.fromLatLngZoom(if (path.isNotEmpty()) Geo.center(path) else com.google.android.gms.maps.model.LatLng(38.0336, -78.5080), 15f)
            }
            GoogleMap(
                modifier = Modifier.fillMaxWidth().height(200.dp),
                cameraPositionState = camera,
                uiSettings = MapUiSettings(zoomControlsEnabled = false),
            ) {
                if (path.size >= 2) Polyline(points = path, color = Fill, width = 12f)
            }
            PrimaryButton("Save to my routes", onSave, Modifier.fillMaxWidth().padding(12.dp))
        }
    }
}

@Composable
private fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, fontFamily = Alata, fontSize = 19.sp)
}

@Composable
private fun PersonRow(name: String, detail: String, action: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().border(1.dp, Line).background(Paper)
            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, fontWeight = FontWeight.Bold)
            if (detail.isNotBlank()) Text(detail, fontSize = 13.sp, color = Quiet)
        }
        action()
    }
}
