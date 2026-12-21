package ru.sirius.biotech

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.util.UUID

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MeetingDialog(
    token: String,
    person: Person,
    onDismiss: () -> Unit,
    onOpenMeetings: (MeetingSection) -> Unit,
    onSessionExpired: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var availability by remember { mutableStateOf<MeetingAvailability?>(null) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var topic by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf<String?>(null) }
    var start by rememberSaveable { mutableStateOf<String?>(null) }
    var table by rememberSaveable { mutableStateOf<String?>(null) }
    var clientId by rememberSaveable { mutableStateOf(UUID.randomUUID().toString()) }
    var sending by remember { mutableStateOf(false) }
    var sendError by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<Meeting?>(null) }

    fun editSelection() {
        clientId = UUID.randomUUID().toString()
        sendError = null
    }

    LaunchedEffect(token, person.id, reload) {
        loading = true
        loadError = null
        try {
            availability = AccountApi.meetingAvailability(token, person.id)
            result = availability?.pendingMeeting
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if ((error as? ApiException)?.status == 401) onSessionExpired()
            else loadError = error.meetingMessage("Не удалось загрузить свободное время.")
        } finally {
            loading = false
        }
    }

    val days = remember(availability) { availability?.slots.orEmpty().groupBy(MeetingSlot::date) }
    val day = days.keys.firstOrNull { it.toString() == date } ?: days.keys.firstOrNull()
    val slots = days[day].orEmpty()
    val slot = slots.firstOrNull { it.startsAt == start }
    val selectedTable = table?.takeIf { it in slot?.tables.orEmpty() }
    val saved = result

    AlertDialog(
        onDismissRequest = { if (!sending) onDismiss() },
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                when (saved?.status) {
                    null -> "Запрос на встречу"
                    MeetingStatus.Pending -> if (saved.outgoing) "Заявка отправлена" else "Входящая заявка"
                    else -> saved.status.label
                },
                color = Ink, fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (saved != null) {
                    Text(saved.peerName, color = Ink)
                    Text("${saved.dateTimeLabel} · Стол ${saved.tableId}", color = Teal)
                    if (saved.status == MeetingStatus.Pending) {
                        Text(if (saved.outgoing) "Заявка ожидает ответа участника."
                            else "Принять или отклонить заявку можно во входящих.", color = Muted)
                    }
                } else {
                    val duration = availability?.durationMinutes?.let { " · $it мин" }.orEmpty()
                    Text("${person.name}$duration", color = Muted)
                    if (loading || sending) LinearProgressIndicator(Modifier.fillMaxWidth())
                    loadError?.let {
                        MeetingError(it)
                        TextButton(onClick = { reload++ }) { Text("Повторить") }
                    }
                    if (!loading && availability != null && days.isEmpty()) {
                        Text("Свободных столов для этой встречи сейчас нет.", color = Ink)
                        if (loadError == null) TextButton(onClick = { reload++ }) { Text("Обновить") }
                    }
                    if (days.isNotEmpty()) {
                        Text("Дата и время (МСК)", color = Ink, fontWeight = FontWeight.SemiBold)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            days.forEach { (value, daySlots) ->
                                FilterChip(selected = value == day, enabled = !sending, label = { Text(daySlots.first().dayLabel) },
                                    onClick = {
                                        if (day != value) {
                                            date = value.toString()
                                            start = null
                                            table = null
                                            editSelection()
                                        }
                                    })
                            }
                        }
                        if (slot == null) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), maxItemsInEachRow = 4) {
                                slots.forEach { choice ->
                                    FilterChip(false, enabled = !sending, label = { Text(choice.timeLabel) }, onClick = {
                                        date = choice.date.toString()
                                        start = choice.startsAt
                                        table = null
                                        editSelection()
                                    })
                                }
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(slot.timeLabel, color = Teal, fontWeight = FontWeight.SemiBold)
                                TextButton(enabled = !sending, onClick = {
                                    start = null
                                    table = null
                                    editSelection()
                                }) { Text("Изменить время") }
                            }
                            Text("Свободные столы", color = Ink, fontWeight = FontWeight.SemiBold)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                slot.tables.forEach { choice ->
                                    FilterChip(choice == selectedTable, enabled = !sending, label = { Text("Стол $choice") }, onClick = {
                                        if (choice != selectedTable) {
                                            table = choice
                                            editSelection()
                                        }
                                    })
                                }
                            }
                        }
                        OutlinedTextField(
                            topic,
                            { if (it.length <= MEETING_TOPIC_LIMIT && it != topic) { topic = it; editSelection() } },
                            enabled = !sending,
                            label = { Text("Тема (необязательно)") },
                            modifier = Modifier.fillMaxWidth(),
                            maxLines = 2,
                        )
                    }
                    sendError?.let { MeetingError(it) }
                }
            }
        },
        confirmButton = {
            if (saved != null) {
                Button(onClick = { onOpenMeetings(saved.section) }) { Text("К встречам") }
            } else {
                Button(
                    enabled = slot != null && selectedTable != null && !loading && !sending && loadError == null,
                    onClick = {
                        if (slot != null && selectedTable != null && !sending) {
                            sending = true
                            sendError = null
                            scope.launch {
                                try {
                                    result = AccountApi.createMeeting(token, person.id, slot, selectedTable, topic, clientId)
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (error: Exception) {
                                    val status = (error as? ApiException)?.status
                                    if (status == 401) onSessionExpired()
                                    else {
                                        sendError = error.meetingMessage("Не удалось отправить заявку. Повторите попытку.")
                                        if (status == 409 || status == 404) reload++
                                    }
                                } finally {
                                    sending = false
                                }
                            }
                        }
                    },
                ) { Text("Отправить заявку") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !sending) { Text(if (saved == null) "Отмена" else "Закрыть") }
        },
    )
}

@Composable
internal fun MeetingsScreen(
    token: String,
    visible: Boolean,
    section: MeetingSection,
    onSection: (MeetingSection) -> Unit,
    onPeople: () -> Unit,
    onSessionExpired: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val expireSession by rememberUpdatedState(onSessionExpired)
    val lock = remember(token) { Mutex() }
    var meetings by remember(token) { mutableStateOf<List<Meeting>?>(null) }
    var refreshing by remember(token) { mutableStateOf(false) }
    var refreshError by remember(token) { mutableStateOf<String?>(null) }
    var busyMeeting by remember(token) { mutableStateOf<Long?>(null) }
    var confirmation by remember(token) { mutableStateOf<Pair<Meeting, MeetingAction>?>(null) }
    var actionError by remember(token) { mutableStateOf<String?>(null) }

    suspend fun refresh() = lock.withLock {
        refreshing = true
        try {
            meetings = AccountApi.meetings(token)
            refreshError = null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if ((error as? ApiException)?.status == 401) expireSession()
            else refreshError = error.meetingMessage("Не удалось обновить встречи.")
        } finally {
            refreshing = false
        }
    }

    fun change(meeting: Meeting, action: MeetingAction) {
        if (busyMeeting != null) return
        busyMeeting = meeting.id
        actionError = null
        scope.launch {
            var reload = false
            try {
                lock.withLock {
                    val updated = AccountApi.changeMeeting(token, meeting.id, action)
                    meetings = meetings?.map { if (it.id == updated.id) updated else it }
                }
                confirmation = null
                if (action == MeetingAction.Accept) onSection(MeetingSection.Confirmed)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                when ((error as? ApiException)?.status) {
                    401 -> expireSession()
                    404, 409 -> { confirmation = null; reload = true }
                }
                actionError = error.meetingMessage("Не удалось изменить встречу. Повторите попытку.")
            } finally {
                busyMeeting = null
            }
            if (reload) refresh()
        }
    }

    LaunchedEffect(token, visible, lifecycle) {
        if (!visible) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                refresh()
                delay(10_000)
            }
        }
    }

    val rows = remember(meetings, section) {
        val filtered = meetings.orEmpty().filter { it.section == section }
        if (section == MeetingSection.History) filtered.asReversed() else filtered
    }
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Встречи", "Ваши деловые знакомства", trailing = {
            IconButton(onClick = { scope.launch { refresh() } }, enabled = !refreshing) {
                Icon(Icons.Default.Refresh, "Обновить встречи", tint = Teal)
            }
        })
        VenueMapButton(token)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MeetingSection.entries.forEach { option ->
                FilterPill(option.label, section == option) {
                    actionError = null
                    onSection(option)
                }
            }
        }
        if (refreshing && (meetings == null || refreshError != null)) LinearProgressIndicator(Modifier.fillMaxWidth())
        refreshError?.let { MeetingError(it, Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }
        if (confirmation == null) actionError?.let { MeetingError(it, Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }
        if (meetings != null) {
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (rows.isEmpty()) {
                    item {
                        EmptyState(
                            "Пока пусто", section.emptyMessage, Icons.Default.EventAvailable,
                            onAction = onPeople.takeIf { section == MeetingSection.Outgoing },
                        )
                    }
                }
                items(rows, key = Meeting::id) { meeting ->
                    MeetingCard(meeting, busyMeeting == null, onAccept = { change(meeting, MeetingAction.Accept) },
                        onConfirmAction = { action ->
                            actionError = null
                            confirmation = meeting to action
                        })
                }
            }
        }
    }

    confirmation?.let { (meeting, action) ->
        val cancel = action == MeetingAction.Cancel
        val button = if (cancel && meeting.status == MeetingStatus.Pending) "Отозвать заявку"
            else if (cancel) "Отменить встречу" else "Отклонить заявку"
        AlertDialog(
            onDismissRequest = { if (busyMeeting == null) { confirmation = null; actionError = null } },
            title = { Text("$button?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${meeting.peerName}\n${meeting.dateTimeLabel} · Стол ${meeting.tableId}")
                    Text("После подтверждения стол снова станет доступен.")
                    actionError?.let { MeetingError(it) }
                    if (busyMeeting != null) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            confirmButton = { Button(onClick = { change(meeting, action) }, enabled = busyMeeting == null) { Text(button) } },
            dismissButton = {
                TextButton(onClick = { confirmation = null; actionError = null }, enabled = busyMeeting == null) { Text("Назад") }
            },
        )
    }
}

@Composable
private fun MeetingCard(
    meeting: Meeting,
    enabled: Boolean,
    onAccept: () -> Unit,
    onConfirmAction: (MeetingAction) -> Unit,
) {
    Card(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                UserAvatar(null, meeting.initials, 44, remoteId = meeting.peerId.takeIf { meeting.peerHasAvatar })
                Column(Modifier.weight(1f)) {
                    Text(meeting.peerName, fontWeight = FontWeight.Bold, color = Ink)
                    if (meeting.peerOrganization.isNotBlank()) Text(meeting.peerOrganization, color = Muted, fontSize = 12.sp)
                }
                Tag(meeting.status.label)
            }
            Text("${meeting.dateTimeLabel} · Стол ${meeting.tableId}", color = Teal, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            if (meeting.topic.isNotBlank()) Text(meeting.topic, color = Ink, fontSize = 13.sp)
            if (meeting.startsAt.isAfter(Instant.now())) {
                when {
                    meeting.status == MeetingStatus.Pending && !meeting.outgoing -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onAccept, enabled = enabled, modifier = Modifier.weight(1f)) { Text("Принять") }
                            OutlinedButton(onClick = { onConfirmAction(MeetingAction.Decline) }, enabled = enabled, modifier = Modifier.weight(1f)) {
                                Text("Отклонить")
                            }
                        }
                    }
                    meeting.status == MeetingStatus.Confirmed || meeting.status == MeetingStatus.Pending -> {
                        OutlinedButton(onClick = { onConfirmAction(MeetingAction.Cancel) }, enabled = enabled) {
                            Text(if (meeting.status == MeetingStatus.Pending) "Отозвать заявку" else "Отменить встречу")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MeetingError(message: String, modifier: Modifier = Modifier) {
    Text(message, modifier, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
}

private fun Exception.meetingMessage(fallback: String) = (this as? ApiException)?.message ?: fallback
