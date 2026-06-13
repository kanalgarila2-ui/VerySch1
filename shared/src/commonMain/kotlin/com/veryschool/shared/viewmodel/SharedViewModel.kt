package com.veryschool.shared.viewmodel

import com.veryschool.shared.models.*
import com.veryschool.shared.prefs.PrefsRepository
import com.veryschool.shared.repo.FirebaseDataSource
import com.veryschool.shared.util.currentTimeMillis
import com.veryschool.shared.util.generateUUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

sealed class AuthState { object Unknown : AuthState(); object NotAuth : AuthState(); object Auth : AuthState() }
sealed class UiEvent {
    data class Error(val msg: String)             : UiEvent()
    data class Success(val msg: String)           : UiEvent()
    data class NavigateToChat(val chatId: String) : UiEvent()
}

class SharedViewModel(
    private val repo: FirebaseDataSource,
    private val prefs: PrefsRepository
) {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private val _authState = MutableStateFlow<AuthState>(AuthState.Unknown)
    val authState: StateFlow<AuthState> = _authState

    private val _uiEvent = MutableSharedFlow<UiEvent>()
    val uiEvent: SharedFlow<UiEvent> = _uiEvent

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading

    // Prefs as StateFlow
    private val _theme        = MutableStateFlow(prefs.theme)
    private val _bubbleStyle  = MutableStateFlow(prefs.bubbleStyle)
    private val _fontSize     = MutableStateFlow(prefs.fontSize)
    private val _chatBg       = MutableStateFlow(prefs.chatBg)
    private val _timeFormat   = MutableStateFlow(prefs.timeFormat)
    private val _compactMode  = MutableStateFlow(prefs.compactMode)
    private val _notifMsg     = MutableStateFlow(prefs.notifMsg)
    private val _notifSys     = MutableStateFlow(prefs.notifSys)
    private val _notifSound   = MutableStateFlow(prefs.notifSound)
    private val _notifVib     = MutableStateFlow(prefs.notifVib)
    private val _notifPreview = MutableStateFlow(prefs.notifPreview)
    private val _notifGroups  = MutableStateFlow(prefs.notifGroups)
    private val _hideOnline   = MutableStateFlow(prefs.hideOnline)
    private val _hideRead     = MutableStateFlow(prefs.hideRead)
    private val _hideStatus   = MutableStateFlow(prefs.hideStatus)
    private val _autoDownload = MutableStateFlow(prefs.autoDownload)
    private val _sendQuality  = MutableStateFlow(prefs.sendQuality)

    val theme:        StateFlow<AppTheme>    = _theme
    val bubbleStyle:  StateFlow<BubbleStyle> = _bubbleStyle
    val fontSize:     StateFlow<FontSize>    = _fontSize
    val chatBg:       StateFlow<ChatBg>      = _chatBg
    val timeFormat:   StateFlow<TimeFormat>  = _timeFormat
    val compactMode:  StateFlow<Boolean>     = _compactMode
    val notifMsg:     StateFlow<Boolean>     = _notifMsg
    val notifSys:     StateFlow<Boolean>     = _notifSys
    val notifSound:   StateFlow<Boolean>     = _notifSound
    val notifVib:     StateFlow<Boolean>     = _notifVib
    val notifPreview: StateFlow<Boolean>     = _notifPreview
    val notifGroups:  StateFlow<Boolean>     = _notifGroups
    val hideOnline:   StateFlow<Boolean>     = _hideOnline
    val hideRead:     StateFlow<Boolean>     = _hideRead
    val hideStatus:   StateFlow<Boolean>     = _hideStatus
    val autoDownload: StateFlow<Boolean>     = _autoDownload
    val sendQuality:  StateFlow<String>      = _sendQuality

    val userId:      String  get() = prefs.userId
    val displayName: String  get() = prefs.displayName
    val avatarUrl:   String  get() = prefs.avatarUrl
    val isAdmin:     Boolean get() = prefs.isAdmin

    private val _chats    = MutableStateFlow<List<ChatModel>>(emptyList())
    private val _users    = MutableStateFlow<List<UserModel>>(emptyList())
    private val _messages = MutableStateFlow<List<MessageModel>>(emptyList())
    private val _optimistic = MutableStateFlow<List<MessageUiModel>>(emptyList())
    private val _currentChat = MutableStateFlow<ChatModel?>(null)
    private val _typingUsers = MutableStateFlow<List<String>>(emptyList())
    private val _drafts   = MutableStateFlow<Map<String, String>>(emptyMap())
    private val _unread   = MutableStateFlow<Map<String, Int>>(emptyMap())
    private val _starred  = MutableStateFlow<List<StarredMessage>>(emptyList())
    private val _media    = MutableStateFlow<List<MessageModel>>(emptyList())
    private val _globalSearch = MutableStateFlow<List<Pair<ChatModel, MessageUiModel>>>(emptyList())
    private val _readByUsers  = MutableStateFlow<List<UserModel>>(emptyList())
    private val _deleted  = MutableStateFlow<Set<String>>(emptySet())
    private val _archived = MutableStateFlow<Set<String>>(emptySet())

    val chats:        StateFlow<List<ChatModel>>   = _chats
    val users:        StateFlow<List<UserModel>>   = _users
    val messages:     StateFlow<List<MessageModel>> = _messages
    val optimistic:   StateFlow<List<MessageUiModel>> = _optimistic
    val currentChat:  StateFlow<ChatModel?>        = _currentChat
    val typingUsers:  StateFlow<List<String>>      = _typingUsers
    val drafts:       StateFlow<Map<String, String>> = _drafts
    val unreadCounts: StateFlow<Map<String, Int>>  = _unread
    val starredMessages: StateFlow<List<StarredMessage>> = _starred
    val mediaMessages:   StateFlow<List<MessageModel>>  = _media
    val globalSearchResults: StateFlow<List<Pair<ChatModel, MessageUiModel>>> = _globalSearch
    val readByUsers:  StateFlow<List<UserModel>>   = _readByUsers
    val archivedChatIds: StateFlow<Set<String>>    = _archived

    private var listenersStarted = false
    private var chatJob: Job? = null
    private var typingJob: Job? = null
    private var listenersJob: Job? = null
    private var typingDebounce: Job? = null

    init {
        _authState.value = if (repo.isLoggedIn) AuthState.Auth else AuthState.NotAuth
        if (repo.isLoggedIn) startListeners()
    }

    fun destroy() {
        chatJob?.cancel(); typingJob?.cancel(); listenersJob?.cancel(); typingDebounce?.cancel()
        repo.cleanup(); scope.cancel()
    }

    private fun startListeners() {
        if (listenersStarted) return
        listenersStarted = true
        val uid = repo.currentUid ?: return
        listenersJob = scope.launch {
            launch {
                repo.getChatsFlow(uid).collect { list ->
                    _chats.value = list.sortedWith(
                        compareByDescending<ChatModel> { it.pinned }
                            .thenByDescending { (_unread.value[it.id] ?: 0) > 0 }
                            .thenByDescending { it.lastMessageTimeMillis }
                    )
                }
            }
            launch { repo.getUsersFlow().collect { _users.value = it } }
            launch { repo.getDeletedFlow().collect { _deleted.value = it.toSet() } }
            launch {
                repo.getUserFlow(uid).collect { user ->
                    if (user != null && user.isBanned)
                        _uiEvent.emit(UiEvent.Error("Аккаунт заблокирован: ${user.banReason}"))
                }
            }
        }
    }

    // ── Auth ──────────────────────────────────────────────────────────────────

    fun register(email: String, password: String, username: String, displayName: String, passphrase: String) {
        scope.launch {
            _isLoading.value = true
            val res = repo.register(email.trim(), password, username.trim(), displayName.trim(), passphrase)
            _isLoading.value = false
            if (res.success && res.user != null) {
                prefs.saveUser(res.user.id, res.user.username, res.user.displayName, res.user.avatarUrl, res.user.isAdmin)
                _authState.value = AuthState.Auth; startListeners()
                _uiEvent.emit(UiEvent.Success("Добро пожаловать, ${res.user.displayName}!"))
            } else _uiEvent.emit(UiEvent.Error(res.error))
        }
    }

    fun login(email: String, password: String, passphrase: String) {
        scope.launch {
            _isLoading.value = true
            val res = repo.login(email.trim(), password, passphrase)
            _isLoading.value = false
            if (res.success && res.user != null) {
                prefs.saveUser(res.user.id, res.user.username, res.user.displayName, res.user.avatarUrl, res.user.isAdmin)
                _authState.value = AuthState.Auth; startListeners()
                _uiEvent.emit(UiEvent.Success("Добро пожаловать, ${res.user.displayName}!"))
            } else _uiEvent.emit(UiEvent.Error(res.error))
        }
    }

    fun logout() {
        scope.launch {
            chatJob?.cancel(); typingJob?.cancel(); listenersJob?.cancel()
            listenersStarted = false
            repo.logout(); prefs.clear()
            _authState.value = AuthState.NotAuth
            _chats.value = emptyList(); _users.value = emptyList()
            _messages.value = emptyList(); _optimistic.value = emptyList()
            _currentChat.value = null; _drafts.value = emptyMap()
        }
    }

    // ── Chat ──────────────────────────────────────────────────────────────────

    fun openChat(chat: ChatModel) {
        chatJob?.cancel(); typingJob?.cancel()
        _currentChat.value = chat; _optimistic.value = emptyList(); _messages.value = emptyList()
        _typingUsers.value = emptyList()
        _unread.value = _unread.value.toMutableMap().apply { put(chat.id, 0) }

        chatJob = scope.launch {
            repo.getMessagesFlow(chat.id).collect { list ->
                val filtered = list.filter { it.id !in _deleted.value && !it.isDeleted }
                    .filter { it.expiresAtMillis == null || it.expiresAtMillis > currentTimeMillis() }
                _messages.value = filtered
                val realIds = filtered.map { it.id }.toSet()
                _optimistic.value = _optimistic.value.filter { it.id !in realIds }
                repo.currentUid?.let { uid ->
                    filtered.lastOrNull()?.let { msg ->
                        if (uid !in msg.readBy) try { repo.markAsRead(chat.id, msg.id, uid) } catch (_: Exception) {}
                    }
                }
            }
        }
        typingJob = scope.launch {
            repo.getTypingFlow(chat.id).collect { uids ->
                val uid   = repo.currentUid ?: return@collect
                val names = uids.filter { it != uid }.mapNotNull { id -> _users.value.firstOrNull { it.id == id }?.displayName }
                _typingUsers.value = names
            }
        }
    }

    // ── Messages ──────────────────────────────────────────────────────────────

    fun sendMessage(chatId: String, text: String, replyToId: String = "", replyToText: String = "") {
        val uid = repo.currentUid ?: return
        val tempId = "pending_${generateUUID()}"
        _optimistic.value = _optimistic.value + MessageUiModel(
            id = tempId, chatId = chatId, senderId = uid,
            senderName = displayName, senderAvatarUrl = avatarUrl,
            text = text, imageUrl = "", imageBase64 = "",
            replyToId = replyToId, replyToText = replyToText,
            reactions = emptyMap(), readBy = emptyList(),
            isDeleted = false, isPinned = false,
            timestamp = currentTimeMillis(), isPending = true
        )
        saveDraft(chatId, "")
        scope.launch {
            try {
                repo.sendMessage(chatId, uid, displayName, avatarUrl, text,
                    replyToId = replyToId, replyToText = replyToText)
                _optimistic.value = _optimistic.value.filter { it.id != tempId }
                try { repo.setTypingStatus(chatId, uid, false) } catch (_: Exception) {}
            } catch (e: Exception) {
                _optimistic.value = _optimistic.value.filter { it.id != tempId }
                _uiEvent.emit(UiEvent.Error("Ошибка отправки: ${e.message}"))
            }
        }
    }

    fun sendPoll(chatId: String, question: String, options: List<String>) {
        val uid = repo.currentUid ?: return
        scope.launch {
            try { repo.sendMessage(chatId, uid, displayName, avatarUrl, "", isPoll = true, pollQuestion = question, pollOptions = options) }
            catch (e: Exception) { _uiEvent.emit(UiEvent.Error("Ошибка: ${e.message}")) }
        }
    }

    fun sendMessageWithExpiry(chatId: String, text: String, expirySec: Int) {
        val uid = repo.currentUid ?: return
        scope.launch {
            try { repo.sendMessage(chatId, uid, displayName, avatarUrl, text, expirySec = expirySec) }
            catch (e: Exception) { _uiEvent.emit(UiEvent.Error("Ошибка: ${e.message}")) }
        }
    }

    fun editMessage(chatId: String, messageId: String, newText: String) {
        scope.launch {
            try { repo.editMessage(chatId, messageId, newText); _uiEvent.emit(UiEvent.Success("Изменено")) }
            catch (_: Exception) { _uiEvent.emit(UiEvent.Error("Ошибка редактирования")) }
        }
    }

    fun deleteMessage(chatId: String, messageId: String) {
        val uid = repo.currentUid ?: return
        scope.launch { try { repo.deleteMessage(chatId, messageId, uid) } catch (_: Exception) {} }
    }

    fun forwardMessage(msg: MessageUiModel, toChatId: String) {
        val uid = repo.currentUid ?: return
        scope.launch {
            try { repo.sendMessage(toChatId, uid, displayName, avatarUrl, "↩️ ${msg.senderName}:
${msg.text}"); _uiEvent.emit(UiEvent.Success("Переслано")) }
            catch (_: Exception) { _uiEvent.emit(UiEvent.Error("Ошибка пересылки")) }
        }
    }

    fun addReaction(chatId: String, messageId: String, emoji: String) {
        val uid = repo.currentUid ?: return
        scope.launch { try { repo.addReaction(chatId, messageId, uid, emoji) } catch (_: Exception) {} }
    }

    fun votePoll(chatId: String, messageId: String, optionIndex: Int) {
        val uid = repo.currentUid ?: return
        scope.launch { try { repo.votePoll(chatId, messageId, uid, optionIndex) } catch (_: Exception) {} }
    }

    fun pinMessage(chatId: String, messageId: String, text: String) {
        scope.launch { try { repo.pinMessage(chatId, messageId, text) } catch (_: Exception) {} }
    }

    fun starMessage(chatId: String, msg: MessageUiModel) {
        val uid = repo.currentUid ?: return
        val isStarred = uid in msg.starredBy
        scope.launch {
            try {
                val model = _messages.value.firstOrNull { it.id == msg.id } ?: return@launch
                if (isStarred) repo.unstarMessage(chatId, msg.id, uid) else repo.starMessage(chatId, msg.id, uid, model)
                _uiEvent.emit(UiEvent.Success(if (isStarred) "Убрано из избранного" else "⭐ Добавлено в избранное"))
            } catch (_: Exception) {}
        }
    }

    fun loadStarredMessages() {
        val uid = repo.currentUid ?: return
        scope.launch { repo.getStarredFlow(uid).collect { _starred.value = it } }
    }

    fun loadMediaGallery(chatId: String) {
        scope.launch { try { _media.value = repo.getMediaMessages(chatId) } catch (_: Exception) {} }
    }

    fun loadReadBy(chatId: String, messageId: String) {
        scope.launch {
            try {
                val uids = repo.getReadByUsers(chatId, messageId)
                _readByUsers.value = _users.value.filter { it.id in uids }
            } catch (_: Exception) {}
        }
    }

    // ── Chats ─────────────────────────────────────────────────────────────────

    fun startDm(otherUser: UserModel) {
        val uid = repo.currentUid ?: return
        scope.launch {
            try { _uiEvent.emit(UiEvent.NavigateToChat(repo.createDm(uid, otherUser.id, otherUser.displayName))) }
            catch (_: Exception) { _uiEvent.emit(UiEvent.Error("Ошибка создания чата")) }
        }
    }

    fun createGroup(name: String, memberIds: List<String>) {
        val uid = repo.currentUid ?: return
        scope.launch {
            try { _uiEvent.emit(UiEvent.NavigateToChat(repo.createGroup(name, memberIds, uid))) }
            catch (_: Exception) { _uiEvent.emit(UiEvent.Error("Ошибка создания группы")) }
        }
    }

    fun leaveGroup(chatId: String) {
        val uid = repo.currentUid ?: return
        scope.launch {
            try { repo.leaveGroup(chatId, uid); _chats.value = _chats.value.filter { it.id != chatId }; _uiEvent.emit(UiEvent.Success("Вы покинули группу")) }
            catch (_: Exception) { _uiEvent.emit(UiEvent.Error("Ошибка")) }
        }
    }

    fun archiveChat(chatId: String) {
        val uid = repo.currentUid ?: return
        scope.launch {
            try { repo.archiveChat(chatId, uid); _archived.value = _archived.value + chatId; _uiEvent.emit(UiEvent.Success("Заархивировано")) }
            catch (_: Exception) {}
        }
    }

    fun muteChat(chatId: String) {
        val uid = repo.currentUid ?: return
        scope.launch { try { repo.muteChat(uid, chatId); _uiEvent.emit(UiEvent.Success("Уведомления отключены")) } catch (_: Exception) {} }
    }

    fun unmuteChat(chatId: String) {
        val uid = repo.currentUid ?: return
        scope.launch { try { repo.unmuteChat(uid, chatId) } catch (_: Exception) {} }
    }

    fun addPinnedLink(chatId: String, link: String) {
        scope.launch { try { repo.addPinnedLink(chatId, link); _uiEvent.emit(UiEvent.Success("Ссылка прикреплена")) } catch (_: Exception) {} }
    }

    fun removePinnedLink(chatId: String, link: String) {
        scope.launch { try { repo.removePinnedLink(chatId, link) } catch (_: Exception) {} }
    }

    fun joinByInviteCode(code: String) {
        val uid = repo.currentUid ?: return
        scope.launch {
            try {
                val chatId = repo.joinByInviteCode(uid, code)
                if (chatId != null) _uiEvent.emit(UiEvent.NavigateToChat(chatId))
                else _uiEvent.emit(UiEvent.Error("Неверный код приглашения"))
            } catch (_: Exception) { _uiEvent.emit(UiEvent.Error("Ошибка")) }
        }
    }

    // ── Search ────────────────────────────────────────────────────────────────

    fun globalSearch(query: String) {
        if (query.isBlank()) { _globalSearch.value = emptyList(); return }
        val results = mutableListOf<Pair<ChatModel, MessageUiModel>>()
        _messages.value.filter { it.text.contains(query, ignoreCase = true) }.forEach { msg ->
            val chat = _chats.value.firstOrNull { it.id == msg.chatId }
            if (chat != null && results.none { it.second.id == msg.id }) results.add(chat to msg.toUi())
        }
        _globalSearch.value = results
    }

    // ── User ──────────────────────────────────────────────────────────────────

    fun updateStatus(emoji: String, text: String) {
        val uid = repo.currentUid ?: return
        scope.launch {
            try { repo.updateUser(uid, mapOf("statusEmoji" to emoji, "statusText" to text)); _uiEvent.emit(UiEvent.Success("Статус обновлён")) }
            catch (_: Exception) { _uiEvent.emit(UiEvent.Error("Ошибка")) }
        }
    }

    fun blockUser(targetUid: String) {
        val uid = repo.currentUid ?: return
        scope.launch { try { repo.blockUser(uid, targetUid); _uiEvent.emit(UiEvent.Success("Заблокировано")) } catch (_: Exception) {} }
    }

    fun unblockUser(targetUid: String) {
        val uid = repo.currentUid ?: return
        scope.launch { try { repo.unblockUser(uid, targetUid) } catch (_: Exception) {} }
    }

    // ── Typing ────────────────────────────────────────────────────────────────

    fun onUserTyping(chatId: String) {
        val uid = repo.currentUid ?: return
        typingDebounce?.cancel()
        typingDebounce = scope.launch {
            repo.setTypingStatus(chatId, uid, true)
            delay(4000); repo.setTypingStatus(chatId, uid, false)
        }
    }

    // ── Drafts ────────────────────────────────────────────────────────────────

    fun saveDraft(chatId: String, text: String) {
        _drafts.value = _drafts.value.toMutableMap().apply { if (text.isBlank()) remove(chatId) else put(chatId, text) }
    }
    fun getDraft(chatId: String) = _drafts.value[chatId] ?: ""

    // ── Settings ──────────────────────────────────────────────────────────────

    fun setTheme(v: AppTheme)         { prefs.saveTheme(v);        _theme.value = v }
    fun setBubbleStyle(v: BubbleStyle){ prefs.saveBubbleStyle(v);  _bubbleStyle.value = v }
    fun setFontSize(v: FontSize)      { prefs.saveFontSize(v);     _fontSize.value = v }
    fun setChatBg(v: ChatBg)          { prefs.saveChatBg(v);       _chatBg.value = v }
    fun setTimeFormat(v: TimeFormat)  { prefs.saveTimeFormat(v);   _timeFormat.value = v }
    fun setCompactMode(v: Boolean)    { prefs.saveCompactMode(v);  _compactMode.value = v }
    fun setNotifMsg(v: Boolean)       { prefs.saveNotifMsg(v);     _notifMsg.value = v }
    fun setNotifSys(v: Boolean)       { prefs.saveNotifSys(v);     _notifSys.value = v }
    fun setNotifSound(v: Boolean)     { prefs.saveNotifSound(v);   _notifSound.value = v }
    fun setNotifVib(v: Boolean)       { prefs.saveNotifVib(v);     _notifVib.value = v }
    fun setNotifPreview(v: Boolean)   { prefs.saveNotifPreview(v); _notifPreview.value = v }
    fun setNotifGroups(v: Boolean)    { prefs.saveNotifGroups(v);  _notifGroups.value = v }
    fun setHideOnline(v: Boolean)     { prefs.saveHideOnline(v);   _hideOnline.value = v }
    fun setHideRead(v: Boolean)       { prefs.saveHideRead(v);     _hideRead.value = v }
    fun setHideStatus(v: Boolean)     { prefs.saveHideStatus(v);   _hideStatus.value = v }
    fun setAutoDownload(v: Boolean)   { prefs.saveAutoDownload(v); _autoDownload.value = v }
    fun setSendQuality(v: String)     { prefs.saveSendQuality(v);  _sendQuality.value = v }

    // Admin
    fun adminBan(targetId: String, reason: String) { scope.launch { try { repo.sendBotMessage(targetId, "🚫 Заблокирован: $reason") } catch (_: Exception) {} } }
}
