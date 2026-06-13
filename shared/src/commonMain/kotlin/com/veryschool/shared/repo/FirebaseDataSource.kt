package com.veryschool.shared.repo

import com.veryschool.shared.models.*
import kotlinx.coroutines.flow.Flow

/**
 * Общий интерфейс репозитория.
 * Реализован по-разному для Android (через Firebase SDK) и iOS (через Ktor + Firebase REST API)
 */
interface FirebaseDataSource {
    val currentUid: String?
    val isLoggedIn: Boolean

    // Auth
    suspend fun register(email: String, password: String, username: String, displayName: String, passphrase: String): AuthResult
    suspend fun login(email: String, password: String, passphrase: String): AuthResult
    suspend fun logout()

    // Users
    fun getUsersFlow(): Flow<List<UserModel>>
    fun getUserFlow(uid: String): Flow<UserModel?>
    suspend fun findUser(query: String): UserModel?
    suspend fun updateUser(uid: String, updates: Map<String, Any>): Boolean
    suspend fun blockUser(myUid: String, targetUid: String)
    suspend fun unblockUser(myUid: String, targetUid: String)
    suspend fun muteChat(uid: String, chatId: String)
    suspend fun unmuteChat(uid: String, chatId: String)

    // Chats
    fun getChatsFlow(uid: String): Flow<List<ChatModel>>
    suspend fun createDm(myUid: String, otherUid: String, otherName: String): String
    suspend fun createGroup(name: String, memberIds: List<String>, creatorId: String, description: String = ""): String
    suspend fun joinByInviteCode(uid: String, code: String): String?
    suspend fun leaveGroup(chatId: String, uid: String)
    suspend fun archiveChat(chatId: String, uid: String)
    suspend fun unarchiveChat(chatId: String, uid: String)
    suspend fun addPinnedLink(chatId: String, link: String)
    suspend fun removePinnedLink(chatId: String, link: String)

    // Messages
    fun getMessagesFlow(chatId: String, limit: Long = 80): Flow<List<MessageModel>>
    fun getDeletedFlow(): Flow<List<String>>
    fun getTypingFlow(chatId: String): Flow<List<String>>
    suspend fun sendMessage(
        chatId: String, senderId: String, senderName: String, senderAvatarUrl: String,
        text: String, imageBase64: String = "", voiceBase64: String = "", voiceDurationSec: Int = 0,
        gifUrl: String = "", replyToId: String = "", replyToText: String = "",
        isPoll: Boolean = false, pollQuestion: String = "", pollOptions: List<String> = emptyList(),
        expirySec: Int? = null
    ): String
    suspend fun editMessage(chatId: String, messageId: String, newText: String)
    suspend fun deleteMessage(chatId: String, messageId: String, deletedBy: String)
    suspend fun deleteExpiredMessage(chatId: String, messageId: String)
    suspend fun addReaction(chatId: String, messageId: String, uid: String, emoji: String)
    suspend fun votePoll(chatId: String, messageId: String, uid: String, optionIndex: Int)
    suspend fun markAsRead(chatId: String, messageId: String, uid: String)
    suspend fun pinMessage(chatId: String, messageId: String, text: String)
    suspend fun setTypingStatus(chatId: String, uid: String, typing: Boolean)
    suspend fun getMediaMessages(chatId: String): List<MessageModel>
    suspend fun getReadByUsers(chatId: String, messageId: String): List<String>

    // Starred
    fun getStarredFlow(uid: String): Flow<List<StarredMessage>>
    suspend fun starMessage(chatId: String, messageId: String, uid: String, msg: MessageModel)
    suspend fun unstarMessage(chatId: String, messageId: String, uid: String)

    // Bot
    suspend fun sendBotMessage(targetUid: String, text: String)

    fun cleanup()
}
