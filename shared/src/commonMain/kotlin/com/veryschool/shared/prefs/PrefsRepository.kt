package com.veryschool.shared.prefs

import com.russhwolf.settings.Settings
import com.veryschool.shared.models.*
import kotlinx.coroutines.flow.*

/**
 * Мультиплатформенный менеджер настроек.
 * Android: NSUserDefaults через multiplatform-settings (обёртка над DataStore для KMM)
 * iOS: NSUserDefaults напрямую через multiplatform-settings
 */
class PrefsRepository(private val settings: Settings) {

    companion object {
        private const val KEY_USER_ID      = "user_id"
        private const val KEY_USERNAME     = "username"
        private const val KEY_DISPLAY_NAME = "display_name"
        private const val KEY_AVATAR_URL   = "avatar_url"
        private const val KEY_IS_ADMIN     = "is_admin"
        private const val KEY_THEME        = "theme"
        private const val KEY_BUBBLE_STYLE = "bubble_style"
        private const val KEY_FONT_SIZE    = "font_size"
        private const val KEY_CHAT_BG      = "chat_bg"
        private const val KEY_TIME_FORMAT  = "time_format"
        private const val KEY_COMPACT_MODE = "compact_mode"
        private const val KEY_NOTIF_MSG    = "notif_msg"
        private const val KEY_NOTIF_SYS    = "notif_sys"
        private const val KEY_NOTIF_SOUND  = "notif_sound"
        private const val KEY_NOTIF_VIB    = "notif_vib"
        private const val KEY_NOTIF_PREVIEW= "notif_preview"
        private const val KEY_NOTIF_GROUPS = "notif_groups"
        private const val KEY_HIDE_ONLINE  = "hide_online"
        private const val KEY_HIDE_READ    = "hide_read"
        private const val KEY_HIDE_STATUS  = "hide_status"
        private const val KEY_AUTO_DL      = "auto_download"
        private const val KEY_SEND_QUALITY = "send_quality"
    }

    val userId:      String  get() = settings.getString(KEY_USER_ID, "")
    val username:    String  get() = settings.getString(KEY_USERNAME, "")
    val displayName: String  get() = settings.getString(KEY_DISPLAY_NAME, "")
    val avatarUrl:   String  get() = settings.getString(KEY_AVATAR_URL, "")
    val isAdmin:     Boolean get() = settings.getBoolean(KEY_IS_ADMIN, false)
    val theme:       AppTheme    get() = AppTheme.valueOf(settings.getString(KEY_THEME, AppTheme.DARK.name))
    val bubbleStyle: BubbleStyle get() = BubbleStyle.valueOf(settings.getString(KEY_BUBBLE_STYLE, BubbleStyle.ROUND.name))
    val fontSize:    FontSize    get() = FontSize.valueOf(settings.getString(KEY_FONT_SIZE, FontSize.MEDIUM.name))
    val chatBg:      ChatBg      get() = ChatBg.valueOf(settings.getString(KEY_CHAT_BG, ChatBg.NONE.name))
    val timeFormat:  TimeFormat  get() = TimeFormat.valueOf(settings.getString(KEY_TIME_FORMAT, TimeFormat.H24.name))
    val compactMode: Boolean get() = settings.getBoolean(KEY_COMPACT_MODE, false)
    val notifMsg:    Boolean get() = settings.getBoolean(KEY_NOTIF_MSG, true)
    val notifSys:    Boolean get() = settings.getBoolean(KEY_NOTIF_SYS, true)
    val notifSound:  Boolean get() = settings.getBoolean(KEY_NOTIF_SOUND, true)
    val notifVib:    Boolean get() = settings.getBoolean(KEY_NOTIF_VIB, true)
    val notifPreview:Boolean get() = settings.getBoolean(KEY_NOTIF_PREVIEW, true)
    val notifGroups: Boolean get() = settings.getBoolean(KEY_NOTIF_GROUPS, true)
    val hideOnline:  Boolean get() = settings.getBoolean(KEY_HIDE_ONLINE, false)
    val hideRead:    Boolean get() = settings.getBoolean(KEY_HIDE_READ, false)
    val hideStatus:  Boolean get() = settings.getBoolean(KEY_HIDE_STATUS, false)
    val autoDownload:Boolean get() = settings.getBoolean(KEY_AUTO_DL, true)
    val sendQuality: String  get() = settings.getString(KEY_SEND_QUALITY, "MEDIUM")

    fun saveUser(id: String, username: String, displayName: String, avatarUrl: String, isAdmin: Boolean) {
        settings.putString(KEY_USER_ID, id)
        settings.putString(KEY_USERNAME, username)
        settings.putString(KEY_DISPLAY_NAME, displayName)
        settings.putString(KEY_AVATAR_URL, avatarUrl)
        settings.putBoolean(KEY_IS_ADMIN, isAdmin)
    }

    fun saveTheme(v: AppTheme)          { settings.putString(KEY_THEME, v.name) }
    fun saveBubbleStyle(v: BubbleStyle) { settings.putString(KEY_BUBBLE_STYLE, v.name) }
    fun saveFontSize(v: FontSize)       { settings.putString(KEY_FONT_SIZE, v.name) }
    fun saveChatBg(v: ChatBg)           { settings.putString(KEY_CHAT_BG, v.name) }
    fun saveTimeFormat(v: TimeFormat)   { settings.putString(KEY_TIME_FORMAT, v.name) }
    fun saveCompactMode(v: Boolean)     { settings.putBoolean(KEY_COMPACT_MODE, v) }
    fun saveNotifMsg(v: Boolean)        { settings.putBoolean(KEY_NOTIF_MSG, v) }
    fun saveNotifSys(v: Boolean)        { settings.putBoolean(KEY_NOTIF_SYS, v) }
    fun saveNotifSound(v: Boolean)      { settings.putBoolean(KEY_NOTIF_SOUND, v) }
    fun saveNotifVib(v: Boolean)        { settings.putBoolean(KEY_NOTIF_VIB, v) }
    fun saveNotifPreview(v: Boolean)    { settings.putBoolean(KEY_NOTIF_PREVIEW, v) }
    fun saveNotifGroups(v: Boolean)     { settings.putBoolean(KEY_NOTIF_GROUPS, v) }
    fun saveHideOnline(v: Boolean)      { settings.putBoolean(KEY_HIDE_ONLINE, v) }
    fun saveHideRead(v: Boolean)        { settings.putBoolean(KEY_HIDE_READ, v) }
    fun saveHideStatus(v: Boolean)      { settings.putBoolean(KEY_HIDE_STATUS, v) }
    fun saveAutoDownload(v: Boolean)    { settings.putBoolean(KEY_AUTO_DL, v) }
    fun saveSendQuality(v: String)      { settings.putString(KEY_SEND_QUALITY, v) }

    fun clear() { settings.clear() }
}
