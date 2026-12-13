package com.homeboundlabs.trace.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("trace", Context.MODE_PRIVATE)

    private val _currency = MutableStateFlow(sp.getString(KEY_CURRENCY, "₹") ?: "₹")
    val currency: StateFlow<String> = _currency.asStateFlow()

    private val _quickAdd = MutableStateFlow(sp.getBoolean(KEY_QUICK_ADD, true))
    val quickAddEnabled: StateFlow<Boolean> = _quickAdd.asStateFlow()

    private val _name = MutableStateFlow(sp.getString(KEY_NAME, "") ?: "")
    val name: StateFlow<String> = _name.asStateFlow()

    fun setCurrency(value: String) {
        sp.edit().putString(KEY_CURRENCY, value).apply(); _currency.value = value
    }

    fun setQuickAddEnabled(value: Boolean) {
        sp.edit().putBoolean(KEY_QUICK_ADD, value).apply(); _quickAdd.value = value
    }

    fun setName(value: String) {
        sp.edit().putString(KEY_NAME, value).apply(); _name.value = value
    }

    private val _avatar = MutableStateFlow(sp.getInt(KEY_AVATAR, -1))
    /** Which ink drawing the user picked for splits (an index into the avatar set), or -1 before they pick. */
    val avatar: StateFlow<Int> = _avatar.asStateFlow()

    fun setAvatar(value: Int) {
        sp.edit().putInt(KEY_AVATAR, value).apply(); _avatar.value = value
    }

    private val _themeMode = MutableStateFlow(ThemeMode.from(sp.getString(KEY_THEME, null)))
    /** Light, dark, or whatever the phone uses. */
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    fun setThemeMode(value: ThemeMode) {
        sp.edit().putString(KEY_THEME, value.id).apply(); _themeMode.value = value
    }

    /** Category currently selected in the lock-screen quick-add notification. */
    var quickCategory: Category
        get() = Category.of(sp.getString(KEY_QUICK_CAT, Category.Food.id)!!)
        set(value) = sp.edit().putString(KEY_QUICK_CAT, value.id).apply()

    var askedNotificationPermission: Boolean
        get() = sp.getBoolean(KEY_ASKED, false)
        set(value) = sp.edit().putBoolean(KEY_ASKED, value).apply()

    /** Mic is asked for once at start (unlocked), so voice works later on the lock screen without a prompt. */
    var askedMicPermission: Boolean
        get() = sp.getBoolean(KEY_ASKED_MIC, false)
        set(value) = sp.edit().putBoolean(KEY_ASKED_MIC, value).apply()

    /** Set the first time the add box opens while the phone is locked: proof it works on this device. */
    var lockScreenVerified: Boolean
        get() = sp.getBoolean(KEY_LOCK_VERIFIED, false)
        set(value) = sp.edit().putBoolean(KEY_LOCK_VERIFIED, value).apply()

    private val _budgets = MutableStateFlow(decodeBudgets(sp.getString(KEY_BUDGETS, "") ?: ""))
    /** Monthly spending limits: category id → limit in minor units. */
    val budgets: StateFlow<Map<String, Long>> = _budgets.asStateFlow()

    fun setBudget(categoryId: String, limitMinor: Long?) {
        val next = _budgets.value.toMutableMap().apply { if (limitMinor == null || limitMinor <= 0) remove(categoryId) else put(categoryId, limitMinor) }
        sp.edit().putString(KEY_BUDGETS, next.entries.joinToString(";") { "${it.key}=${it.value}" }).apply()
        _budgets.value = next
    }

    private fun decodeBudgets(raw: String): Map<String, Long> = raw.split(';').mapNotNull { part ->
        val i = part.lastIndexOf('=')
        if (i <= 0) null else part.substring(i + 1).toLongOrNull()?.let { part.substring(0, i) to it }
    }.toMap()

    private val _dismissedTips = MutableStateFlow(sp.getStringSet(KEY_DISMISSED_TIPS, emptySet())!!.toSet())
    /** Insights tips hidden with "Not now", as "2026-11:tip-id" so each only stays hidden for its month. */
    val dismissedTips: StateFlow<Set<String>> = _dismissedTips.asStateFlow()

    fun dismissTip(key: String) {
        val next = _dismissedTips.value + key
        sp.edit().putStringSet(KEY_DISMISSED_TIPS, next).apply()
        _dismissedTips.value = next
    }

    private val _upiId = MutableStateFlow(sp.getString(KEY_UPI, "") ?: "")
    /** The user's own UPI ID, put in the QR on payment requests. Only ever stored on this phone. */
    val upiId: StateFlow<String> = _upiId.asStateFlow()

    fun setUpiId(value: String) {
        sp.edit().putString(KEY_UPI, value.trim()).apply(); _upiId.value = value.trim()
    }

    /** Last message style picked for a payment request (see RequestTone). */
    var requestTone: String
        get() = sp.getString(KEY_TONE, "casual") ?: "casual"
        set(value) = sp.edit().putString(KEY_TONE, value).apply()

    private val _celebrated = MutableStateFlow(sp.getInt(KEY_CELEBRATED, 0))
    /** The biggest streak milestone already celebrated on Home, so each shows once. */
    val celebratedMilestone: StateFlow<Int> = _celebrated.asStateFlow()

    fun setCelebratedMilestone(value: Int) {
        sp.edit().putInt(KEY_CELEBRATED, value).apply(); _celebrated.value = value
    }

    /** People with a due-date reminder currently scheduled, so stale ones can be cancelled. */
    var reminderPeople: Set<Long>
        get() = sp.getStringSet(KEY_REMINDERS, emptySet())!!.mapNotNull { it.toLongOrNull() }.toSet()
        set(value) = sp.edit().putStringSet(KEY_REMINDERS, value.map { it.toString() }.toSet()).apply()

    var onboarded: Boolean
        get() = sp.getBoolean(KEY_ONBOARDED, false)
        set(value) = sp.edit().putBoolean(KEY_ONBOARDED, value).apply()

    /** True on installs that received the old debug sample data. */
    val hadSampleData: Boolean get() = sp.getBoolean(KEY_SEEDED, false)

    var sampleDataRemoved: Boolean
        get() = sp.getBoolean(KEY_SAMPLE_REMOVED, false)
        set(value) = sp.edit().putBoolean(KEY_SAMPLE_REMOVED, value).apply()

    private companion object {
        const val KEY_CURRENCY = "currency"
        const val KEY_QUICK_ADD = "quick_add"
        const val KEY_NAME = "name"
        const val KEY_AVATAR = "avatar"
        const val KEY_QUICK_CAT = "quick_cat"
        const val KEY_ASKED = "asked_notif"
        const val KEY_ASKED_MIC = "asked_mic"
        const val KEY_SEEDED = "seeded"
        const val KEY_SAMPLE_REMOVED = "sample_removed"
        const val KEY_ONBOARDED = "onboarded"
        const val KEY_BUDGETS = "budgets"
        const val KEY_LOCK_VERIFIED = "lock_verified"
        const val KEY_THEME = "theme"
        const val KEY_DISMISSED_TIPS = "dismissed_tips"
        const val KEY_UPI = "upi_id"
        const val KEY_CELEBRATED = "celebrated_milestone"
        const val KEY_TONE = "request_tone"
        const val KEY_REMINDERS = "reminder_people"
    }
}

enum class ThemeMode(val id: String) {
    System("system"), Light("light"), Dark("dark");

    companion object {
        fun from(id: String?): ThemeMode = entries.firstOrNull { it.id == id } ?: System
    }
}
