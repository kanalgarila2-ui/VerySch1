package com.veryschool.shared.repo

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.*
import com.google.firebase.firestore.ktx.toObject
import com.google.firebase.messaging.FirebaseMessaging
import com.veryschool.shared.models.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.tasks.await
import java.util.UUID

private const val TAG = "AndroidFirebaseDS"

object Col {
    const val USERS    = "users"
    const val CHATS    = "chats"
    const val MESSAGES = "messages"
    const val DELETED  = "deleted_messages"
    const val STARRED  = "starred_messages"
    const val LOGS     = "logs"
    const val PHRASES  = "passphrases"
    const val COUNTERS = "counters"
    const val TYPING   = "typing"
}

// Firestore data classes (Android-специфичные, с Timestamp)
data class FSUser(
    @com.google.firebase.firestore.DocumentId val id: String = "",
    val numericId: Long = 0L,
    val username: String = "",
    val displayName: String = "",
    val avatarUrl: String = "",
    val online: Boolean = false,
    val isBanned: Boolean = false,
    val isFrozen: Boolean = false,
    val isDeleted: Boolean = false,
    val isAdmin: Boolean = false,
    val isVerified: Boolean = false,
    val banReason: String = "",
    val blockedUsers: List<String> = emptyList(),
    val statusEmoji: String = "",
    val statusText: String = "",
    val msgSentCount: Long = 0L,
    val nameHistory: List<String> = emptyList(),
    val mutedChats: List<String> = emptyList(),
    val dndEnabled: Boolean = false,
    val dndFrom: String = "23:00",
    val dndTo: String = "07:00",
    val fcmToken: String = "",
    @com.google.firebase.firestore.ServerTimestamp val lastSeen: com.google.firebase.Timestamp? = null
) {
    fun toShared() = UserModel(
        id = id, numericId = numericId, username = username, displayName = displayName,
        avatarUrl = avatarUrl, online = online, isBanned = isBanned, isFrozen = isFrozen,
        isDeleted = isDeleted, isAdmin = isAdmin, isVerified = isVerified, banReason = banReason,
        blockedUsers = blockedUsers, statusEmoji = statusEmoji, statusText = statusText,
        msgSentCount = msgSentCount, nameHistory = nameHistory, mutedChats = mutedChats,
        dndEnabled = dndEnabled, dndFrom = dndFrom, dndTo = dndTo, fcmToken = fcmToken,
        lastSeenMillis = lastSeen?.toDate()?.time ?: 0L
    )
}

data class FSChat(
    @com.google.firebase.firestore.DocumentId val id: String = "",
    val name: String = "",
    val isGroup: Boolean = false,
    val isDm: Boolean = false,
    val isBot: Boolean = false,
    val members: List<String> = emptyList(),
    val adminIds: List<String> = emptyList(),
    val avatarUrl: String = "",
    val lastMessage: String = "",
    @com.google.firebase.firestore.ServerTimestamp val lastMessageTime: com.google.firebase.Timestamp? = null,
    val lastMessageSenderId: String = "",
    val createdBy: String = "",
    val pinned: Boolean = false,
    val pinnedMessageId: String = "",
    val pinnedLinks: List<String> = emptyList(),
    val inviteCode: String = "",
    val messageCount: Long = 0L,
    val description: String = "",
    val archivedBy: List<String> = emptyList()
) {
    fun toShared() = ChatModel(
        id = id, name = name, isGroup = isGroup, isDm = isDm, isBot = isBot,
        members = members, adminIds = adminIds, avatarUrl = avatarUrl,
        lastMessage = lastMessage, lastMessageTimeMillis = lastMessageTime?.toDate()?.time ?: 0L,
        lastMessageSenderId = lastMessageSenderId, createdBy = createdBy,
        pinned = pinned, pinnedMessageId = pinnedMessageId, pinnedLinks = pinnedLinks,
        inviteCode = inviteCode, messageCount = messageCount, description = description,
        archivedBy = archivedBy
    )
}

data class FSMessage(
    @com.google.firebase.firestore.DocumentId val id: String = "",
    val chatId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val senderAvatarUrl: String = "",
    val text: String = "",
    val imageUrl: String = "",
    val imageBase64: String = "",
    val voiceBase64: String = "",
    val voiceDurationSec: Int = 0,
    val gifUrl: String = "",
    val replyToId: String = "",
    val replyToText: String = "",
    val reactions: Map<String, List<String>> = emptyMap(),
    val readBy: List<String> = emptyList(),
    val isDeleted: Boolean = false,
    val deletedBy: String = "",
    val isPinned: Boolean = false,
    val isEdited: Boolean = false,
    val starredBy: List<String> = emptyList(),
    val expiresAt: com.google.firebase.Timestamp? = null,
    val pollQuestion: String = "",
    val pollOptions: List<String> = emptyList(),
    val pollVotes: Map<String, String> = emptyMap(),
    val isPoll: Boolean = false,
    @com.google.firebase.firestore.ServerTimestamp val timestamp: com.google.firebase.Timestamp? = null,
    val clientTimestamp: Long = System.currentTimeMillis()
) {
    fun toShared() = MessageModel(
        id = id, chatId = chatId, senderId = senderId, senderName = senderName,
        senderAvatarUrl = senderAvatarUrl, text = text, imageUrl = imageUrl,
        imageBase64 = imageBase64, voiceBase64 = voiceBase64, voiceDurationSec = voiceDurationSec,
        gifUrl = gifUrl, replyToId = replyToId, replyToText = replyToText,
        reactions = reactions, readBy = readBy, isDeleted = isDeleted, deletedBy = deletedBy,
        isPinned = isPinned, isEdited = isEdited, starredBy = starredBy,
        expiresAtMillis = expiresAt?.toDate()?.time,
        pollQuestion = pollQuestion, pollOptions = pollOptions, pollVotes = pollVotes, isPoll = isPoll,
        timestampMillis = timestamp?.toDate()?.time ?: clientTimestamp, clientTimestamp = clientTimestamp
    )
}

class AndroidFirebaseDataSource : FirebaseDataSource {
    private val auth = FirebaseAuth.getInstance()
    private val db   = FirebaseFirestore.getInstance()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    override val currentUid: String? get() = auth.currentUser?.uid
    override val isLoggedIn: Boolean get() = auth.currentUser != null

    override fun cleanup() { scope.cancel() }

    // ── Passphrases ───────────────────────────────────────────────────────────

    private suspend fun validPhrases(): List<String> = try {
        @Suppress("UNCHECKED_CAST")
        (db.collection(Col.PHRASES).document("active").get().await().get("phrases") as? List<String>) ?: listOf("22sch")
    } catch (_: Exception) { listOf("22sch") }

    private suspend fun generateNumericId(): Long = try {
        var result = 100000L
        db.runTransaction { tx ->
            val ref = db.collection(Col.COUNTERS).document("user_ids")
            val next = (tx.get(ref).getLong("next") ?: 100000L) + 1L
            tx.set(ref, mapOf("next" to next), SetOptions.merge()); result = next
        }.await(); result
    } catch (_: Exception) { (100000L..999999L).random() }

    // ── Auth ──────────────────────────────────────────────────────────────────

    override suspend fun register(email: String, password: String, username: String, displayName: String, passphrase: String): AuthResult {
        return try {
            if (passphrase !in validPhrases()) return AuthResult(false, error = "Неверная ключевая фраза")
            val existing = db.collection(Col.USERS).whereEqualTo("username", username.lowercase()).get().await()
            if (!existing.isEmpty) return AuthResult(false, error = "Имя пользователя уже занято")
            val result = auth.createUserWithEmailAndPassword(email, password).await()
            val uid = result.user?.uid ?: return AuthResult(false, error = "Ошибка создания аккаунта")
            val numId = generateNumericId()
            var done = false; var retries = 5
            while (!done && retries > 0) {
                try {
                    db.collection(Col.USERS).document(uid).set(mapOf(
                        "id" to uid, "numericId" to numId, "username" to username.lowercase(),
                        "displayName" to displayName, "passphrase" to passphrase,
                        "online" to true, "isBanned" to false, "isFrozen" to false,
                        "isAdmin" to false, "isVerified" to false, "avatarUrl" to "",
                        "msgSentCount" to 0L, "nameHistory" to listOf(displayName)
                    )).await(); done = true
                } catch (e: Exception) {
                    retries--
                    if (retries > 0) { delay(1000) } else { try { result.user?.delete()?.await() } catch (_: Exception) {}; return AuthResult(false, error = "Не удалось создать профиль") }
                }
            }
            try { createBotChat(uid, displayName) } catch (_: Exception) {}
            try { updateFcmToken(uid) } catch (_: Exception) {}
            val user = db.collection(Col.USERS).document(uid).get().await().toObject<FSUser>()?.toShared()
                ?: return AuthResult(false, error = "Ошибка чтения профиля")
            AuthResult(true, user)
        } catch (e: Exception) { AuthResult(false, error = mapError(e.message ?: "")) }
    }

    override suspend fun login(email: String, password: String, passphrase: String): AuthResult {
        return try {
            if (passphrase !in validPhrases()) return AuthResult(false, error = "Неверная ключевая фраза")
            val result = auth.signInWithEmailAndPassword(email, password).await()
            val uid = result.user?.uid ?: return AuthResult(false, error = "Ошибка входа")
            val user = db.collection(Col.USERS).document(uid).get().await().toObject<FSUser>()?.toShared()
                ?: return AuthResult(false, error = "Профиль не найден")
            if (user.isBanned) return AuthResult(false, error = "Заблокирован: ${user.banReason}")
            db.collection(Col.USERS).document(uid).update(mapOf("online" to true, "lastSeen" to FieldValue.serverTimestamp())).await()
            try { updateFcmToken(uid) } catch (_: Exception) {}
            AuthResult(true, user)
        } catch (e: Exception) { AuthResult(false, error = mapError(e.message ?: "")) }
    }

    override suspend fun logout() {
        currentUid?.let { uid ->
            try { db.collection(Col.USERS).document(uid).update("online", false).await() } catch (_: Exception) {}
            try { clearTyping(uid) } catch (_: Exception) {}
        }
        auth.signOut()
    }

    private suspend fun updateFcmToken(uid: String) {
        try { val t = FirebaseMessaging.getInstance().token.await(); db.collection(Col.USERS).document(uid).update("fcmToken", t).await() } catch (_: Exception) {}
    }

    // ── Users ─────────────────────────────────────────────────────────────────

    override fun getUsersFlow(): Flow<List<UserModel>> = callbackFlow {
        val reg = db.collection(Col.USERS).addSnapshotListener { snap, _ ->
            trySend(snap?.documents?.mapNotNull { it.toObject<FSUser>()?.toShared() } ?: emptyList())
        }
        awaitClose { reg.remove() }
    }

    override fun getUserFlow(uid: String): Flow<UserModel?> = callbackFlow {
        val reg = db.collection(Col.USERS).document(uid).addSnapshotListener { snap, _ ->
            trySend(snap?.toObject<FSUser>()?.toShared())
        }
        awaitClose { reg.remove() }
    }

    override suspend fun findUser(query: String): UserModel? = try {
        val numId = query.toLongOrNull()
        if (numId != null) {
            val res = db.collection(Col.USERS).whereEqualTo("numericId", numId).get().await()
            if (!res.isEmpty) return res.documents[0].toObject<FSUser>()?.toShared()
        }
        val res = db.collection(Col.USERS).whereEqualTo("username", query.lowercase()).get().await()
        if (!res.isEmpty) res.documents[0].toObject<FSUser>()?.toShared() else null
    } catch (_: Exception) { null }

    override suspend fun updateUser(uid: String, updates: Map<String, Any>): Boolean = try {
        db.collection(Col.USERS).document(uid).update(updates).await(); true
    } catch (_: Exception) { false }

    override suspend fun blockUser(myUid: String, targetUid: String) {
        db.collection(Col.USERS).document(myUid).update("blockedUsers", FieldValue.arrayUnion(targetUid)).await()
    }
    override suspend fun unblockUser(myUid: String, targetUid: String) {
        db.collection(Col.USERS).document(myUid).update("blockedUsers", FieldValue.arrayRemove(targetUid)).await()
    }
    override suspend fun muteChat(uid: String, chatId: String) {
        db.collection(Col.USERS).document(uid).update("mutedChats", FieldValue.arrayUnion(chatId)).await()
    }
    override suspend fun unmuteChat(uid: String, chatId: String) {
        db.collection(Col.USERS).document(uid).update("mutedChats", FieldValue.arrayRemove(chatId)).await()
    }

    // ── Chats ─────────────────────────────────────────────────────────────────

    override fun getChatsFlow(uid: String): Flow<List<ChatModel>> = callbackFlow {
        val reg = db.collection(Col.CHATS).whereArrayContains("members", uid)
            .orderBy("lastMessageTime", Query.Direction.DESCENDING)
            .addSnapshotListener { snap, _ ->
                trySend(snap?.documents?.mapNotNull { it.toObject<FSChat>()?.toShared() } ?: emptyList())
            }
        awaitClose { reg.remove() }
    }

    override suspend fun createDm(myUid: String, otherUid: String, otherName: String): String {
        if (myUid == otherUid) throw IllegalArgumentException("Нельзя создать чат с собой")
        val existing = db.collection(Col.CHATS).whereEqualTo("isDm", true).whereArrayContains("members", myUid).get().await()
        existing.documents.firstOrNull { doc -> val m = doc.get("members") as? List<*>; m != null && otherUid in m && m.size == 2 }?.let { return it.id }
        val chatId = UUID.randomUUID().toString()
        db.collection(Col.CHATS).document(chatId).set(mapOf(
            "id" to chatId, "name" to otherName, "isDm" to true, "isGroup" to false, "isBot" to false,
            "members" to listOf(myUid, otherUid), "adminIds" to emptyList<String>(), "createdBy" to myUid,
            "avatarUrl" to "", "lastMessage" to "", "pinnedMessageId" to "", "pinnedLinks" to emptyList<String>(),
            "pinned" to false, "messageCount" to 0L, "description" to "", "inviteCode" to ""
        )).await()
        return chatId
    }

    override suspend fun createGroup(name: String, memberIds: List<String>, creatorId: String, description: String): String {
        val chatId = UUID.randomUUID().toString()
        val inviteCode = UUID.randomUUID().toString().take(8).uppercase()
        db.collection(Col.CHATS).document(chatId).set(mapOf(
            "id" to chatId, "name" to name, "isGroup" to true, "isDm" to false, "isBot" to false,
            "members" to (memberIds + creatorId).distinct(), "adminIds" to listOf(creatorId),
            "createdBy" to creatorId, "avatarUrl" to "", "lastMessage" to "",
            "pinnedMessageId" to "", "pinnedLinks" to emptyList<String>(), "pinned" to false,
            "messageCount" to 0L, "description" to description, "inviteCode" to inviteCode
        )).await()
        return chatId
    }

    override suspend fun joinByInviteCode(uid: String, code: String): String? {
        val snap = db.collection(Col.CHATS).whereEqualTo("inviteCode", code.uppercase()).get().await()
        val doc = snap.documents.firstOrNull() ?: return null
        if (uid !in (doc.get("members") as? List<*> ?: emptyList<String>())) {
            db.collection(Col.CHATS).document(doc.id).update("members", FieldValue.arrayUnion(uid)).await()
        }
        return doc.id
    }

    override suspend fun leaveGroup(chatId: String, uid: String) {
        db.collection(Col.CHATS).document(chatId).update("members", FieldValue.arrayRemove(uid)).await()
    }
    override suspend fun archiveChat(chatId: String, uid: String) {
        db.collection(Col.CHATS).document(chatId).update("archivedBy", FieldValue.arrayUnion(uid)).await()
    }
    override suspend fun unarchiveChat(chatId: String, uid: String) {
        db.collection(Col.CHATS).document(chatId).update("archivedBy", FieldValue.arrayRemove(uid)).await()
    }
    override suspend fun addPinnedLink(chatId: String, link: String) {
        db.collection(Col.CHATS).document(chatId).update("pinnedLinks", FieldValue.arrayUnion(link)).await()
    }
    override suspend fun removePinnedLink(chatId: String, link: String) {
        db.collection(Col.CHATS).document(chatId).update("pinnedLinks", FieldValue.arrayRemove(link)).await()
    }

    // ── Messages ──────────────────────────────────────────────────────────────

    override fun getMessagesFlow(chatId: String, limit: Long): Flow<List<MessageModel>> = callbackFlow {
        val reg = db.collection(Col.MESSAGES).document(chatId).collection("msgs")
            .orderBy("timestamp", Query.Direction.ASCENDING).limitToLast(limit)
            .addSnapshotListener { snap, _ ->
                trySend(snap?.documents?.mapNotNull { it.toObject<FSMessage>()?.toShared() } ?: emptyList())
            }
        awaitClose { reg.remove() }
    }

    override fun getDeletedFlow(): Flow<List<String>> = callbackFlow {
        val reg = db.collection(Col.DELETED).addSnapshotListener { snap, _ ->
            trySend(snap?.documents?.map { it.id } ?: emptyList())
        }
        awaitClose { reg.remove() }
    }

    override fun getTypingFlow(chatId: String): Flow<List<String>> = callbackFlow {
        val reg = db.collection(Col.TYPING).document(chatId).addSnapshotListener { snap, _ ->
            if (snap == null || !snap.exists()) { trySend(emptyList()); return@addSnapshotListener }
            val now = System.currentTimeMillis()
            trySend(snap.data?.entries?.filter { (_, v) -> (v as? Long)?.let { now - it < 5000 } == true }?.map { it.key } ?: emptyList())
        }
        awaitClose { reg.remove() }
    }

    override suspend fun sendMessage(
        chatId: String, senderId: String, senderName: String, senderAvatarUrl: String,
        text: String, imageBase64: String, voiceBase64: String, voiceDurationSec: Int,
        gifUrl: String, replyToId: String, replyToText: String,
        isPoll: Boolean, pollQuestion: String, pollOptions: List<String>, expirySec: Int?
    ): String {
        val msgId = UUID.randomUUID().toString()
        val expiresAt = expirySec?.let { com.google.firebase.Timestamp(System.currentTimeMillis() / 1000 + it, 0) }
        db.collection(Col.MESSAGES).document(chatId).collection("msgs").document(msgId).set(mapOf(
            "id" to msgId, "chatId" to chatId, "senderId" to senderId, "senderName" to senderName,
            "senderAvatarUrl" to senderAvatarUrl, "text" to text, "imageBase64" to imageBase64,
            "voiceBase64" to voiceBase64, "voiceDurationSec" to voiceDurationSec, "gifUrl" to gifUrl,
            "replyToId" to replyToId, "replyToText" to replyToText, "reactions" to emptyMap<String, Any>(),
            "readBy" to emptyList<String>(), "isDeleted" to false, "isPinned" to false, "isEdited" to false,
            "starredBy" to emptyList<String>(), "isPoll" to isPoll, "pollQuestion" to pollQuestion,
            "pollOptions" to pollOptions, "pollVotes" to emptyMap<String, Any>(),
            "expiresAt" to expiresAt, "timestamp" to FieldValue.serverTimestamp(),
            "clientTimestamp" to System.currentTimeMillis()
        )).await()
        val lastMsg = when { isPoll -> "📊 $pollQuestion"; voiceBase64.isNotEmpty() -> "🎤 Голосовое"; gifUrl.isNotEmpty() -> "🎬 GIF"; text.isNotEmpty() -> text; else -> "📷 Фото" }
        try {
            db.collection(Col.CHATS).document(chatId).update(mapOf(
                "lastMessage" to lastMsg, "lastMessageTime" to FieldValue.serverTimestamp(),
                "lastMessageSenderId" to senderId, "messageCount" to FieldValue.increment(1)
            )).await()
        } catch (_: Exception) {
            db.collection(Col.CHATS).document(chatId).set(mapOf(
                "lastMessage" to lastMsg, "lastMessageTime" to FieldValue.serverTimestamp(),
                "lastMessageSenderId" to senderId, "messageCount" to 1
            ), SetOptions.merge()).await()
        }
        try { db.collection(Col.USERS).document(senderId).update("msgSentCount", FieldValue.increment(1)).await() } catch (_: Exception) {}
        return msgId
    }

    override suspend fun editMessage(chatId: String, messageId: String, newText: String) {
        db.collection(Col.MESSAGES).document(chatId).collection("msgs").document(messageId)
            .update(mapOf("text" to newText, "isEdited" to true, "editedAt" to FieldValue.serverTimestamp())).await()
    }

    override suspend fun deleteMessage(chatId: String, messageId: String, deletedBy: String) {
        db.collection(Col.MESSAGES).document(chatId).collection("msgs").document(messageId)
            .update(mapOf("isDeleted" to true, "deletedBy" to deletedBy, "text" to "")).await()
        db.collection(Col.DELETED).document(messageId).set(mapOf("chatId" to chatId, "deletedBy" to deletedBy, "deletedAt" to FieldValue.serverTimestamp())).await()
    }

    override suspend fun deleteExpiredMessage(chatId: String, messageId: String) {
        try { db.collection(Col.MESSAGES).document(chatId).collection("msgs").document(messageId)
            .update(mapOf("isDeleted" to true, "text" to "", "deletedBy" to "SYSTEM")).await() } catch (_: Exception) {}
    }

    override suspend fun addReaction(chatId: String, messageId: String, uid: String, emoji: String) {
        val ref = db.collection(Col.MESSAGES).document(chatId).collection("msgs").document(messageId)
        db.runTransaction { tx ->
            @Suppress("UNCHECKED_CAST")
            val r = (tx.get(ref).get("reactions") as? Map<String, List<String>>)?.toMutableMap() ?: mutableMapOf()
            val cur = r[emoji]?.toMutableList() ?: mutableListOf()
            if (uid in cur) cur.remove(uid) else cur.add(uid)
            if (cur.isEmpty()) r.remove(emoji) else r[emoji] = cur
            tx.update(ref, "reactions", r)
        }.await()
    }

    override suspend fun votePoll(chatId: String, messageId: String, uid: String, optionIndex: Int) {
        db.collection(Col.MESSAGES).document(chatId).collection("msgs").document(messageId)
            .update("pollVotes.$uid", optionIndex.toString()).await()
    }

    override suspend fun markAsRead(chatId: String, messageId: String, uid: String) {
        db.collection(Col.MESSAGES).document(chatId).collection("msgs").document(messageId)
            .update("readBy", FieldValue.arrayUnion(uid)).await()
    }

    override suspend fun pinMessage(chatId: String, messageId: String, text: String) {
        db.collection(Col.CHATS).document(chatId).update("pinnedMessageId", messageId).await()
        db.collection(Col.MESSAGES).document(chatId).collection("msgs").document(messageId).update("isPinned", true).await()
    }

    override suspend fun setTypingStatus(chatId: String, uid: String, typing: Boolean) {
        try {
            val ref = db.collection(Col.TYPING).document(chatId)
            if (typing) ref.set(mapOf(uid to System.currentTimeMillis()), SetOptions.merge()).await()
            else ref.update(uid, FieldValue.delete()).await()
        } catch (_: Exception) {}
    }

    private suspend fun clearTyping(uid: String) {
        try {
            val chats = db.collection(Col.CHATS).whereArrayContains("members", uid).get().await()
            chats.documents.forEach { doc ->
                try { db.collection(Col.TYPING).document(doc.id).update(uid, FieldValue.delete()).await() } catch (_: Exception) {}
            }
        } catch (_: Exception) {}
    }

    override suspend fun getMediaMessages(chatId: String): List<MessageModel> = try {
        db.collection(Col.MESSAGES).document(chatId).collection("msgs")
            .orderBy("timestamp", Query.Direction.DESCENDING).limit(100).get().await()
            .documents.mapNotNull { it.toObject<FSMessage>()?.toShared() }
            .filter { it.imageBase64.isNotEmpty() || it.imageUrl.isNotEmpty() }
    } catch (_: Exception) { emptyList() }

    override suspend fun getReadByUsers(chatId: String, messageId: String): List<String> = try {
        @Suppress("UNCHECKED_CAST")
        db.collection(Col.MESSAGES).document(chatId).collection("msgs").document(messageId).get().await()
            .get("readBy") as? List<String> ?: emptyList()
    } catch (_: Exception) { emptyList() }

    // ── Starred ───────────────────────────────────────────────────────────────

    override fun getStarredFlow(uid: String): Flow<List<StarredMessage>> = callbackFlow {
        val reg = db.collection(Col.STARRED).whereEqualTo("userId", uid)
            .orderBy("starredAt", Query.Direction.DESCENDING)
            .addSnapshotListener { snap, _ ->
                trySend(snap?.documents?.mapNotNull { doc ->
                    val d = doc.data ?: return@mapNotNull null
                    StarredMessage(
                        id = doc.id,
                        userId = d["userId"] as? String ?: "",
                        messageId = d["messageId"] as? String ?: "",
                        chatId = d["chatId"] as? String ?: "",
                        text = d["text"] as? String ?: "",
                        senderName = d["senderName"] as? String ?: "",
                        starredAtMillis = (d["starredAt"] as? com.google.firebase.Timestamp)?.toDate()?.time ?: 0L
                    )
                } ?: emptyList())
            }
        awaitClose { reg.remove() }
    }

    override suspend fun starMessage(chatId: String, messageId: String, uid: String, msg: MessageModel) {
        db.collection(Col.MESSAGES).document(chatId).collection("msgs").document(messageId)
            .update("starredBy", FieldValue.arrayUnion(uid)).await()
        db.collection(Col.STARRED).document("${uid}_${messageId}").set(mapOf(
            "userId" to uid, "messageId" to messageId, "chatId" to chatId,
            "text" to msg.text, "senderName" to msg.senderName,
            "starredAt" to FieldValue.serverTimestamp()
        )).await()
    }

    override suspend fun unstarMessage(chatId: String, messageId: String, uid: String) {
        db.collection(Col.MESSAGES).document(chatId).collection("msgs").document(messageId)
            .update("starredBy", FieldValue.arrayRemove(uid)).await()
        db.collection(Col.STARRED).document("${uid}_${messageId}").delete().await()
    }

    // ── Bot ───────────────────────────────────────────────────────────────────

    override suspend fun sendBotMessage(targetUid: String, text: String) {
        try { sendMessage("bot_$targetUid", "BOT", "VerySchool BOT", "", text) }
        catch (e: Exception) { Log.e(TAG, "sendBotMessage: ${e.message}") }
    }

    private suspend fun createBotChat(uid: String, displayName: String) {
        val chatId = "bot_$uid"
        db.collection(Col.CHATS).document(chatId).set(mapOf(
            "id" to chatId, "name" to "VerySchool BOT", "isBot" to true, "isDm" to false, "isGroup" to false,
            "members" to listOf(uid, "BOT"), "adminIds" to emptyList<String>(), "createdBy" to "BOT",
            "avatarUrl" to "", "lastMessage" to "", "pinnedMessageId" to "", "pinnedLinks" to emptyList<String>(),
            "pinned" to false, "messageCount" to 0L, "description" to "", "inviteCode" to ""
        )).await()
        sendMessage(chatId, "BOT", "VerySchool BOT", "", "👋 Привет, $displayName! Добро пожаловать в VerySchool.")
    }

    private fun mapError(msg: String): String = when {
        "email" in msg && "already" in msg -> "Email уже зарегистрирован"
        "weak-password" in msg -> "Пароль минимум 6 символов"
        "network" in msg -> "Нет интернета"
        "INVALID_LOGIN" in msg || "credential" in msg -> "Неверный email или пароль"
        "user-not-found" in msg -> "Пользователь не найден"
        "too-many-requests" in msg -> "Слишком много попыток"
        else -> msg.take(100)
    }
}
