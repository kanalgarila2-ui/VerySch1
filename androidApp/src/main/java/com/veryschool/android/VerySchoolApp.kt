package com.veryschool.android

import android.widget.Toast
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.*
import com.veryschool.shared.viewmodel.*
import kotlinx.coroutines.flow.collectLatest

// ── Навигационные маршруты ─────────────────────────────────────────────────

object Nav {
    const val AUTH         = "auth"
    const val CHAT_LIST    = "chat_list"
    const val PROFILE      = "profile"
    const val SETTINGS     = "settings"
    const val CHAT         = "chat/{chatId}"
    const val USER_PROF    = "user/{userId}"
    const val GROUP_INFO   = "group_info/{chatId}"
    const val MEDIA        = "media/{chatId}"
    const val STARRED      = "starred"
    const val GLOBAL_SEARCH = "global_search"
    const val ABOUT        = "about"
    const val PRIVACY      = "privacy"
    const val TERMS        = "terms"
    const val GUIDELINES   = "guidelines"
    fun chat(id: String)      = "chat/$id"
    fun user(id: String)      = "user/$id"
    fun groupInfo(id: String) = "group_info/$id"
    fun media(id: String)     = "media/$id"
}

@Composable
fun VerySchoolApp(viewModel: SharedViewModel) {
    val nav = rememberNavController()
    val ctx = LocalContext.current

    // Состояния
    val authState   by viewModel.authState.collectAsStateWithLifecycle()
    val isLoading   by viewModel.isLoading.collectAsStateWithLifecycle()
    val chats       by viewModel.chats.collectAsStateWithLifecycle()
    val users       by viewModel.users.collectAsStateWithLifecycle()
    val messages    by viewModel.messages.collectAsStateWithLifecycle()
    val optimistic  by viewModel.optimistic.collectAsStateWithLifecycle()
    val currentChat by viewModel.currentChat.collectAsStateWithLifecycle()
    val typing      by viewModel.typingUsers.collectAsStateWithLifecycle()
    val drafts      by viewModel.drafts.collectAsStateWithLifecycle()
    val unread      by viewModel.unreadCounts.collectAsStateWithLifecycle()
    val starred     by viewModel.starredMessages.collectAsStateWithLifecycle()
    val media       by viewModel.mediaMessages.collectAsStateWithLifecycle()
    val globalRes   by viewModel.globalSearchResults.collectAsStateWithLifecycle()
    val archived    by viewModel.archivedChatIds.collectAsStateWithLifecycle()

    // Настройки
    val theme       by viewModel.theme.collectAsStateWithLifecycle()
    val bubbleStyle by viewModel.bubbleStyle.collectAsStateWithLifecycle()
    val fontSize    by viewModel.fontSize.collectAsStateWithLifecycle()
    val chatBg      by viewModel.chatBg.collectAsStateWithLifecycle()
    val timeFormat  by viewModel.timeFormat.collectAsStateWithLifecycle()
    val compactMode by viewModel.compactMode.collectAsStateWithLifecycle()
    val notifMsg    by viewModel.notifMsg.collectAsStateWithLifecycle()
    val notifSys    by viewModel.notifSys.collectAsStateWithLifecycle()
    val notifSound  by viewModel.notifSound.collectAsStateWithLifecycle()
    val notifVib    by viewModel.notifVib.collectAsStateWithLifecycle()
    val notifPreview by viewModel.notifPreview.collectAsStateWithLifecycle()
    val notifGroups by viewModel.notifGroups.collectAsStateWithLifecycle()
    val hideOnline  by viewModel.hideOnline.collectAsStateWithLifecycle()
    val hideRead    by viewModel.hideRead.collectAsStateWithLifecycle()
    val hideStatus  by viewModel.hideStatus.collectAsStateWithLifecycle()
    val autoDownload by viewModel.autoDownload.collectAsStateWithLifecycle()
    val sendQuality by viewModel.sendQuality.collectAsStateWithLifecycle()

    val me = users.firstOrNull { it.id == viewModel.userId }
    val blockedIds = (me?.blockedUsers ?: emptyList()).toSet()

    // UiEvent handler
    LaunchedEffect(Unit) {
        viewModel.uiEvent.collectLatest { event ->
            when (event) {
                is UiEvent.NavigateToChat -> {
                    val chat = chats.firstOrNull { it.id == event.chatId }
                    if (chat != null) { viewModel.openChat(chat); nav.navigate(Nav.chat(event.chatId)) }
                }
                else -> {}
            }
        }
    }

    // Авто-навигация при смене authState
    LaunchedEffect(authState) {
        when (authState) {
            AuthState.Auth    -> nav.navigate(Nav.CHAT_LIST) { popUpTo(0) { inclusive = true } }
            AuthState.NotAuth -> nav.navigate(Nav.AUTH)      { popUpTo(0) { inclusive = true } }
            AuthState.Unknown -> {}
        }
    }

    // Применяем тему
    com.veryschool.client.ui.theme.VerySchoolTheme(appTheme = theme) {
        NavHost(nav, startDestination = Nav.AUTH) {

            // Auth
            composable(Nav.AUTH) {
                com.veryschool.client.ui.screens.AuthScreen(
                    onLogin    = { e, p, ph -> viewModel.login(e, p, ph) },
                    onRegister = { e, p, u, dn, ph -> viewModel.register(e, p, u, dn, ph) },
                    isLoading  = isLoading
                )
            }

            // Chat List
            composable(Nav.CHAT_LIST) {
                com.veryschool.client.ui.screens.ChatListScreen(
                    chats = chats, users = users,
                    currentUserId = viewModel.userId,
                    displayName = viewModel.displayName, avatarUrl = viewModel.avatarUrl,
                    unreadCounts = unread,
                    onChatClick = { chat -> viewModel.openChat(chat); nav.navigate(Nav.chat(chat.id)) },
                    onNewDm     = { user -> viewModel.startDm(user) },
                    onNewGroup  = { name, ids -> viewModel.createGroup(name, ids) },
                    onProfile   = { nav.navigate(Nav.PROFILE) },
                    onSettings  = { nav.navigate(Nav.SETTINGS) },
                    onAbout     = { nav.navigate(Nav.ABOUT) },
                    onPrivacy   = { nav.navigate(Nav.PRIVACY) },
                    onTerms     = { nav.navigate(Nav.TERMS) },
                    onGuidelines = { nav.navigate(Nav.GUIDELINES) },
                    onGlobalSearch = { nav.navigate(Nav.GLOBAL_SEARCH) },
                    onStarred   = { viewModel.loadStarredMessages(); nav.navigate(Nav.STARRED) },
                    onMuteChat  = { viewModel.muteChat(it) },
                    onArchiveChat = { viewModel.archiveChat(it) }
                )
            }

            // Chat
            composable(Nav.CHAT) { back ->
                val chatId = back.arguments?.getString("chatId") ?: return@composable
                val chat = currentChat ?: chats.firstOrNull { it.id == chatId } ?: return@composable
                com.veryschool.client.ui.screens.ChatScreen(
                    chat = chat, messages = messages.map { it.toUi() as com.veryschool.client.data.models.MessageModel },
                    optimisticMessages = optimistic.map { it as com.veryschool.client.ui.screens.MessageUiModel },
                    currentUserId = viewModel.userId,
                    currentUserFrozen = me?.isFrozen ?: false,
                    users = users.map { it as com.veryschool.client.data.models.UserModel },
                    isAdmin = viewModel.isAdmin,
                    typingUsers = typing,
                    bubbleStyle = bubbleStyle, fontSize = fontSize, chatBg = chatBg, timeFormat = timeFormat,
                    blockedUserIds = blockedIds,
                    onBack = { nav.popBackStack() },
                    onSendText = { txt, rId, rText -> viewModel.sendMessage(chatId, txt, rId, rText) },
                    onSendImage = { /* Android-specific */ },
                    onSendPoll = { q, opts -> viewModel.sendPoll(chatId, q, opts) },
                    onSendWithExpiry = { txt, sec -> viewModel.sendMessageWithExpiry(chatId, txt, sec) },
                    onReact = { msgId, emoji ->
                        if (emoji.startsWith("poll:")) viewModel.votePoll(chatId, msgId, emoji.removePrefix("poll:").toIntOrNull() ?: 0)
                        else viewModel.addReaction(chatId, msgId, emoji)
                    },
                    onDelete  = { viewModel.deleteMessage(chatId, it) },
                    onPin     = { msgId, text -> viewModel.pinMessage(chatId, msgId, text) },
                    onEdit    = { msgId, newText -> viewModel.editMessage(chatId, msgId, newText) },
                    onStar    = { viewModel.starMessage(chatId, it) },
                    onReadBy  = { viewModel.loadReadBy(chatId, it) },
                    onForward = { msg -> chats.firstOrNull { it.id != chatId }?.let { viewModel.forwardMessage(msg, it.id) } },
                    onUserClick = { nav.navigate(Nav.user(it)) },
                    onOpenGroupInfo = { nav.navigate(Nav.groupInfo(chatId)) },
                    onOpenMedia = { viewModel.loadMediaGallery(chatId); nav.navigate(Nav.media(chatId)) },
                    onTyping  = { viewModel.onUserTyping(chatId) },
                    onSaveDraft = { viewModel.saveDraft(chatId, it) },
                    draft = drafts[chatId] ?: ""
                )
            }

            // Profile
            composable(Nav.PROFILE) {
                com.veryschool.client.ui.screens.ProfileScreen(
                    userId = viewModel.userId, username = me?.username ?: "",
                    displayName = me?.displayName ?: viewModel.displayName,
                    avatarUrl = me?.avatarUrl ?: viewModel.avatarUrl,
                    isAdmin = viewModel.isAdmin,
                    statusEmoji = me?.statusEmoji ?: "", statusText = me?.statusText ?: "",
                    msgSentCount = me?.msgSentCount ?: 0L,
                    nameHistory = me?.nameHistory ?: emptyList(),
                    onBack = { nav.popBackStack() },
                    onSave = { dn, uri -> /* Android image handling */ },
                    onSaveStatus = { emoji, text -> viewModel.updateStatus(emoji, text) },
                    onChangePassword = { _, _ -> },
                    onLogout = { viewModel.logout() },
                    onSettings = { nav.navigate(Nav.SETTINGS) },
                    onStarred = { viewModel.loadStarredMessages(); nav.navigate(Nav.STARRED) }
                )
            }

            // Settings
            composable(Nav.SETTINGS) {
                com.veryschool.client.ui.screens.SettingsScreen(
                    theme = theme, bubbleStyle = bubbleStyle, fontSize = fontSize,
                    chatBg = chatBg, timeFormat = timeFormat, compactMode = compactMode,
                    notifMsg = notifMsg, notifSys = notifSys, notifErr = true,
                    notifSound = notifSound, notifVib = notifVib,
                    notifPreview = notifPreview, notifGroups = notifGroups,
                    hideOnline = hideOnline, hideRead = hideRead, hideStatus = hideStatus,
                    autoDownload = autoDownload, sendQuality = sendQuality,
                    cacheSize = "–",
                    onTheme = viewModel::setTheme, onBubbleStyle = viewModel::setBubbleStyle,
                    onFontSize = viewModel::setFontSize, onChatBg = viewModel::setChatBg,
                    onTimeFormat = viewModel::setTimeFormat, onCompactMode = viewModel::setCompactMode,
                    onNotifMsg = viewModel::setNotifMsg, onNotifSys = viewModel::setNotifSys,
                    onNotifErr = {}, onNotifSound = viewModel::setNotifSound,
                    onNotifVib = viewModel::setNotifVib, onNotifPreview = viewModel::setNotifPreview,
                    onNotifGroups = viewModel::setNotifGroups,
                    onHideOnline = viewModel::setHideOnline, onHideRead = viewModel::setHideRead,
                    onHideStatus = viewModel::setHideStatus,
                    onAutoDownload = viewModel::setAutoDownload, onSendQuality = viewModel::setSendQuality,
                    onClearCache = {}, onExportChats = {},
                    onAbout = { nav.navigate(Nav.ABOUT) }, onPrivacy = { nav.navigate(Nav.PRIVACY) },
                    onTerms = { nav.navigate(Nav.TERMS) }, onGuidelines = { nav.navigate(Nav.GUIDELINES) },
                    onBack = { nav.popBackStack() }
                )
            }

            // User Profile
            composable(Nav.USER_PROF) { back ->
                val uid = back.arguments?.getString("userId") ?: return@composable
                val user = users.firstOrNull { it.id == uid } ?: return@composable
                com.veryschool.client.ui.screens.UserProfileScreen(
                    user = user as com.veryschool.client.data.models.UserModel,
                    isAdmin = viewModel.isAdmin, currentUserId = viewModel.userId,
                    isBlocked = uid in blockedIds,
                    onBack = { nav.popBackStack() },
                    onSendMessage = { viewModel.startDm(user) },
                    onBan = {}, onFreeze = {},
                    onBlock = { viewModel.blockUser(uid) },
                    onUnblock = { viewModel.unblockUser(uid) },
                    onVerify = {}
                )
            }

            // Group Info
            composable(Nav.GROUP_INFO) { back ->
                val chatId = back.arguments?.getString("chatId") ?: return@composable
                val chat = chats.firstOrNull { it.id == chatId } ?: return@composable
                com.veryschool.client.ui.screens.GroupInfoScreen(
                    chat = chat as com.veryschool.client.data.models.ChatModel,
                    users = users.map { it as com.veryschool.client.data.models.UserModel },
                    currentUserId = viewModel.userId, isAdmin = viewModel.isAdmin,
                    isMuted = me?.mutedChats?.contains(chatId) == true,
                    onBack = { nav.popBackStack() },
                    onUserClick = { nav.navigate(Nav.user(it)) },
                    onLeaveGroup = { viewModel.leaveGroup(chatId); nav.navigate(Nav.CHAT_LIST) { popUpTo(Nav.CHAT) { inclusive = true } } },
                    onMuteToggle = { if (me?.mutedChats?.contains(chatId) == true) viewModel.unmuteChat(chatId) else viewModel.muteChat(chatId) },
                    onAddLink = { viewModel.addPinnedLink(chatId, it) },
                    onRemoveLink = { viewModel.removePinnedLink(chatId, it) },
                    onOpenMedia = { viewModel.loadMediaGallery(chatId); nav.navigate(Nav.media(chatId)) }
                )
            }

            // Media
            composable(Nav.MEDIA) { back ->
                val chatId = back.arguments?.getString("chatId") ?: return@composable
                com.veryschool.client.ui.screens.MediaGalleryScreen(
                    chatName = chats.firstOrNull { it.id == chatId }?.name ?: "",
                    mediaMessages = media.map { it as com.veryschool.client.data.models.MessageModel },
                    onBack = { nav.popBackStack() }, onImageClick = {}
                )
            }

            // Starred
            composable(Nav.STARRED) {
                com.veryschool.client.ui.screens.StarredMessagesScreen(
                    starred = starred.map { it as com.veryschool.client.data.models.StarredMessage },
                    onBack = { nav.popBackStack() },
                    onNavigateToChat = { chatId, _ ->
                        val chat = chats.firstOrNull { it.id == chatId }
                        if (chat != null) { viewModel.openChat(chat); nav.navigate(Nav.chat(chatId)) }
                    }
                )
            }

            // Global Search
            composable(Nav.GLOBAL_SEARCH) {
                com.veryschool.client.ui.screens.GlobalSearchScreen(
                    results = globalRes.map { (c, m) -> (c as com.veryschool.client.data.models.ChatModel) to (m as com.veryschool.client.ui.screens.MessageUiModel) },
                    users = users.map { it as com.veryschool.client.data.models.UserModel },
                    chats = chats.map { it as com.veryschool.client.data.models.ChatModel },
                    onQuery = { viewModel.globalSearch(it) },
                    onNavigateToChat = { chatId -> val chat = chats.firstOrNull { it.id == chatId }; if (chat != null) { viewModel.openChat(chat); nav.navigate(Nav.chat(chatId)) } },
                    onUserClick = { nav.navigate(Nav.user(it)) },
                    onBack = { nav.popBackStack() }
                )
            }

            composable(Nav.ABOUT)      { com.veryschool.client.ui.screens.AboutScreen(onBack = { nav.popBackStack() }, onPrivacy = { nav.navigate(Nav.PRIVACY) }, onTerms = { nav.navigate(Nav.TERMS) }, onGuidelines = { nav.navigate(Nav.GUIDELINES) }) }
            composable(Nav.PRIVACY)    { com.veryschool.client.ui.screens.PrivacyPolicyScreen(onBack = { nav.popBackStack() }) }
            composable(Nav.TERMS)      { com.veryschool.client.ui.screens.TermsOfServiceScreen(onBack = { nav.popBackStack() }) }
            composable(Nav.GUIDELINES) { com.veryschool.client.ui.screens.CommunityGuidelinesScreen(onBack = { nav.popBackStack() }) }
        }
    }
}

// Extension для совместимости типов из shared и client модулей
private fun com.veryschool.shared.models.MessageModel.toUi() = this
private fun com.veryschool.shared.models.MessageUiModel.asClientUi() = this
