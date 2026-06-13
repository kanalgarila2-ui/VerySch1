package com.veryschool.shared.repo

import com.veryschool.shared.models.*
import com.veryschool.shared.util.currentTimeMillis
import com.veryschool.shared.util.generateUUID
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.engine.darwin.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

/**
 * iOS реализация Firebase через REST API.
 *
 * Firebase не имеет официального Kotlin/iOS SDK.
 * Используем:
 *   - Firebase Auth REST API для аутентификации
 *   - Firestore REST API для чтения/записи данных
 *   - Polling каждые 3 секунды для real-time обновлений
 *     (на продакшне заменить на Firebase iOS SDK через Swift interop)
 *
 * Конфигурация: передать projectId и apiKey при создании
 */
class IosFirebaseDataSource(
    private val projectId: String,
    private val apiKey: String
) : FirebaseDataSource {

    private val client = HttpClient(Darwin) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; isLenient = true }) }
    }
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private var idToken: String? = null
    private var refreshToken: String? = null
    private var _uid: String? = null

    override val currentUid: String? get() = _uid
    override val isLoggedIn: Boolean get() = idToken != null && _uid != null

    private val baseUrl = "https://firestore.googleapis.com/v1/projects/$projectId/databases/(default)/documents"
    private val authUrl = "https://identitytoolkit.googleapis.com/v1"

    override fun cleanup() { client.close(); scope.cancel() }

    // ── Auth REST ─────────────────────────────────────────────────────────────

    override suspend fun register(email: String, password: String, username: String, displayName: String, passphrase: String): AuthResult {
        return try {
            // 1. Проверяем фразу
            val phrases = getPassphrases()
            if (passphrase !in phrases) return AuthResult(false, error = "Неверная ключевая фраза")

            // 2. Firebase Auth signup
            val signupRes = client.post("$authUrl/accounts:signUp?key=$apiKey") {
                contentType(ContentType.Application.Json)
                setBody(mapOf("email" to email, "password" to password, "returnSecureToken" to true))
            }
            if (!signupRes.status.isSuccess()) return AuthResult(false, error = "Ошибка регистрации")
            val signupJson = json.parseToJsonElement(signupRes.bodyAsText()).jsonObject
            idToken     = signupJson["idToken"]?.jsonPrimitive?.content
            refreshToken = signupJson["refreshToken"]?.jsonPrimitive?.content
            _uid        = signupJson["localId"]?.jsonPrimitive?.content
            val uid     = _uid ?: return AuthResult(false, error = "Нет UID")

            // 3. Генерируем числовой ID
            val numId = generateNumericIdRest()

            // 4. Пишем профиль в Firestore
            writeDocument("users/$uid", buildUserDoc(uid, numId, username.lowercase(), displayName, passphrase))

            // 5. Создаём BOT чат
            try { createBotChatRest(uid, displayName) } catch (_: Exception) {}

            val user = UserModel(id = uid, numericId = numId, username = username.lowercase(),
                displayName = displayName, online = true)
            AuthResult(true, user)
        } catch (e: Exception) { AuthResult(false, error = e.message?.take(100) ?: "Ошибка") }
    }

    override suspend fun login(email: String, password: String, passphrase: String): AuthResult {
        return try {
            val phrases = getPassphrases()
            if (passphrase !in phrases) return AuthResult(false, error = "Неверная ключевая фраза")

            val res = client.post("$authUrl/accounts:signInWithPassword?key=$apiKey") {
                contentType(ContentType.Application.Json)
                setBody(mapOf("email" to email, "password" to password, "returnSecureToken" to true))
            }
            if (!res.status.isSuccess()) {
                val err = json.parseToJsonElement(res.bodyAsText()).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content ?: "Ошибка"
                return AuthResult(false, error = mapError(err))
            }
            val j = json.parseToJsonElement(res.bodyAsText()).jsonObject
            idToken      = j["idToken"]?.jsonPrimitive?.content
            refreshToken = j["refreshToken"]?.jsonPrimitive?.content
            _uid         = j["localId"]?.jsonPrimitive?.content
            val uid = _uid ?: return AuthResult(false, error = "Нет UID")

            // Читаем профиль
            val userDoc = getDocument("users/$uid") ?: return AuthResult(false, error = "Профиль не найден")
            val user = parseUser(uid, userDoc)
            if (user.isBanned) return AuthResult(false, error = "Заблокирован: ${user.banReason}")

            // Обновляем online
            patchDocument("users/$uid", mapOf("online" to true))
            AuthResult(true, user)
        } catch (e: Exception) { AuthResult(false, error = e.message?.take(100) ?: "Ошибка") }
    }

    override suspend fun logout() {
        _uid?.let { uid -> try { patchDocument("users/$uid", mapOf("online" to false)) } catch (_: Exception) {} }
        idToken = null; refreshToken = null; _uid = null
    }

    // ── Flows через polling ───────────────────────────────────────────────────

    override fun getUsersFlow(): Flow<List<UserModel>> = flow {
        while (true) {
            try {
                val docs = listCollection("users")
                emit(docs.mapNotNull { (id, doc) -> runCatching { parseUser(id, doc) }.getOrNull() })
            } catch (_: Exception) {}
            delay(5000)
        }
    }.flowOn(Dispatchers.Default)

    override fun getUserFlow(uid: String): Flow<UserModel?> = flow {
        while (true) {
            try {
                val doc = getDocument("users/$uid")
                emit(doc?.let { parseUser(uid, it) })
            } catch (_: Exception) {}
            delay(5000)
        }
    }.flowOn(Dispatchers.Default)

    override fun getChatsFlow(uid: String): Flow<List<ChatModel>> = flow {
        while (true) {
            try {
                val docs = listCollection("chats")
                val chats = docs.mapNotNull { (id, doc) -> runCatching { parseChat(id, doc) }.getOrNull() }
                    .filter { uid in it.members }
                emit(chats)
            } catch (_: Exception) {}
            delay(3000)
        }
    }.flowOn(Dispatchers.Default)

    override fun getMessagesFlow(chatId: String, limit: Long): Flow<List<MessageModel>> = flow {
        while (true) {
            try {
                val docs = listCollection("messages/$chatId/msgs", orderBy = "clientTimestamp", limitTo = limit.toInt())
                emit(docs.mapNotNull { (id, doc) -> runCatching { parseMessage(id, chatId, doc) }.getOrNull() })
            } catch (_: Exception) {}
            delay(2000)
        }
    }.flowOn(Dispatchers.Default)

    override fun getDeletedFlow(): Flow<List<String>> = flow {
        while (true) {
            try { emit(listCollection("deleted_messages").map { it.first }) } catch (_: Exception) {}
            delay(5000)
        }
    }.flowOn(Dispatchers.Default)

    override fun getTypingFlow(chatId: String): Flow<List<String>> = flow {
        while (true) {
            try {
                val doc = getDocument("typing/$chatId")
                val now = currentTimeMillis()
                val typing = doc?.entries?.filter { (_, v) ->
                    val ts = v.jsonObject["integerValue"]?.jsonPrimitive?.long ?: 0L
                    now - ts < 5000
                }?.map { it.key } ?: emptyList()
                emit(typing)
            } catch (_: Exception) { emit(emptyList()) }
            delay(2000)
        }
    }.flowOn(Dispatchers.Default)

    override fun getStarredFlow(uid: String): Flow<List<StarredMessage>> = flow {
        while (true) {
            try {
                val docs = listCollection("starred_messages")
                emit(docs.mapNotNull { (id, doc) ->
                    runCatching {
                        StarredMessage(
                            id = id,
                            userId = doc["userId"]?.jsonPrimitive?.content ?: "",
                            messageId = doc["messageId"]?.jsonPrimitive?.content ?: "",
                            chatId = doc["chatId"]?.jsonPrimitive?.content ?: "",
                            text = doc["text"]?.jsonPrimitive?.content ?: "",
                            senderName = doc["senderName"]?.jsonPrimitive?.content ?: ""
                        )
                    }.getOrNull()
                }.filter { it.userId == uid })
            } catch (_: Exception) {}
            delay(5000)
        }
    }.flowOn(Dispatchers.Default)

    // ── Write operations ──────────────────────────────────────────────────────

    override suspend fun findUser(query: String): UserModel? = try {
        val docs = listCollection("users")
        val numId = query.toLongOrNull()
        docs.firstNotNullOfOrNull { (id, doc) ->
            runCatching {
                val u = parseUser(id, doc)
                if ((numId != null && u.numericId == numId) || u.username == query.lowercase()) u else null
            }.getOrNull()
        }
    } catch (_: Exception) { null }

    override suspend fun updateUser(uid: String, updates: Map<String, Any>): Boolean = try {
        patchDocument("users/$uid", updates); true
    } catch (_: Exception) { false }

    override suspend fun blockUser(myUid: String, targetUid: String) {
        val doc = getDocument("users/$myUid") ?: return
        val blocked = (doc["blockedUsers"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()) + targetUid
        patchDocument("users/$myUid", mapOf("blockedUsers" to blocked.distinct()))
    }

    override suspend fun unblockUser(myUid: String, targetUid: String) {
        val doc = getDocument("users/$myUid") ?: return
        val blocked = (doc["blockedUsers"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()).filter { it != targetUid }
        patchDocument("users/$myUid", mapOf("blockedUsers" to blocked))
    }

    override suspend fun muteChat(uid: String, chatId: String) {
        val doc = getDocument("users/$uid") ?: return
        val muted = (doc["mutedChats"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()) + chatId
        patchDocument("users/$uid", mapOf("mutedChats" to muted.distinct()))
    }

    override suspend fun unmuteChat(uid: String, chatId: String) {
        val doc = getDocument("users/$uid") ?: return
        val muted = (doc["mutedChats"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()).filter { it != chatId }
        patchDocument("users/$uid", mapOf("mutedChats" to muted))
    }

    override suspend fun createDm(myUid: String, otherUid: String, otherName: String): String {
        val chatId = generateUUID()
        writeDocument("chats/$chatId", mapOf(
            "id" to chatId, "name" to otherName, "isDm" to true, "isGroup" to false, "isBot" to false,
            "members" to listOf(myUid, otherUid), "adminIds" to emptyList<String>(), "createdBy" to myUid,
            "lastMessage" to "", "pinnedLinks" to emptyList<String>(), "pinned" to false,
            "messageCount" to 0, "description" to "", "inviteCode" to ""
        ))
        return chatId
    }

    override suspend fun createGroup(name: String, memberIds: List<String>, creatorId: String, description: String): String {
        val chatId = generateUUID()
        val inviteCode = generateUUID().take(8).uppercase()
        writeDocument("chats/$chatId", mapOf(
            "id" to chatId, "name" to name, "isGroup" to true, "isDm" to false, "isBot" to false,
            "members" to (memberIds + creatorId).distinct(), "adminIds" to listOf(creatorId),
            "createdBy" to creatorId, "lastMessage" to "", "description" to description,
            "inviteCode" to inviteCode, "pinned" to false, "messageCount" to 0,
            "pinnedLinks" to emptyList<String>()
        ))
        return chatId
    }

    override suspend fun joinByInviteCode(uid: String, code: String): String? {
        val chats = listCollection("chats")
        val found = chats.firstOrNull { (_, doc) -> doc["inviteCode"]?.jsonPrimitive?.content == code.uppercase() } ?: return null
        val chatId = found.first
        val members = (found.second["members"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()).toMutableList()
        if (uid !in members) { members.add(uid); patchDocument("chats/$chatId", mapOf("members" to members)) }
        return chatId
    }

    override suspend fun leaveGroup(chatId: String, uid: String) {
        val doc = getDocument("chats/$chatId") ?: return
        val members = (doc["members"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()).filter { it != uid }
        patchDocument("chats/$chatId", mapOf("members" to members))
    }

    override suspend fun archiveChat(chatId: String, uid: String) {
        val doc = getDocument("chats/$chatId") ?: return
        val archived = (doc["archivedBy"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()) + uid
        patchDocument("chats/$chatId", mapOf("archivedBy" to archived.distinct()))
    }

    override suspend fun unarchiveChat(chatId: String, uid: String) {
        val doc = getDocument("chats/$chatId") ?: return
        val archived = (doc["archivedBy"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()).filter { it != uid }
        patchDocument("chats/$chatId", mapOf("archivedBy" to archived))
    }

    override suspend fun addPinnedLink(chatId: String, link: String) {
        val doc = getDocument("chats/$chatId") ?: return
        val links = (doc["pinnedLinks"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()) + link
        patchDocument("chats/$chatId", mapOf("pinnedLinks" to links))
    }

    override suspend fun removePinnedLink(chatId: String, link: String) {
        val doc = getDocument("chats/$chatId") ?: return
        val links = (doc["pinnedLinks"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()).filter { it != link }
        patchDocument("chats/$chatId", mapOf("pinnedLinks" to links))
    }

    override suspend fun sendMessage(
        chatId: String, senderId: String, senderName: String, senderAvatarUrl: String,
        text: String, imageBase64: String, voiceBase64: String, voiceDurationSec: Int,
        gifUrl: String, replyToId: String, replyToText: String,
        isPoll: Boolean, pollQuestion: String, pollOptions: List<String>, expirySec: Int?
    ): String {
        val msgId = generateUUID()
        writeDocument("messages/$chatId/msgs/$msgId", mapOf(
            "id" to msgId, "chatId" to chatId, "senderId" to senderId, "senderName" to senderName,
            "senderAvatarUrl" to senderAvatarUrl, "text" to text, "imageBase64" to imageBase64,
            "voiceBase64" to voiceBase64, "voiceDurationSec" to voiceDurationSec, "gifUrl" to gifUrl,
            "replyToId" to replyToId, "replyToText" to replyToText, "reactions" to emptyMap<String, Any>(),
            "readBy" to emptyList<String>(), "isDeleted" to false, "isPinned" to false, "isEdited" to false,
            "starredBy" to emptyList<String>(), "isPoll" to isPoll, "pollQuestion" to pollQuestion,
            "pollOptions" to pollOptions, "pollVotes" to emptyMap<String, Any>(),
            "expiresAtMillis" to (expirySec?.let { currentTimeMillis() + it * 1000L }),
            "clientTimestamp" to currentTimeMillis(), "timestampMillis" to currentTimeMillis()
        ))
        val lastMsg = when { isPoll -> "📊 $pollQuestion"; voiceBase64.isNotEmpty() -> "🎤 Голосовое"; gifUrl.isNotEmpty() -> "🎬 GIF"; text.isNotEmpty() -> text; else -> "📷 Фото" }
        patchDocument("chats/$chatId", mapOf("lastMessage" to lastMsg, "lastMessageTimeMillis" to currentTimeMillis(), "lastMessageSenderId" to senderId))
        return msgId
    }

    override suspend fun editMessage(chatId: String, messageId: String, newText: String) {
        patchDocument("messages/$chatId/msgs/$messageId", mapOf("text" to newText, "isEdited" to true))
    }

    override suspend fun deleteMessage(chatId: String, messageId: String, deletedBy: String) {
        patchDocument("messages/$chatId/msgs/$messageId", mapOf("isDeleted" to true, "deletedBy" to deletedBy, "text" to ""))
        writeDocument("deleted_messages/$messageId", mapOf("chatId" to chatId, "deletedBy" to deletedBy, "deletedAtMillis" to currentTimeMillis()))
    }

    override suspend fun deleteExpiredMessage(chatId: String, messageId: String) {
        patchDocument("messages/$chatId/msgs/$messageId", mapOf("isDeleted" to true, "text" to "", "deletedBy" to "SYSTEM"))
    }

    override suspend fun addReaction(chatId: String, messageId: String, uid: String, emoji: String) {
        val doc = getDocument("messages/$chatId/msgs/$messageId") ?: return
        val reactions = (doc["reactions"]?.jsonObject?.mapValues { (_, v) ->
            v.jsonArray.map { it.jsonPrimitive.content }.toMutableList()
        }?.toMutableMap() ?: mutableMapOf())
        val cur = reactions[emoji] ?: mutableListOf()
        if (uid in cur) cur.remove(uid) else cur.add(uid)
        if (cur.isEmpty()) reactions.remove(emoji) else reactions[emoji] = cur
        patchDocument("messages/$chatId/msgs/$messageId", mapOf("reactions" to reactions))
    }

    override suspend fun votePoll(chatId: String, messageId: String, uid: String, optionIndex: Int) {
        val doc = getDocument("messages/$chatId/msgs/$messageId") ?: return
        val votes = doc["pollVotes"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }?.toMutableMap() ?: mutableMapOf()
        votes[uid] = optionIndex.toString()
        patchDocument("messages/$chatId/msgs/$messageId", mapOf("pollVotes" to votes))
    }

    override suspend fun markAsRead(chatId: String, messageId: String, uid: String) {
        val doc = getDocument("messages/$chatId/msgs/$messageId") ?: return
        val readBy = (doc["readBy"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()).toMutableList()
        if (uid !in readBy) { readBy.add(uid); patchDocument("messages/$chatId/msgs/$messageId", mapOf("readBy" to readBy)) }
    }

    override suspend fun pinMessage(chatId: String, messageId: String, text: String) {
        patchDocument("chats/$chatId", mapOf("pinnedMessageId" to messageId))
        patchDocument("messages/$chatId/msgs/$messageId", mapOf("isPinned" to true))
    }

    override suspend fun setTypingStatus(chatId: String, uid: String, typing: Boolean) {
        if (typing) patchDocument("typing/$chatId", mapOf(uid to currentTimeMillis()))
    }

    override suspend fun getMediaMessages(chatId: String): List<MessageModel> = try {
        listCollection("messages/$chatId/msgs").mapNotNull { (id, doc) ->
            runCatching { parseMessage(id, chatId, doc) }.getOrNull()
        }.filter { it.imageBase64.isNotEmpty() || it.imageUrl.isNotEmpty() }
    } catch (_: Exception) { emptyList() }

    override suspend fun getReadByUsers(chatId: String, messageId: String): List<String> = try {
        val doc = getDocument("messages/$chatId/msgs/$messageId") ?: return emptyList()
        doc["readBy"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()
    } catch (_: Exception) { emptyList() }

    override suspend fun starMessage(chatId: String, messageId: String, uid: String, msg: MessageModel) {
        val doc = getDocument("messages/$chatId/msgs/$messageId") ?: return
        val starred = (doc["starredBy"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()) + uid
        patchDocument("messages/$chatId/msgs/$messageId", mapOf("starredBy" to starred.distinct()))
        writeDocument("starred_messages/${uid}_${messageId}", mapOf(
            "userId" to uid, "messageId" to messageId, "chatId" to chatId,
            "text" to msg.text, "senderName" to msg.senderName, "starredAtMillis" to currentTimeMillis()
        ))
    }

    override suspend fun unstarMessage(chatId: String, messageId: String, uid: String) {
        val doc = getDocument("messages/$chatId/msgs/$messageId") ?: return
        val starred = (doc["starredBy"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()).filter { it != uid }
        patchDocument("messages/$chatId/msgs/$messageId", mapOf("starredBy" to starred))
        deleteDocument("starred_messages/${uid}_${messageId}")
    }

    override suspend fun sendBotMessage(targetUid: String, text: String) {
        try { sendMessage("bot_$targetUid", "BOT", "VerySchool BOT", "", text) } catch (_: Exception) {}
    }

    // ── REST helpers ──────────────────────────────────────────────────────────

    private suspend fun getDocument(path: String): Map<String, JsonElement>? = try {
        val res = client.get("$baseUrl/$path") {
            idToken?.let { header("Authorization", "Bearer $it") }
        }
        if (!res.status.isSuccess()) null
        else {
            val j = json.parseToJsonElement(res.bodyAsText()).jsonObject
            j["fields"]?.jsonObject?.mapValues { (_, v) -> extractValue(v) }
        }
    } catch (_: Exception) { null }

    private suspend fun listCollection(path: String, orderBy: String? = null, limitTo: Int? = null): List<Pair<String, Map<String, JsonElement>>> = try {
        var url = "$baseUrl/$path"
        if (orderBy != null) url += "?orderBy=fields.$orderBy.integerValue"
        if (limitTo != null) url += (if (orderBy != null) "&" else "?") + "pageSize=$limitTo"
        val res = client.get(url) { idToken?.let { header("Authorization", "Bearer $it") } }
        if (!res.status.isSuccess()) emptyList()
        else {
            val j = json.parseToJsonElement(res.bodyAsText()).jsonObject
            j["documents"]?.jsonArray?.mapNotNull { doc ->
                val name = doc.jsonObject["name"]?.jsonPrimitive?.content?.substringAfterLast("/") ?: return@mapNotNull null
                val fields = doc.jsonObject["fields"]?.jsonObject?.mapValues { (_, v) -> extractValue(v) } ?: return@mapNotNull null
                name to fields
            } ?: emptyList()
        }
    } catch (_: Exception) { emptyList() }

    private suspend fun writeDocument(path: String, data: Map<String, Any?>) {
        val fields = data.entries.associate { (k, v) -> k to toFirestoreValue(v) }
        client.patch("$baseUrl/$path?currentDocument.exists=false") {
            idToken?.let { header("Authorization", "Bearer $it") }
            contentType(ContentType.Application.Json)
            setBody(mapOf("fields" to fields))
        }
    }

    private suspend fun patchDocument(path: String, data: Map<String, Any?>) {
        val fields = data.entries.associate { (k, v) -> k to toFirestoreValue(v) }
        val mask   = data.keys.joinToString("&") { "updateMask.fieldPaths=$it" }
        client.patch("$baseUrl/$path?$mask") {
            idToken?.let { header("Authorization", "Bearer $it") }
            contentType(ContentType.Application.Json)
            setBody(mapOf("fields" to fields))
        }
    }

    private suspend fun deleteDocument(path: String) {
        client.delete("$baseUrl/$path") { idToken?.let { header("Authorization", "Bearer $it") } }
    }

    private fun toFirestoreValue(v: Any?): Map<String, Any?> = when (v) {
        null          -> mapOf("nullValue" to null)
        is Boolean    -> mapOf("booleanValue" to v)
        is Int        -> mapOf("integerValue" to v.toString())
        is Long       -> mapOf("integerValue" to v.toString())
        is Double     -> mapOf("doubleValue" to v)
        is String     -> mapOf("stringValue" to v)
        is List<*>    -> mapOf("arrayValue" to mapOf("values" to v.map { toFirestoreValue(it) }))
        is Map<*, *>  -> mapOf("mapValue" to mapOf("fields" to v.entries.associate { (k, val2) -> k.toString() to toFirestoreValue(val2) }))
        else          -> mapOf("stringValue" to v.toString())
    }

    private fun extractValue(v: JsonElement): JsonElement {
        val obj = v.jsonObject
        return when {
            obj.containsKey("stringValue")  -> obj["stringValue"]!!
            obj.containsKey("integerValue") -> obj["integerValue"]!!
            obj.containsKey("booleanValue") -> obj["booleanValue"]!!
            obj.containsKey("doubleValue")  -> obj["doubleValue"]!!
            obj.containsKey("arrayValue")   -> JsonArray(obj["arrayValue"]!!.jsonObject["values"]?.jsonArray?.map { extractValue(it) } ?: emptyList())
            obj.containsKey("mapValue")     -> JsonObject(obj["mapValue"]!!.jsonObject["fields"]?.jsonObject?.mapValues { (_, v2) -> extractValue(v2) } ?: emptyMap())
            obj.containsKey("nullValue")    -> JsonNull
            else -> v
        }
    }

    // ── Parsers ───────────────────────────────────────────────────────────────

    private fun parseUser(id: String, doc: Map<String, JsonElement>) = UserModel(
        id = id,
        numericId      = doc["numericId"]?.jsonPrimitive?.long ?: 0L,
        username       = doc["username"]?.jsonPrimitive?.content ?: "",
        displayName    = doc["displayName"]?.jsonPrimitive?.content ?: "",
        avatarUrl      = doc["avatarUrl"]?.jsonPrimitive?.content ?: "",
        online         = doc["online"]?.jsonPrimitive?.boolean ?: false,
        isBanned       = doc["isBanned"]?.jsonPrimitive?.boolean ?: false,
        isFrozen       = doc["isFrozen"]?.jsonPrimitive?.boolean ?: false,
        isAdmin        = doc["isAdmin"]?.jsonPrimitive?.boolean ?: false,
        isVerified     = doc["isVerified"]?.jsonPrimitive?.boolean ?: false,
        banReason      = doc["banReason"]?.jsonPrimitive?.content ?: "",
        statusEmoji    = doc["statusEmoji"]?.jsonPrimitive?.content ?: "",
        statusText     = doc["statusText"]?.jsonPrimitive?.content ?: "",
        msgSentCount   = doc["msgSentCount"]?.jsonPrimitive?.long ?: 0L,
        blockedUsers   = doc["blockedUsers"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList(),
        mutedChats     = doc["mutedChats"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList(),
        nameHistory    = doc["nameHistory"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList(),
        lastSeenMillis = doc["lastSeenMillis"]?.jsonPrimitive?.long ?: 0L
    )

    private fun parseChat(id: String, doc: Map<String, JsonElement>) = ChatModel(
        id = id,
        name                  = doc["name"]?.jsonPrimitive?.content ?: "",
        isGroup               = doc["isGroup"]?.jsonPrimitive?.boolean ?: false,
        isDm                  = doc["isDm"]?.jsonPrimitive?.boolean ?: false,
        isBot                 = doc["isBot"]?.jsonPrimitive?.boolean ?: false,
        members               = doc["members"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList(),
        adminIds              = doc["adminIds"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList(),
        lastMessage           = doc["lastMessage"]?.jsonPrimitive?.content ?: "",
        lastMessageTimeMillis = doc["lastMessageTimeMillis"]?.jsonPrimitive?.long ?: 0L,
        createdBy             = doc["createdBy"]?.jsonPrimitive?.content ?: "",
        pinned                = doc["pinned"]?.jsonPrimitive?.boolean ?: false,
        pinnedMessageId       = doc["pinnedMessageId"]?.jsonPrimitive?.content ?: "",
        pinnedLinks           = doc["pinnedLinks"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList(),
        inviteCode            = doc["inviteCode"]?.jsonPrimitive?.content ?: "",
        messageCount          = doc["messageCount"]?.jsonPrimitive?.long ?: 0L,
        description           = doc["description"]?.jsonPrimitive?.content ?: ""
    )

    private fun parseMessage(id: String, chatId: String, doc: Map<String, JsonElement>) = MessageModel(
        id = id, chatId = chatId,
        senderId        = doc["senderId"]?.jsonPrimitive?.content ?: "",
        senderName      = doc["senderName"]?.jsonPrimitive?.content ?: "",
        senderAvatarUrl = doc["senderAvatarUrl"]?.jsonPrimitive?.content ?: "",
        text            = doc["text"]?.jsonPrimitive?.content ?: "",
        imageBase64     = doc["imageBase64"]?.jsonPrimitive?.content ?: "",
        voiceBase64     = doc["voiceBase64"]?.jsonPrimitive?.content ?: "",
        voiceDurationSec= doc["voiceDurationSec"]?.jsonPrimitive?.int ?: 0,
        gifUrl          = doc["gifUrl"]?.jsonPrimitive?.content ?: "",
        replyToId       = doc["replyToId"]?.jsonPrimitive?.content ?: "",
        replyToText     = doc["replyToText"]?.jsonPrimitive?.content ?: "",
        reactions       = doc["reactions"]?.jsonObject?.mapValues { (_, v) ->
            v.jsonArray.map { it.jsonPrimitive.content }
        } ?: emptyMap(),
        readBy          = doc["readBy"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList(),
        isDeleted       = doc["isDeleted"]?.jsonPrimitive?.boolean ?: false,
        isPinned        = doc["isPinned"]?.jsonPrimitive?.boolean ?: false,
        isEdited        = doc["isEdited"]?.jsonPrimitive?.boolean ?: false,
        starredBy       = doc["starredBy"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList(),
        expiresAtMillis = doc["expiresAtMillis"]?.jsonPrimitive?.longOrNull,
        isPoll          = doc["isPoll"]?.jsonPrimitive?.boolean ?: false,
        pollQuestion    = doc["pollQuestion"]?.jsonPrimitive?.content ?: "",
        pollOptions     = doc["pollOptions"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList(),
        pollVotes       = doc["pollVotes"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content } ?: emptyMap(),
        timestampMillis = doc["timestampMillis"]?.jsonPrimitive?.long ?: doc["clientTimestamp"]?.jsonPrimitive?.long ?: 0L,
        clientTimestamp = doc["clientTimestamp"]?.jsonPrimitive?.long ?: 0L
    )

    // ── Helpers ───────────────────────────────────────────────────────────────

    private suspend fun getPassphrases(): List<String> = try {
        val doc = getDocument("passphrases/active") ?: return listOf("22sch")
        doc["phrases"]?.jsonArray?.map { it.jsonPrimitive.content } ?: listOf("22sch")
    } catch (_: Exception) { listOf("22sch") }

    private suspend fun generateNumericIdRest(): Long = try {
        val doc = getDocument("counters/user_ids")
        val next = (doc?.get("next")?.jsonPrimitive?.long ?: 100000L) + 1L
        patchDocument("counters/user_ids", mapOf("next" to next))
        next
    } catch (_: Exception) { (100000L..999999L).random() }

    private suspend fun createBotChatRest(uid: String, displayName: String) {
        val chatId = "bot_$uid"
        writeDocument("chats/$chatId", mapOf(
            "id" to chatId, "name" to "VerySchool BOT", "isBot" to true, "isDm" to false, "isGroup" to false,
            "members" to listOf(uid, "BOT"), "adminIds" to emptyList<String>(), "createdBy" to "BOT",
            "lastMessage" to "", "pinnedLinks" to emptyList<String>(), "pinned" to false,
            "messageCount" to 0, "description" to "", "inviteCode" to ""
        ))
        sendMessage(chatId, "BOT", "VerySchool BOT", "", "👋 Привет, $displayName! Добро пожаловать в VerySchool.")
    }

    private fun buildUserDoc(uid: String, numId: Long, username: String, displayName: String, passphrase: String) = mapOf(
        "id" to uid, "numericId" to numId, "username" to username, "displayName" to displayName,
        "passphrase" to passphrase, "online" to true, "isBanned" to false, "isFrozen" to false,
        "isAdmin" to false, "isVerified" to false, "avatarUrl" to "", "msgSentCount" to 0L,
        "nameHistory" to listOf(displayName), "blockedUsers" to emptyList<String>(),
        "mutedChats" to emptyList<String>(), "lastSeenMillis" to currentTimeMillis()
    )

    private fun mapError(msg: String): String = when {
        "EMAIL_EXISTS" in msg         -> "Email уже зарегистрирован"
        "WEAK_PASSWORD" in msg        -> "Пароль минимум 6 символов"
        "NETWORK" in msg.uppercase()  -> "Нет интернета"
        "INVALID_LOGIN" in msg || "INVALID_PASSWORD" in msg || "EMAIL_NOT_FOUND" in msg -> "Неверный email или пароль"
        "TOO_MANY_ATTEMPTS" in msg    -> "Слишком много попыток"
        else                          -> msg.take(100)
    }
}
