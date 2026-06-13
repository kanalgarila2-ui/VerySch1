package com.veryschool.shared.models

import kotlinx.serialization.Serializable

enum class AppTheme    { DARK, LIGHT, SYSTEM }
enum class BubbleStyle { ROUND, SHARP, RECT }
enum class FontSize    { SMALL, MEDIUM, LARGE }
enum class ChatBg      { NONE, DOTS, GRID, STARS, GRADIENT, WAVES }
enum class TimeFormat  { H24, H12 }

@Serializable
data class UserModel(
    val id: String = "",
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
    val lastSeenMillis: Long = 0L
) {
    fun statusDisplay() = when {
        statusEmoji.isNotEmpty() && statusText.isNotEmpty() -> "$statusEmoji $statusText"
        statusEmoji.isNotEmpty() -> statusEmoji
        statusText.isNotEmpty()  -> statusText
        else -> ""
    }
    fun lastSeenText(): String {
        val diff = currentTimeMillis() - lastSeenMillis
        return when {
            online             -> "онлайн"
            diff < 60_000      -> "только что"
            diff < 3_600_000   -> "был(а) ${diff / 60_000} мин назад"
            diff < 86_400_000  -> "был(а) ${diff / 3_600_000} ч назад"
            diff < 172_800_000 -> "был(а) вчера"
            else               -> "был(а) давно"
        }
    }
}

@Serializable
data class ChatModel(
    val id: String = "",
    val name: String = "",
    val isGroup: Boolean = false,
    val isDm: Boolean = false,
    val isBot: Boolean = false,
    val members: List<String> = emptyList(),
    val adminIds: List<String> = emptyList(),
    val avatarUrl: String = "",
    val lastMessage: String = "",
    val lastMessageTimeMillis: Long = 0L,
    val lastMessageSenderId: String = "",
    val createdBy: String = "",
    val pinned: Boolean = false,
    val pinnedMessageId: String = "",
    val pinnedLinks: List<String> = emptyList(),
    val inviteCode: String = "",
    val messageCount: Long = 0L,
    val description: String = "",
    val archivedBy: List<String> = emptyList()
)

@Serializable
data class MessageModel(
    val id: String = "",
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
    val expiresAtMillis: Long? = null,
    val pollQuestion: String = "",
    val pollOptions: List<String> = emptyList(),
    val pollVotes: Map<String, String> = emptyMap(),
    val isPoll: Boolean = false,
    val timestampMillis: Long = 0L,
    val clientTimestamp: Long = 0L
)

@Serializable
data class StarredMessage(
    val id: String = "",
    val userId: String = "",
    val messageId: String = "",
    val chatId: String = "",
    val text: String = "",
    val senderName: String = "",
    val starredAtMillis: Long = 0L
)

@Serializable
data class AuthResult(val success: Boolean, val user: UserModel? = null, val error: String = "")

data class MessageUiModel(
    val id: String, val chatId: String, val senderId: String,
    val senderName: String, val senderAvatarUrl: String,
    val text: String, val imageUrl: String, val imageBase64: String,
    val voiceBase64: String = "", val voiceDurationSec: Int = 0, val gifUrl: String = "",
    val replyToId: String, val replyToText: String,
    val reactions: Map<String, List<String>>, val readBy: List<String>,
    val isDeleted: Boolean, val isPinned: Boolean,
    val isEdited: Boolean = false, val starredBy: List<String> = emptyList(),
    val timestamp: Long, var isPending: Boolean = false, val expiresAt: Long? = null,
    val isPoll: Boolean = false, val pollQuestion: String = "",
    val pollOptions: List<String> = emptyList(), val pollVotes: Map<String, String> = emptyMap()
)

fun MessageModel.toUi() = MessageUiModel(
    id = id, chatId = chatId, senderId = senderId, senderName = senderName,
    senderAvatarUrl = senderAvatarUrl, text = text, imageUrl = imageUrl,
    imageBase64 = imageBase64, voiceBase64 = voiceBase64, voiceDurationSec = voiceDurationSec,
    gifUrl = gifUrl, replyToId = replyToId, replyToText = replyToText,
    reactions = reactions, readBy = readBy, isDeleted = isDeleted, isPinned = isPinned,
    isEdited = isEdited, starredBy = starredBy, timestamp = timestampMillis,
    expiresAt = expiresAtMillis, isPoll = isPoll, pollQuestion = pollQuestion,
    pollOptions = pollOptions, pollVotes = pollVotes
)

expect fun currentTimeMillis(): Long
