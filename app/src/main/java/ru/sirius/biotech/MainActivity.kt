package ru.sirius.biotech

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

internal val Ink = Color(0xFF122A3A)
internal val Muted = Color(0xFF758692)
internal val Teal = Color(0xFF087E78)
internal val Mint = Color(0xFFDDF3ED)
internal val Canvas = Color(0xFFF5F7F6)
internal val Line = Color(0xFFE8EDEC)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AccountRoot() }
    }
}

data class Person(val name: String, val title: String, val org: String, val category: String, val initials: String, val color: Color, val tags: List<String>, val about: String, val avatarBytes: ByteArray? = null, val id: String = name, val hasRemoteAvatar: Boolean = false)
data class Post(val author: String, val initials: String, val org: String, val time: String, val title: String, val body: String, val tags: List<String>, val color: Color)

private val people = listOf(
    Person("Анна Белова", "Директор по развитию", "БиоФарм Лаб", "Партнёр", "АБ", Color(0xFFDDEEE8), listOf("Инвестиции", "Онкология", "Партнёрство"), "Развиваю портфель инновационных проектов в фармацевтике. Ищу перспективные команды и научные разработки для сотрудничества."),
    Person("Михаил Соколов", "Основатель", "NeuroStart", "Спикер", "МС", Color(0xFFE8E4F5), listOf("Нейротехнологии", "Стартапы", "Инвестиции"), "Создаю решения на стыке биотехнологий и машинного обучения. Открыт к диалогу с инвесторами и исследовательскими группами."),
    Person("Екатерина Орлова", "Научный сотрудник", "Университет «Сириус»", "Сотрудник научно-образовательной организации", "ЕО", Color(0xFFF7E8D5), listOf("Генная терапия", "Исследования"), "Изучаю новые подходы к разработке таргетной терапии. Буду рада обмену опытом и научным контактам."),
    Person("Дмитрий Волков", "Венчурный партнёр", "Вектор Капитал", "Партнёр", "ДВ", Color(0xFFDCE9F5), listOf("Венчурные инвестиции", "Биотех"), "Инвестирую в ранние биотехнологические компании. Интересуют сильные научные команды и масштабируемые решения.")
)

private enum class RefreshState { Idle, Background, Manual }

@Composable
internal fun MainExperience(
    account: AccountSession,
    onLogout: () -> Unit,
    onEditProfile: () -> Unit,
    onVisibilitySaved: suspend (AccountSession) -> Unit,
    onDeleteAccount: () -> Unit,
) {
    val pager = rememberPagerState { MainTab.entries.size }
    var notificationsOpen by remember { mutableStateOf(false) }
    var selectedPerson by remember { mutableStateOf<Person?>(null) }
    var profileOpen by remember { mutableStateOf(false) }
    var savingVisibility by remember(account.id) { mutableStateOf(false) }
    var visibilityError by remember(account.id) { mutableStateOf<String?>(null) }
    var chatWith by remember(account.id) { mutableStateOf<ChatPeer?>(null) }
    var meetingPerson by remember(account.id) { mutableStateOf<Person?>(null) }
    var meetingSection by rememberSaveable(account.id) { mutableStateOf(MeetingSection.Incoming) }
    val peopleState = rememberSaveableStateHolder()
    var catalog by remember(account.token) { mutableStateOf<ParticipantCatalog?>(null) }
    // Keep the filtered rows in memory so the restored scroll offset applies to the right list.
    val peopleResults = remember(catalog) { mutableStateOf(catalog?.people.orEmpty()) }
    var catalogError by remember(account.token) { mutableStateOf<String?>(null) }
    var catalogRefresh by remember(account.token) { mutableStateOf(RefreshState.Idle) }
    var selectedProgramDate by rememberSaveable(account.id) { mutableStateOf<String?>(null) }
    var onlySaved by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val programLock = remember(account.token) { Mutex() }
    var savingFavorite by remember(account.token) { mutableStateOf(false) }
    var savedTalks by remember(account.token) { mutableStateOf(emptySet<String>()) }
    var programDays by remember(account.token) { mutableStateOf<Map<LocalDate, List<ProgramSession>>?>(null) }
    var programError by remember(account.token) { mutableStateOf<String?>(null) }
    var programRefresh by remember(account.token) { mutableStateOf(RefreshState.Idle) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val chats = remember(account.id, account.token) { ChatRepository(context, account) }
    var chatSyncError by remember(chats) { mutableStateOf<String?>(null) }
    var feedPosts by remember(account.token) { mutableStateOf<List<Post>?>(null) }
    var newsError by remember(account.token) { mutableStateOf<String?>(null) }
    var newsRefresh by remember(account.token) { mutableStateOf(RefreshState.Idle) }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    fun changeVisibility(email: ContactVisibility, phone: ContactVisibility) {
        if (savingVisibility || (email == account.emailVisibility && phone == account.phoneVisibility)) return
        savingVisibility = true
        visibilityError = null
        scope.launch {
            try {
                AccountApi.saveVisibility(account.token, email, phone)
                onVisibilitySaved(account.copy(emailVisibility = email, phoneVisibility = phone))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if ((error as? ApiException)?.status == 401) onLogout()
                else visibilityError = "Не удалось сохранить видимость контактов. Повторите выбор."
            } finally {
                savingVisibility = false
            }
        }
    }

    fun selectTab(tab: MainTab) {
        notificationsOpen = false
        scope.launch {
            // A long animated scroll composes and measures unrelated screens mid-transition.
            if (abs(tab.ordinal - pager.currentPage) > 1) {
                pager.scrollToPage(tab.ordinal)
            } else {
                pager.animateScrollToPage(tab.ordinal, animationSpec = tween(320))
            }
        }
    }

    LaunchedEffect(pager.settledPage) { focusManager.clearFocus() }

    suspend fun refreshNews(force: Boolean) {
        if (newsRefresh != RefreshState.Idle) return
        newsRefresh = if (force) RefreshState.Manual else RefreshState.Background
        try {
            feedPosts = AccountApi.news(account.token, force)
            newsError = null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if ((error as? ApiException)?.status == 401) onLogout()
            else newsError = (error as? ApiException)?.message ?: "Не удалось обновить новости."
        } finally {
            newsRefresh = RefreshState.Idle
        }
    }

    suspend fun refreshProgram(force: Boolean) {
        if (programRefresh != RefreshState.Idle) return
        programRefresh = if (force) RefreshState.Manual else RefreshState.Background
        try {
            programLock.withLock {
                val program = AccountApi.program(account.token, force)
                programDays = program.byDate
                savedTalks = program.favoriteIds
                programError = null
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if ((error as? ApiException)?.status == 401) onLogout()
            else programError = (error as? ApiException)?.message ?: "Не удалось обновить программу."
        } finally {
            programRefresh = RefreshState.Idle
        }
    }

    fun toggleFavorite(id: String) {
        if (savingFavorite) return
        val save = id !in savedTalks
        savingFavorite = true
        scope.launch {
            try {
                programLock.withLock {
                    savedTalks = AccountApi.setFavorite(account.token, id, save)
                    programError = null
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if ((error as? ApiException)?.status == 401) onLogout()
                else programError = (error as? ApiException)?.message ?: "Не удалось изменить избранное. Повторите попытку."
            } finally {
                savingFavorite = false
            }
        }
    }

    suspend fun refreshCatalog() {
        if (catalogRefresh != RefreshState.Idle) return
        catalogRefresh = if (catalog == null) RefreshState.Background else RefreshState.Manual
        try {
            val participants = AccountApi.participants(account.token)
            catalog = withContext(Dispatchers.Default) { ParticipantCatalog(participants) }
            catalogError = null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if ((error as? ApiException)?.status == 401) return onLogout()
            if (catalog == null) catalog = ParticipantCatalog(people)
            catalogError = "Не удалось обновить список участников. Потяните вниз, чтобы повторить."
        } finally {
            catalogRefresh = RefreshState.Idle
        }
    }
    LaunchedEffect(account.token) { refreshCatalog() }
    val chatsVisible = !profileOpen && (chatWith != null ||
        (selectedPerson == null && !notificationsOpen && pager.settledPage == MainTab.Chats.ordinal))
    val expireSession by rememberUpdatedState(onLogout)
    LaunchedEffect(chats, chatsVisible, lifecycle) {
        if (!chatsVisible) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                try {
                    chats.sync()
                    chatSyncError = null
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    if ((error as? ApiException)?.status == 401) {
                        expireSession()
                        return@repeatOnLifecycle
                    }
                    chatSyncError = "Не удалось обновить сообщения. Повторим автоматически."
                }
                delay(5_000)
            }
        }
    }
    LaunchedEffect(account.token) {
        while (isActive) {
            refreshNews(force = false)
            delay(60_000)
        }
    }
    LaunchedEffect(account.token, pager.settledPage, notificationsOpen) {
        if (!notificationsOpen && pager.settledPage == MainTab.Program.ordinal) {
            while (isActive) {
                refreshProgram(force = false)
                delay(60_000)
            }
        }
    }

    val initials = remember(account.fullName) {
        account.fullName.split(" ").mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString("").ifBlank { "У" }
    }
    Scaffold(containerColor = Canvas, bottomBar = {
        if (!profileOpen && selectedPerson == null && chatWith == null) {
            MainNavigation(MainTab.entries[pager.targetPage], onSelect = ::selectTab)
        }
    }) { padding ->
        when {
            profileOpen -> ProfileScreen(
                account, onBack = { profileOpen = false }, onLogout, onEditProfile, onDeleteAccount,
                savingVisibility, visibilityError, ::changeVisibility,
            )
            chatWith != null -> {
                val peer = chatWith!!
                key(peer.id) {
                    ChatScreen(peer, account.id, chats, chatSyncError, onBack = { chatWith = null }, onSessionExpired = onLogout)
                }
            }
            selectedPerson != null -> {
                val person = selectedPerson!!
                val peer = ChatPeer.fromPerson(person)
                PersonScreen(person, account.token, onBack = { selectedPerson = null },
                    onMeet = if (meetingParticipantId.matches(person.id)) ({ meetingPerson = person }) else null,
                    onChat = peer?.let { { chatWith = it } })
            }
            else -> Column(Modifier.fillMaxSize().padding(padding)) {
                TopBar(initials = initials, avatarBytes = account.avatarBytes, onProfile = { profileOpen = true }, onNotifications = { notificationsOpen = true })
                if (notificationsOpen) {
                    NotificationsScreen(onBack = { selectTab(MainTab.Feed) })
                } else HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
                    when (MainTab.entries[page]) {
                        MainTab.Feed -> FeedScreen(
                            posts = feedPosts.orEmpty(),
                            loading = feedPosts == null && newsError == null,
                            error = newsError,
                            refresh = newsRefresh,
                            onRefresh = { scope.launch { refreshNews(force = true) } },
                            onPeople = { selectTab(MainTab.People) }
                        )
                        MainTab.People -> {
                            val current = catalog
                            if (current == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                            else peopleState.SaveableStateProvider(account.id) {
                                PeopleScreen(
                                    peopleResults, current, catalogError, catalogRefresh,
                                    onRefresh = { scope.launch { refreshCatalog() } },
                                    onPerson = { selectedPerson = it },
                                )
                            }
                        }
                        MainTab.Meetings -> MeetingsScreen(
                            token = account.token,
                            visible = pager.settledPage == MainTab.Meetings.ordinal,
                            section = meetingSection,
                            onSection = { meetingSection = it },
                            onPeople = { selectTab(MainTab.People) },
                            onSessionExpired = onLogout,
                        )
                        MainTab.Program -> ProgramScreen(
                            token = account.token,
                            byDate = programDays.orEmpty(),
                            selectedDate = selectedProgramDate,
                            onDate = { selectedProgramDate = it.toString() },
                            onlySaved = onlySaved,
                            onSavedOnly = { onlySaved = it },
                            saved = savedTalks,
                            savingFavorite = savingFavorite,
                            onToggleSaved = ::toggleFavorite,
                            loading = programDays == null && programError == null,
                            error = programError,
                            refresh = programRefresh,
                            onRefresh = { scope.launch { refreshProgram(force = true) } },
                        )
                        MainTab.Chats -> ChatsScreen(
                            repository = chats,
                            participants = catalog?.chatPeers.orEmpty(),
                            catalogLoading = catalogRefresh != RefreshState.Idle,
                            catalogError = catalogError,
                            syncError = chatSyncError,
                            onRefreshParticipants = { scope.launch { refreshCatalog() } },
                            onOpen = { chatWith = it },
                        )
                    }
                }
            }
        }
    }
    meetingPerson?.let { person ->
        MeetingDialog(
            token = account.token,
            person = person,
            onDismiss = { meetingPerson = null },
            onOpenMeetings = { section ->
                meetingPerson = null
                selectedPerson = null
                meetingSection = section
                selectTab(MainTab.Meetings)
            },
            onSessionExpired = onLogout,
        )
    }
}

@Composable private fun TopBar(initials: String, avatarBytes: ByteArray?, onProfile: () -> Unit, onNotifications: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text("SIRIUS", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Teal, letterSpacing = 2.sp); Text("BIOTECH", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = Ink, letterSpacing = 1.sp) }
        IconButton(onClick = onNotifications) { BadgedBox(badge = { Badge { Text("2") } }) { Icon(Icons.Default.NotificationsNone, "Уведомления", tint = Ink) } }
        UserAvatar(avatarBytes, initials, 38, Modifier.clickable(onClick = onProfile))
    }
}

@Composable internal fun ScreenTitle(title: String, subtitle: String? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Ink); if (subtitle != null) Text(subtitle, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 3.dp)) }
        trailing?.invoke()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RefreshableList(
    refresh: RefreshState,
    onRefresh: () -> Unit,
    spacing: Dp = 10.dp,
    content: LazyListScope.() -> Unit,
) {
    val state = rememberPullToRefreshState()
    val manual = refresh == RefreshState.Manual
    Box(Modifier.fillMaxSize().pullToRefresh(
        isRefreshing = manual,
        state = state,
        enabled = refresh != RefreshState.Background,
        onRefresh = onRefresh,
    )) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(spacing),
            content = content,
        )
        PullToRefreshDefaults.Indicator(
            state = state, isRefreshing = manual, modifier = Modifier.align(Alignment.TopCenter),
            containerColor = Color.White, color = Teal,
        )
    }
}

@Composable private fun FeedScreen(posts: List<Post>, loading: Boolean, error: String?, refresh: RefreshState, onRefresh: () -> Unit, onPeople: () -> Unit) {
    RefreshableList(refresh, onRefresh, spacing = 14.dp) {
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Card(shape = RoundedCornerShape(25.dp), colors = CardDefaults.cardColors(containerColor = Ink)) {
                    Column(Modifier.fillMaxWidth().padding(22.dp)) {
                        Text("Наука встречается\nс возможностями", fontSize = 27.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Spacer(Modifier.height(8.dp)); Text("Саммит разработчиков лекарственных препаратов", fontSize = 13.sp, color = Color(0xFFC8D5D8))
                        Spacer(Modifier.height(20.dp)); Button(onClick = onPeople, shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFA9E4D2), contentColor = Ink)) { Text("Найти участников", fontWeight = FontWeight.Bold); Spacer(Modifier.width(6.dp)); Icon(Icons.Default.ArrowForward, null, Modifier.size(17.dp)) }
                    }
                }
            }
        }
        item {
            ScreenTitle("Новости сообщества", "Главное о саммите и биотехнологиях") {
                IconButton(onClick = onRefresh, enabled = refresh == RefreshState.Idle) {
                    Icon(Icons.Default.Refresh, "Обновить новости", tint = Teal)
                }
            }
        }
        if (loading) item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Teal) } }
        if (error != null) item {
            ContentError(error)
        }
        items(posts, contentType = { "post" }) { post -> PostCard(post) }
        if (!loading && error == null && posts.isEmpty()) item { EmptyState("Новостей пока нет", "Опубликованные записи из панели появятся здесь автоматически.", Icons.Default.DynamicFeed) }
        item { Text("Рекомендации для вас", Modifier.padding(start = 20.dp, top = 4.dp), fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink) }
        item { RecommendationCard(person = people[1], onClick = onPeople) }
    }
}

@Composable private fun ContentError(message: String) {
    Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp), color = Color(0xFFFFF3E0), shape = RoundedCornerShape(14.dp)) {
        Text(message, Modifier.padding(13.dp), color = Color(0xFF8A5315), fontSize = 12.sp)
    }
}

@Composable private fun PostCard(post: Post) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp), shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(17.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Avatar(post.initials, post.color, 40); Spacer(Modifier.width(10.dp)); Column(Modifier.weight(1f)) { Text(post.author, fontWeight = FontWeight.SemiBold, color = Ink, fontSize = 14.sp); Text(post.org, color = Muted, fontSize = 11.sp) }; Text(post.time, color = Muted, fontSize = 10.sp) }
            Spacer(Modifier.height(14.dp)); Text(post.title, fontWeight = FontWeight.Bold, color = Ink, fontSize = 17.sp)
            if (post.body.isNotBlank()) Text(post.body, Modifier.padding(top = 6.dp), color = Color(0xFF53636D), fontSize = 13.sp, lineHeight = 19.sp)
            if (post.tags.isNotEmpty()) Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) { post.tags.forEach { Tag(it) } }
        }
    }
}

@Composable private fun PeopleScreen(
    results: MutableState<List<Person>>,
    catalog: ParticipantCatalog,
    error: String?,
    refresh: RefreshState,
    onRefresh: () -> Unit,
    onPerson: (Person) -> Unit,
) {
    var search by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf("Все") }
    var selectedOrganization by rememberSaveable { mutableStateOf("Все") }
    var selectedTag by rememberSaveable { mutableStateOf("Все") }
    var result by results
    LaunchedEffect(catalog, search, selectedCategory, selectedOrganization, selectedTag) {
        result = catalog.search(search, selectedCategory, selectedOrganization, selectedTag)
    }
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Участники", "Знакомьтесь и находите партнёров")
        OutlinedTextField(value = search, onValueChange = { search = it }, placeholder = { Text("ФИО, организация, должность, интересы…", fontSize = 13.sp) }, leadingIcon = { Icon(Icons.Default.Search, null, tint = Muted) }, trailingIcon = { if (search.isNotEmpty()) IconButton(onClick = { search = "" }) { Icon(Icons.Default.Close, null) } }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Line, focusedBorderColor = Teal, unfocusedContainerColor = Color.White, focusedContainerColor = Color.White))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 13.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CatalogFilter("Категория", selectedCategory, catalog.categories) { selectedCategory = it }
            CatalogFilter("Организация", selectedOrganization, catalog.organizations) { selectedOrganization = it }
            CatalogFilter("Интерес", selectedTag, catalog.tags) { selectedTag = it }
        }
        RefreshableList(refresh, onRefresh) {
            if (error != null) item { ContentError(error) }
            item { Text("${result.size} участника рядом с вашими интересами", Modifier.padding(horizontal = 20.dp, vertical = 2.dp), color = Muted, fontSize = 12.sp) }
            items(result, key = { it.id }, contentType = { "person" }) { person ->
                PersonCard(person, onClick = { onPerson(person) })
            }
            if (result.isEmpty()) item { EmptyState("Никого не нашли", "Попробуйте изменить запрос или фильтр.", Icons.Default.SearchOff) }
        }
    }
}

@Composable private fun CatalogFilter(label: String, selected: String, options: List<String>, onSelected: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilterPill(if (selected == "Все") label else "$label: $selected", selected != "Все") { expanded = true }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            val optionItem: @Composable (String) -> Unit = { option ->
                DropdownMenuItem(
                    text = { Text(if (option == "Все") "Все $label" else option) },
                    onClick = { onSelected(option); expanded = false },
                )
            }
            if (options.size <= 8) {
                options.forEach { optionItem(it) }
            } else {
                // DropdownMenu asks for both intrinsic dimensions. LazyColumn needs explicit bounds.
                LazyColumn(Modifier.size(width = 280.dp, height = 320.dp)) {
                    items(options) { optionItem(it) }
                }
            }
        }
    }
}

@Composable
private fun PersonCard(person: Person, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            .background(Color.White, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick).padding(15.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            UserAvatar(person.avatarBytes, person.initials, 48, remoteId = person.id.takeIf { person.hasRemoteAvatar })
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(person.name, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Ink)
                Text(person.title, color = Muted, fontSize = 12.sp)
                Text(person.org, color = Teal, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
            Icon(Icons.Default.ChevronRight, null, tint = Muted)
        }
        Text(person.category, Modifier.padding(top = 7.dp), color = Teal, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        if (person.about.isNotBlank()) {
            Text(
                person.about, Modifier.padding(top = 8.dp), maxLines = 2,
                overflow = TextOverflow.Ellipsis, color = Color(0xFF596A73), fontSize = 12.sp, lineHeight = 17.sp,
            )
        }
        if (person.tags.isNotEmpty()) {
            Row(Modifier.padding(top = 11.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (index in 0 until minOf(3, person.tags.size)) Tag(person.tags[index])
            }
        }
    }
}

@Composable private fun RecommendationCard(person: Person, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clickable(onClick = onClick), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Avatar(person.initials, person.color, 46); Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Text("Может быть полезно", color = Teal, fontSize = 10.sp, fontWeight = FontWeight.Bold); Text(person.name, color = Ink, fontWeight = FontWeight.Bold); Text("Общие интересы: инвестиции, биотех", color = Muted, fontSize = 11.sp) }; Icon(Icons.Default.ArrowForward, null, tint = Teal) }
    }
}

@Composable private fun PersonScreen(person: Person, token: String, onBack: () -> Unit, onMeet: (() -> Unit)?, onChat: (() -> Unit)?) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(Canvas).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Назад", tint = Ink) }; Text("Профиль участника", fontWeight = FontWeight.SemiBold, color = Ink, fontSize = 17.sp) }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) { UserAvatar(person.avatarBytes, person.initials, 82, remoteId = person.id.takeIf { person.hasRemoteAvatar }); Spacer(Modifier.height(14.dp)); Text(person.name, fontWeight = FontWeight.Bold, fontSize = 22.sp, color = Ink); Text(person.title, color = Muted, fontSize = 14.sp); Text(person.org, color = Teal, fontSize = 14.sp, fontWeight = FontWeight.SemiBold); Spacer(Modifier.height(12.dp)); Tag(person.category) } }
            Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.padding(18.dp)) { Text("О себе", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = Ink); Spacer(Modifier.height(8.dp)); Text(person.about.ifBlank { "Описание не указано" }, color = Color(0xFF53636D), fontSize = 14.sp, lineHeight = 21.sp); if (person.tags.isNotEmpty()) { Spacer(Modifier.height(16.dp)); Text("Интересы", fontWeight = FontWeight.Bold, color = Ink); Row(Modifier.padding(top = 9.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) { person.tags.forEach { Tag(it) } } } } }
            if (meetingParticipantId.matches(person.id)) ParticipantContacts(token, person.id)
            if (onMeet != null || onChat != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (onMeet != null) Button(onClick = onMeet, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                        Icon(Icons.Default.CalendarMonth, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Назначить встречу", fontSize = 12.sp)
                    }
                    if (onChat != null) OutlinedButton(onClick = onChat, shape = RoundedCornerShape(14.dp)) {
                        Icon(Icons.Default.ChatBubbleOutline, "Написать", Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

private val programDayFormat = DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("ru"))
private val programHeadingFormat = DateTimeFormatter.ofPattern("d MMMM yyyy · EEEE", Locale.forLanguageTag("ru"))

@Composable private fun ProgramScreen(
    token: String,
    byDate: Map<LocalDate, List<ProgramSession>>,
    selectedDate: String?,
    onDate: (LocalDate) -> Unit,
    onlySaved: Boolean,
    onSavedOnly: (Boolean) -> Unit,
    saved: Set<String>,
    savingFavorite: Boolean,
    onToggleSaved: (String) -> Unit,
    loading: Boolean,
    error: String?,
    refresh: RefreshState,
    onRefresh: () -> Unit,
) {
    val activeDate = byDate.keys.firstOrNull { it.toString() == selectedDate } ?: byDate.keys.firstOrNull()
    val showYear = byDate.isNotEmpty() && byDate.keys.first().year != byDate.keys.last().year
    val list = remember(byDate, activeDate, onlySaved, saved) {
        val day = activeDate?.let(byDate::get).orEmpty()
        if (onlySaved) day.filter { it.id in saved } else day
    }

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Программа") {
            IconButton(onClick = onRefresh, enabled = refresh == RefreshState.Idle) {
                Icon(Icons.Default.Refresh, "Обновить программу", tint = Teal)
            }
            IconButton(onClick = { onSavedOnly(!onlySaved) }) {
                Icon(if (onlySaved) Icons.Default.Bookmark else Icons.Default.BookmarkBorder, "Избранное", tint = Teal)
            }
        }
        if (activeDate != null) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                byDate.keys.forEach { date ->
                    val label = date.format(programDayFormat)
                    FilterPill(if (showYear) "$label ${date.year}" else label, date == activeDate) { onDate(date) }
                }
            }
            Text(
                activeDate.format(programHeadingFormat),
                Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                fontWeight = FontWeight.Bold, color = Ink,
            )
        }
        RefreshableList(refresh, onRefresh) {
            if (loading) item {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Teal)
                }
            }
            if (error != null) item { ContentError(error) }
            items(list, key = { it.id }, contentType = { "session" }) { session ->
                ProgramSessionCard(session, session.id in saved, !savingFavorite) { onToggleSaved(session.id) }
            }
            if (!loading && error == null && list.isEmpty()) item {
                if (onlySaved && activeDate != null) {
                    EmptyState("В избранном на этот день пока пусто", "Сохраняйте интересные сессии, чтобы собрать своё расписание.", Icons.Default.BookmarkBorder)
                } else {
                    EmptyState("Программа пока пуста", "Сессии из панели организатора появятся здесь.", Icons.Default.CalendarMonth)
                }
            }
            item { VenueMapButton(token) }
        }
    }
}

@Composable private fun ProgramSessionCard(session: ProgramSession, saved: Boolean, enabled: Boolean, onSave: () -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (session.timeAndRoom.isNotBlank()) Text(session.timeAndRoom, fontWeight = FontWeight.SemiBold, color = Teal, fontSize = 13.sp)
                Text(session.title, fontWeight = FontWeight.Bold, color = Ink, fontSize = 15.sp)
                if (session.description.isNotBlank()) {
                    Text(
                        session.description, color = Muted, fontSize = 12.sp,
                        maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Свернуть" else "Подробнее") }
                } else if (session.speakers.isNotBlank()) {
                    Text(session.speakers, color = Muted, fontSize = 12.sp)
                }
            }
            IconButton(onClick = onSave, enabled = enabled) {
                Icon(
                    if (saved) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                    if (saved) "Убрать из избранного" else "Добавить в избранное",
                    tint = Teal,
                )
            }
        }
    }
}


@Composable
private fun ParticipantContacts(token: String, peerId: String) {
    var details by remember(token, peerId) { mutableStateOf("Загрузка…") }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(token, peerId, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            details = "Загрузка…"
            details = try {
                AccountApi.contacts(token, peerId).joinToString("\n").ifBlank { "Нет доступных контактов" }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                "Не удалось загрузить контакты"
            }
        }
    }
    Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.fillMaxWidth().padding(18.dp)) {
            Text("Контакты", fontWeight = FontWeight.Bold, color = Ink)
            Text(details, Modifier.padding(top = 8.dp), color = Muted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun VisibilityOptions(
    title: String, selected: ContactVisibility, enabled: Boolean, onSelect: (ContactVisibility) -> Unit,
) {
    Text(title, fontWeight = FontWeight.SemiBold, color = Ink, modifier = Modifier.padding(top = 12.dp))
    ContactVisibility.entries.forEach { option ->
        Row(
            Modifier.fillMaxWidth().selectable(selected == option, enabled, Role.RadioButton) { onSelect(option) }
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected == option, onClick = null, enabled = enabled, modifier = Modifier.padding(horizontal = 12.dp))
            Text(option.label, color = Ink, fontSize = 14.sp)
        }
    }
}

@Composable
private fun ProfileScreen(
    account: AccountSession,
    onBack: () -> Unit,
    onLogout: () -> Unit,
    onEditProfile: () -> Unit,
    onDeleteAccount: () -> Unit,
    saving: Boolean,
    error: String?,
    onChange: (ContactVisibility, ContactVisibility) -> Unit,
) {
    BackHandler(onBack = onBack)
    var confirmDelete by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Canvas).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Назад", tint = Ink) }; Text("Мой профиль", fontWeight = FontWeight.SemiBold, color = Ink, fontSize = 17.sp); Spacer(Modifier.weight(1f)); TextButton(onClick = onEditProfile) { Text("Изменить анкету") } }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) { Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) { UserAvatar(account.avatarBytes, account.fullName.split(" ").mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString(""), 64); Column(Modifier.padding(start = 14.dp).weight(1f)) { Text(account.fullName, fontWeight = FontWeight.Bold, color = Ink, fontSize = 18.sp); Text(account.positionStatus, color = Muted, fontSize = 13.sp); Text(account.organization, color = Teal, fontSize = 12.sp) } } }
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.fillMaxWidth().padding(17.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { Text("Информация", fontWeight = FontWeight.Bold, color = Ink, fontSize = 16.sp); ProfileField("Категория", account.category); ProfileField("Интересы", account.interests.joinToString(" · ").ifBlank { "Не указаны" }); ProfileField("О себе", account.about.ifBlank { "Не указано" }) } }
            Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.padding(17.dp)) {
                    Text("Кто видит мои контакты", fontWeight = FontWeight.Bold, color = Ink)
                    if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
                    VisibilityOptions("Электронная почта", account.emailVisibility, !saving) {
                        onChange(it, account.phoneVisibility)
                    }
                    HorizontalDivider()
                    VisibilityOptions("Телефон", account.phoneVisibility, !saving) {
                        onChange(account.emailVisibility, it)
                    }
                }
            }
            Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { Text("Настройки", fontWeight = FontWeight.Bold, color = Ink); SettingsRow(Icons.Default.NotificationsNone, "Уведомления"); SettingsRow(Icons.Default.Security, "Конфиденциальность"); SettingsRow(Icons.Default.HelpOutline, "Помощь и поддержка"); Text(account.email, color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp)); OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Выйти из аккаунта") }; TextButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) { Text("Удалить аккаунт", color = Color(0xFFB2473E)) } } }
        }
        if (confirmDelete) AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Удалить аккаунт?") },
            text = { Text("Анкета и учётная запись будут удалены. Это действие нельзя отменить.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDeleteAccount() }) { Text("Удалить", color = Color(0xFFB2473E)) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Отмена") } }
        )
    }
}
@Composable private fun ProfileField(label: String, value: String) { Column { Text(label.uppercase(), fontSize = 9.sp, color = Muted, fontWeight = FontWeight.Bold, letterSpacing = 1.sp); Text(value, Modifier.padding(top = 3.dp), color = Ink, fontSize = 13.sp) } }
@Composable private fun SettingsRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String) { Row(Modifier.fillMaxWidth().clickable {}.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) { Icon(icon, null, tint = Teal, modifier = Modifier.size(20.dp)); Text(label, Modifier.weight(1f).padding(start = 11.dp), color = Ink, fontSize = 13.sp); Icon(Icons.Default.ChevronRight, null, tint = Muted, modifier = Modifier.size(18.dp)) } }

@Composable private fun NotificationsScreen(onBack: () -> Unit) { Column(Modifier.fillMaxSize()) { ScreenTitle("Уведомления", "Всё важное в одном месте", trailing = { IconButton(onClick = onBack) { Icon(Icons.Default.Close, "Закрыть") } }); listOf("Новая сессия добавлена в программу", "Михаил Соколов написал вам").forEachIndexed { i, text -> Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) { Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically) { Icon(listOf(Icons.Default.Campaign, Icons.Default.ChatBubbleOutline)[i], null, tint = Teal); Column(Modifier.padding(start = 11.dp)) { Text(text, color = Ink, fontSize = 13.sp); Text("Вчера", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp)) } } } } } }

@Composable internal fun EmptyState(title: String, text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onAction: (() -> Unit)? = null) { Column(Modifier.fillMaxWidth().padding(horizontal = 30.dp).padding(top = 54.dp), horizontalAlignment = Alignment.CenterHorizontally) { Box(Modifier.size(66.dp).clip(CircleShape).background(Mint), Alignment.Center) { Icon(icon, null, tint = Teal, modifier = Modifier.size(30.dp)) }; Text(title, Modifier.padding(top = 15.dp), fontWeight = FontWeight.Bold, color = Ink, fontSize = 17.sp); Text(text, Modifier.padding(top = 6.dp), color = Muted, fontSize = 13.sp, lineHeight = 19.sp); if (onAction != null) Button(onClick = onAction, Modifier.padding(top = 16.dp), shape = RoundedCornerShape(12.dp)) { Text("Найти участников") } } }
@Composable private fun Avatar(initials: String, color: Color, size: Int) { Box(Modifier.size(size.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) { Text(initials, fontSize = (size / 3.3).sp, color = Ink, fontWeight = FontWeight.Bold) } }
@Composable
internal fun Tag(text: String) {
    Text(
        text, color = Color(0xFF50656B), fontSize = 9.sp, maxLines = 1,
        modifier = Modifier.background(Color(0xFFF0F4F3), CircleShape).padding(horizontal = 9.dp, vertical = 5.dp),
    )
}
@Composable internal fun FilterPill(label: String, selected: Boolean, onClick: () -> Unit) { Surface(onClick = onClick, shape = RoundedCornerShape(50), color = if (selected) Teal else Color.White, border = if (selected) null else BorderStroke(1.dp, Line)) { Text(label, modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp), color = if (selected) Color.White else Color(0xFF53636D), fontSize = 11.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) } }
