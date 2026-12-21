package com.example.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.backup.BackupManager
import com.example.backup.BackupPayload
import com.example.backup.BackupResult
import com.example.data.AdaptedMotivationBundle
import com.example.data.AdaptiveMotivationEngine
import com.example.data.OfflineSampleRelapseAnalysisRepository
import com.example.data.RelapseAnalysisRepository
import com.example.data.RelapseRiskReport
import com.example.data.local.CommunityPostEntity
import com.example.data.local.EmotionalState
import com.example.data.local.MotivationalBookmarkEntity
import com.example.data.local.PhysiologicalReadingEntity
import com.example.data.local.SobrietyDao
import com.example.data.local.SobrietyDatabase
import com.example.data.local.TherapyToneMode
import com.example.data.local.WellnessDiaryEntity
import com.example.notifications.NotificationHelper
import com.example.safety.SafetyPlanData
import com.example.safety.SafetyPlanRepository
import com.example.security.CryptoVault
import com.example.sensors.BleHeartRateManager
import com.example.sensors.WearableTelemetryState
import com.example.ui.screens.TrustedContact
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar

enum class AppTab(val titleRu: String) {
    HOME("Главная"),
    MOTIVATION("Мотивация"),
    METHODS("Методы"),
    DIARY("Дневник"),
    HEALTH("Здоровье")
}

data class UserProfileState(
    val userName: String = "Вы",
    val sobrietyStartMillis: Long = System.currentTimeMillis(),
    val dailySpendRub: Int = 0,
    val dailyPureEthanolMl: Int = 0,
    val currentEmotion: EmotionalState = EmotionalState.CALM,
    val toneMode: TherapyToneMode = TherapyToneMode.ADAPTIVE,
    val elderlyLargeFont: Boolean = true,
    val notificationHour: Int = 9,
    val notificationMinute: Int = 0,
    val notificationTimes: Set<String> = setOf("08:00", "12:30", "20:00"),
    val dailyNotificationsEnabled: Boolean = false,
    val checkedSupplementIds: Set<String> = emptySet(),
    val completedMeditationsCount: Int = 0,
    val studiedMaterialIds: Set<String> = emptySet(),
    val userCommunityActionsCount: Int = 0
) {
    val totalSoberHours: Int
        get() = ((System.currentTimeMillis() - sobrietyStartMillis).coerceAtLeast(0L) / 3_600_000L).toInt()

    val soberDays: Int
        get() = totalSoberHours / 24

    val remainingHoursToday: Int
        get() = totalSoberHours % 24

    val moneySavedRub: Int
        get() = (totalSoberHours * dailySpendRub) / 24

    val pureEthanolAvoidedMl: Int
        get() = (totalSoberHours * dailyPureEthanolMl) / 24
}

data class StreakRecord(
    val startMillis: Long,
    val endMillis: Long,
    val days: Int
)

class SobrietyViewModel(
    private val appContext: Context,
    private val dao: SobrietyDao,
    private val analysisRepository: RelapseAnalysisRepository = OfflineSampleRelapseAnalysisRepository()
) : ViewModel() {

    private val prefs = appContext.getSharedPreferences("yasny_bereg_prefs", Context.MODE_PRIVATE)
    val bleManager = BleHeartRateManager(appContext)
    private val safetyPlanRepository = SafetyPlanRepository(appContext)

    private val _selectedTab = MutableStateFlow(AppTab.HOME)
    val selectedTab: StateFlow<AppTab> = _selectedTab.asStateFlow()

    private val _showEmergencyDialog = MutableStateFlow(false)
    val showEmergencyDialog: StateFlow<Boolean> = _showEmergencyDialog.asStateFlow()

    private val _criticalAlertBanner = MutableStateFlow<String?>(null)
    val criticalAlertBanner: StateFlow<String?> = _criticalAlertBanner.asStateFlow()

    private val _statusToast = MutableStateFlow<String?>(null)
    val statusToast: StateFlow<String?> = _statusToast.asStateFlow()

    private val _profile = MutableStateFlow(loadProfileFromPrefs())
    val profile: StateFlow<UserProfileState> = _profile.asStateFlow()

    /** Доверенные контакты SOS-карточки: хранятся локально, без сети. */
    private val _trustedContacts = MutableStateFlow(loadTrustedContacts())
    val trustedContacts: StateFlow<List<TrustedContact>> = _trustedContacts.asStateFlow()

    /** План безопасности: 6 блоков, зашифрованы в приватных prefs. */
    private val _safetyPlan = MutableStateFlow(safetyPlanRepository.load())
    val safetyPlan: StateFlow<SafetyPlanData> = _safetyPlan.asStateFlow()

    /** История завершённых серий трезвости (сброс счётчика не стирает прошлое). */
    private val _streakHistory = MutableStateFlow(loadStreakHistory())
    val streakHistory: StateFlow<List<StreakRecord>> = _streakHistory.asStateFlow()

    val bestStreakDays: Int
        get() = _streakHistory.value.maxOfOrNull { it.days } ?: 0

    /** Замок приложения (биометрия/PIN устройства), выключен по умолчанию. */
    private val _appLockEnabled = MutableStateFlow(prefs.getBoolean("app_lock_enabled", false))
    val appLockEnabled: StateFlow<Boolean> = _appLockEnabled.asStateFlow()

    /** Первый запуск: пока false — показываем онбординг. */
    val onboardingCompleted: Boolean get() = prefs.getBoolean("onboarding_completed", false)

    private fun loadTrustedContacts(): List<TrustedContact> {
        val raw = prefs.getString("trusted_contacts_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val name = obj.optString("name")
                val phone = obj.optString("phone")
                if (name.isBlank() || phone.isBlank()) null else TrustedContact(name, phone)
            }
        }.getOrDefault(emptyList())
    }

    private fun saveTrustedContacts(list: List<TrustedContact>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("name", it.name).put("phone", it.phone)) }
        prefs.edit().putString("trusted_contacts_json", arr.toString()).apply()
    }

    fun addTrustedContact(contact: TrustedContact) {
        val current = _trustedContacts.value
        if (current.any { it.phone == contact.phone }) {
            _statusToast.value = "Такой контакт уже добавлен"
            return
        }
        val next = current + contact
        _trustedContacts.value = next
        saveTrustedContacts(next)
    }

    fun removeTrustedContact(contact: TrustedContact) {
        val next = _trustedContacts.value.filterNot { it.phone == contact.phone }
        _trustedContacts.value = next
        saveTrustedContacts(next)
    }

    fun saveSafetyPlan(plan: SafetyPlanData): Boolean {
        val ok = safetyPlanRepository.save(plan)
        if (ok) {
            _safetyPlan.value = plan
            _statusToast.value = "План безопасности сохранён и зашифрован на устройстве"
        } else {
            _statusToast.value = "Не удалось зашифровать план — он не сохранён. Перезапустите приложение и попробуйте снова."
        }
        return ok
    }

    private fun loadStreakHistory(): List<StreakRecord> {
        val raw = prefs.getString("streak_history_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                StreakRecord(
                    startMillis = obj.optLong("start"),
                    endMillis = obj.optLong("end"),
                    days = obj.optInt("days")
                )
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Поток срыва: зафиксировать употребление. Прошлая серия не стирается —
     * сохраняется в историю, счётчик начинается заново с выбранного момента.
     */
    fun registerRelapse(lastDrinkMillis: Long) {
        val current = _profile.value
        val start = current.sobrietyStartMillis
        val end = System.currentTimeMillis()
        val days = ((end - start).coerceAtLeast(0L) / 86_400_000L).toInt()
        val record = StreakRecord(start, end, days)
        val history = _streakHistory.value + record
        _streakHistory.value = history
        prefs.edit().putString("streak_history_json", JSONArray().apply {
            history.forEach {
                put(JSONObject().put("start", it.startMillis).put("end", it.endMillis).put("days", it.days))
            }
        }.toString()).apply()
        // Новая серия — вехи 7/30/90/180/365 должны поздравиться заново
        prefs.edit()
            .putBoolean("milestone_7_celebrated", false)
            .putBoolean("milestone_30_celebrated", false)
            .putBoolean("milestone_90_celebrated", false)
            .putBoolean("milestone_180_celebrated", false)
            .putBoolean("milestone_365_celebrated", false)
            .apply()
        _profile.value = current.copy(sobrietyStartMillis = lastDrinkMillis)
        saveProfileToPrefs(_profile.value)
        _statusToast.value = if (days > 0) {
            "Серия $days дн. сохранена в историю. Счётчик запущен заново — срыв не отменяет пройденного пути."
        } else {
            "Счётчик запущен заново. Прошлый путь не отменён — он в истории серий."
        }
    }

    /** Онбординг: дата последнего употребления + приватность. */
    fun completeOnboarding(lastDrinkMillis: Long) {
        prefs.edit().putBoolean("onboarding_completed", true).apply()
        val updated = _profile.value.copy(sobrietyStartMillis = lastDrinkMillis)
        _profile.value = updated
        saveProfileToPrefs(updated)
    }

    fun setAppLockEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("app_lock_enabled", enabled).apply()
        _appLockEnabled.value = enabled
        _statusToast.value = if (enabled) {
            "Замок включён: приложение будет просить разблокировку устройства"
        } else {
            "Замок приложения выключен"
        }
    }

    fun buildBackupContent(passphrase: String): BackupResult {
        val payload = BackupPayload(
            formatVersion = BackupManager.FORMAT_VERSION,
            createdAtMillis = System.currentTimeMillis(),
            profile = _profile.value,
            diaryEntries = diaryEntries.value,
            vitalsReadings = vitalsReadings.value,
            bookmarks = bookmarks.value,
            communityPosts = communityPosts.value
        )
        return BackupManager.createBackupContent(passphrase, payload)
    }

    /**
     * Восстановление: профиль заменяется, записи дневника/замеров/ленты/закладок
     * добавляются к текущим (дубликаты по id исключаются простым порядковым id —
     * вставляем с авто-генерацией, чтобы не затереть существующие).
     */
    fun restoreFromBackup(content: String, passphrase: String) {
        viewModelScope.launch {
            when (val restored = BackupManager.restoreBackupContent(content, passphrase)) {
                is BackupResult.Error -> _statusToast.value = restored.message
                is BackupResult.Success -> {
                    val ok = runCatching {
                        val payload = restored.payload
                        payload.diaryEntries.forEach { dao.insertDiaryEntry(it.copy(id = 0)) }
                        payload.vitalsReadings.forEach { dao.insertPhysiologicalReading(it.copy(id = 0)) }
                        payload.bookmarks.forEach { dao.addBookmark(it) }
                        payload.communityPosts.forEach { dao.insertCommunityPost(it.copy(id = 0)) }
                        prefs.edit().putBoolean("onboarding_completed", true).apply()
                        _profile.value = payload.profile
                        saveProfileToPrefs(payload.profile)
                    }
                    _statusToast.value = if (ok.isSuccess) {
                        "Резервная копия восстановлена: дневник, замеры и лента добавлены"
                    } else {
                        "Копия расшифрована, но при записи в базу произошла ошибка — попробуйте снова"
                    }
                }
            }
        }
    }

    /**
     * Time-derived counters (soberDays / remainingHoursToday / moneySavedRub) are
     * computed from the wall clock inside UserProfileState, so re-emitting the profile
     * every minute makes them tick over in the UI even without user interaction.
     */
    private fun startProfileTicker() {
        viewModelScope.launch {
            while (isActive) {
                delay(60_000L)
                _profile.value = _profile.value.copy()
            }
        }
    }

    val diaryEntries: StateFlow<List<WellnessDiaryEntity>> = dao.observeDiaryEntries()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val vitalsReadings: StateFlow<List<PhysiologicalReadingEntity>> = dao.observePhysiologicalReadings()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val bookmarks: StateFlow<List<MotivationalBookmarkEntity>> = dao.observeBookmarks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val communityPosts: StateFlow<List<CommunityPostEntity>> = dao.observeCommunityPosts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val wearableState: StateFlow<WearableTelemetryState> = bleManager.state

    private val _relapseReport = MutableStateFlow<RelapseRiskReport?>(null)
    val relapseReport: StateFlow<RelapseRiskReport?> = _relapseReport.asStateFlow()

    private val _isAnalyzingRisk = MutableStateFlow(false)
    val isAnalyzingRisk: StateFlow<Boolean> = _isAnalyzingRisk.asStateFlow()

    /**
     * Ticks periodically so time-derived UI values (soberDays / remainingHoursToday /
     * moneySavedRub, which are computed from the wall clock inside UserProfileState)
     * refresh even when no other state changes. The emitted value is the current day of
     * year, which additionally rotates the daily motivation bundle around midnight.
     */
    private val dayOfYearFlow = flow {
        while (true) {
            emit(Calendar.getInstance().get(Calendar.DAY_OF_YEAR))
            delay(5 * 60_000L)
        }
    }

    val adaptedMotivation: StateFlow<AdaptedMotivationBundle> = combine(
        _profile,
        diaryEntries,
        dayOfYearFlow
    ) { prof, diary, dayOfYear ->
        val latestCraving = diary.firstOrNull()?.cravingLevel ?: -1
        AdaptiveMotivationEngine.selectAdaptedBundle(
            soberDays = prof.soberDays,
            currentEmotion = prof.currentEmotion,
            cravingLevel = latestCraving,
            stressIndex = 0,
            toneMode = prof.toneMode,
            dayOfYear = dayOfYear
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = AdaptiveMotivationEngine.selectAdaptedBundle(
            soberDays = _profile.value.soberDays,
            currentEmotion = _profile.value.currentEmotion,
            cravingLevel = -1,
            stressIndex = 0,
            toneMode = _profile.value.toneMode
        )
    )

    init {
        NotificationHelper.ensureChannelsCreated(appContext)
        NotificationHelper.restoreSavedSchedule(appContext)
        seedInitialDataIfNeeded()
        cleanupOrphanPhotos()
        refreshRelapseAnalytics()
        startProfileTicker()
        celebrateMilestonesIfNeeded()
    }

    /**
     * Вехи 7/30/90/180/365 дней (аудит, этап 2): поздравление приходит один раз
     * на серию при первом открытии приложения в день вехи или позже. Не —
     * фоновый трекинг: без запуска приложения уведомления не будет.
     */
    private fun celebrateMilestonesIfNeeded() {
        val days = _profile.value.soberDays
        val messages = mapOf(
            7 to "7 дней трезвости: первая неделя — самая трудная, она позади. Организм уже начинает восстанавливаться.",
            30 to "30 дней трезвости: месяц — серьёзная веха. Сон и самочувствие обычно заметно стабильнее.",
            90 to "90 дней трезвости: три месяца — период, когда новые привычки закрепляются. Держитесь.",
            180 to "Полгода трезвости: 180 дней. Вы прошли путь, который многим кажется невозможным.",
            365 to "Год трезвости: 365 дней. Это большая работа и большая победа — бережно относитесь к себе и дальше."
        )
        messages.forEach { (milestone, text) ->
            val flag = "milestone_${milestone}_celebrated"
            if (days >= milestone && !prefs.getBoolean(flag, false)) {
                val sent = NotificationHelper.sendNotificationNow(
                    context = appContext,
                    title = "Веха: $milestone дн. трезвости",
                    body = text
                )
                if (sent) {
                    prefs.edit().putBoolean(flag, true).apply()
                } else {
                    // Разрешения нет — не помечаем, чтобы поздравить, когда появится
                }
            }
        }
    }

    private fun loadProfileFromPrefs(): UserProfileState {
        val defaultStart = System.currentTimeMillis()
        val startMillis = prefs.getLong("sobriety_start_millis", defaultStart)
        val spend = prefs.getInt("daily_spend_rub", 0)
        val ethanol = prefs.getInt("daily_ethanol_ml", 0).coerceAtLeast(0)
        val emotionName = prefs.getString("current_emotion", EmotionalState.CALM.name) ?: EmotionalState.CALM.name
        val toneName = prefs.getString("tone_mode", TherapyToneMode.ADAPTIVE.name) ?: TherapyToneMode.ADAPTIVE.name
        val largeFont = prefs.getBoolean("elderly_large_font", true)
        val notifHour = prefs.getInt("notif_hour", 9)
        val notifMin = prefs.getInt("notif_minute", 0)
        val notifEnabled = prefs.getBoolean("notif_enabled", false)
        val storedTimes = prefs.getStringSet("notif_times", null)?.toSet()
        val notificationTimes = storedTimes?.intersect(NotificationHelper.reminderTimes.toSet())
            ?: if (notifEnabled) {
                val legacyTarget = prefs.getInt("notif_hour", 9) * 60 + prefs.getInt("notif_minute", 0)
                val legacySlot = NotificationHelper.reminderTimes.minByOrNull { time ->
                    val parts = time.split(":")
                    kotlin.math.abs((parts[0].toInt() * 60 + parts[1].toInt()) - legacyTarget)
                } ?: "08:00"
                setOf(legacySlot)
            } else setOf("08:00", "12:30", "20:00")
        val supps = prefs.getStringSet("checked_supplements", null)?.toSet()
            ?: emptySet()
        val meditations = prefs.getInt("completed_meditations_count", 0)
        val studied = prefs.getStringSet("studied_materials", null)?.toSet()
            ?: emptySet()
        val commActions = prefs.getInt("user_community_actions", 0)

        return UserProfileState(
            sobrietyStartMillis = startMillis,
            dailySpendRub = spend,
            dailyPureEthanolMl = ethanol,
            currentEmotion = runCatching { EmotionalState.valueOf(emotionName) }.getOrDefault(EmotionalState.CALM),
            toneMode = runCatching { TherapyToneMode.valueOf(toneName) }.getOrDefault(TherapyToneMode.ADAPTIVE),
            elderlyLargeFont = largeFont,
            notificationHour = notifHour,
            notificationMinute = notifMin,
            notificationTimes = notificationTimes,
            dailyNotificationsEnabled = notifEnabled,
            checkedSupplementIds = supps,
            completedMeditationsCount = meditations,
            studiedMaterialIds = studied,
            userCommunityActionsCount = commActions
        )
    }

    private fun saveProfileToPrefs(state: UserProfileState) {
        prefs.edit()
            .putLong("sobriety_start_millis", state.sobrietyStartMillis)
            .putInt("daily_spend_rub", state.dailySpendRub)
            .putInt("daily_ethanol_ml", state.dailyPureEthanolMl)
            .putString("current_emotion", state.currentEmotion.name)
            .putString("tone_mode", state.toneMode.name)
            .putBoolean("elderly_large_font", state.elderlyLargeFont)
            .putInt("notif_hour", state.notificationHour)
            .putInt("notif_minute", state.notificationMinute)
            .putStringSet("notif_times", state.notificationTimes)
            .putBoolean("notif_enabled", state.dailyNotificationsEnabled)
            .putStringSet("checked_supplements", state.checkedSupplementIds)
            .putInt("completed_meditations_count", state.completedMeditationsCount)
            .putStringSet("studied_materials", state.studiedMaterialIds)
            .putInt("user_community_actions", state.userCommunityActionsCount)
            .apply()
    }

    private fun seedInitialDataIfNeeded() {
        // Never create sample testimonials or health measurements that could be mistaken for real data.
    }

    fun selectTab(tab: AppTab) {
        _selectedTab.value = tab
    }

    fun setEmergencyDialogVisible(visible: Boolean) {
        _showEmergencyDialog.value = visible
    }

    fun dismissCriticalAlertBanner() {
        _criticalAlertBanner.value = null
    }

    fun clearStatusToast() {
        _statusToast.value = null
    }

    fun toggleElderlyLargeFont() {
        val updated = _profile.value.copy(elderlyLargeFont = !_profile.value.elderlyLargeFont)
        _profile.value = updated
        saveProfileToPrefs(updated)
    }

    fun updateEmotionalState(emotion: EmotionalState) {
        val updated = _profile.value.copy(currentEmotion = emotion)
        _profile.value = updated
        saveProfileToPrefs(updated)
        refreshRelapseAnalytics()
    }

    fun updateTherapyToneMode(mode: TherapyToneMode) {
        val updated = _profile.value.copy(toneMode = mode)
        _profile.value = updated
        saveProfileToPrefs(updated)
        refreshRelapseAnalytics()
    }

    fun updateSobrietyDaysCount(daysAgo: Int, dailySpendRub: Int, dailyPureEthanolMl: Int = 0) {
        val newStart = System.currentTimeMillis() - daysAgo.coerceAtLeast(0).toLong() * 24L * 3600_000L
        val updated = _profile.value.copy(
            sobrietyStartMillis = newStart,
            dailySpendRub = dailySpendRub.coerceAtLeast(0),
            dailyPureEthanolMl = dailyPureEthanolMl.coerceAtLeast(0)
        )
        _profile.value = updated
        saveProfileToPrefs(updated)
        _statusToast.value = "Параметры трекера обновлены: $daysAgo дн. трезвости"
        refreshRelapseAnalytics()
    }

    fun toggleSupplementChecked(supplementId: String) {
        val current = _profile.value.checkedSupplementIds.toMutableSet()
        if (current.contains(supplementId)) {
            current.remove(supplementId)
        } else {
            current.add(supplementId)
        }
        val updated = _profile.value.copy(checkedSupplementIds = current)
        _profile.value = updated
        saveProfileToPrefs(updated)
    }

    fun toggleMotivationalBookmark(itemId: String) {
        viewModelScope.launch {
            val isBookmarked = bookmarks.value.any { it.itemId == itemId }
            if (isBookmarked) {
                dao.removeBookmark(itemId)
                _statusToast.value = "Удалено из избранного"
            } else {
                dao.addBookmark(MotivationalBookmarkEntity(itemId = itemId))
                _statusToast.value = "Сохранено в личную подборку мотивации"
            }
        }
    }

    fun updateDailyNotificationTimes(times: Set<String>, enabled: Boolean) {
        val selected = times.intersect(NotificationHelper.reminderTimes.toSet())
        val active = enabled && selected.isNotEmpty()
        val firstTime = selected.sorted().firstOrNull()?.split(":")
        val hour = firstTime?.getOrNull(0)?.toIntOrNull() ?: _profile.value.notificationHour
        val minute = firstTime?.getOrNull(1)?.toIntOrNull() ?: _profile.value.notificationMinute
        val updated = _profile.value.copy(
            notificationHour = hour,
            notificationMinute = minute,
            notificationTimes = selected,
            dailyNotificationsEnabled = active
        )
        _profile.value = updated
        saveProfileToPrefs(updated)
        if (active) {
            NotificationHelper.scheduleDailyMotivations(appContext, selected)
            _statusToast.value = "Поддерживающие напоминания: ${selected.sorted().joinToString(", ")}"
        } else {
            NotificationHelper.cancelAllDailyMotivations(appContext)
            _statusToast.value = if (enabled) "Выберите хотя бы одно время напоминания" else "Напоминания отключены"
        }
    }

    fun sendAdaptiveMotivationalNotificationNow() {
        val bundle = adaptedMotivation.value
        val sent = NotificationHelper.sendNotificationNow(
            context = appContext,
            title = "Послание дня (${_profile.value.soberDays} дн. трезвости): ${bundle.dailyMessage.title}",
            body = "${bundle.dailyMessage.content}\n\nМысль для поддержки: ${bundle.famousQuote.content}",
            isCritical = false
        )
        _statusToast.value = if (sent) {
            "Мотивационное уведомление отправлено в шторку Android!"
        } else {
            "Разрешите показ уведомлений для получения ежедневных сообщений"
        }
    }

    private fun triggerCriticalStateNotification(title: String, body: String) {
        _criticalAlertBanner.value = "$title: $body"
        NotificationHelper.sendNotificationNow(
            context = appContext,
            title = "⚠️ КРИТИЧЕСКОЕ ОПОВЕЩЕНИЕ: $title",
            body = body,
            isCritical = true
        )
    }

    fun copyPhotoToInternalVault(sourceUri: Uri): String? {
        return try {
            val photosDir = File(appContext.filesDir, "diary_photos").apply { mkdirs() }
            val destFile = File(photosDir, "diary_${System.currentTimeMillis()}.jpg")
            // Ограничение размера (аудит, этап 3): большие снимки замедляют дневник
            // и раздувают хранилище — уменьшаем до ≤1600 px по длинной стороне, JPEG 85.
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            appContext.contentResolver.openInputStream(sourceUri)?.use {
                android.graphics.BitmapFactory.decodeStream(it, null, bounds)
            }
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 1600 / 2 && bounds.outHeight / (sample * 2) >= 1600 / 2 &&
                maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600
            ) {
                sample *= 2
            }
            val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = appContext.contentResolver.openInputStream(sourceUri)?.use {
                android.graphics.BitmapFactory.decodeStream(it, null, opts)
            }
            if (bitmap != null) {
                java.io.FileOutputStream(destFile).use { out ->
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
                }
                bitmap.recycle()
            } else {
                // Не удалось декодировать — копируем как есть (лучше фото, чем ничего)
                appContext.contentResolver.openInputStream(sourceUri)?.use { input ->
                    java.io.FileOutputStream(destFile).use { output -> input.copyTo(output) }
                }
            }
            Uri.fromFile(destFile).toString()
        } catch (_: Exception) {
            sourceUri.toString()
        }
    }

    /** Удаляет файл фото записи дневника (вызывается вместе с удалением записи). */
    private fun deleteDiaryPhotoFile(photoUriString: String?) {
        if (photoUriString.isNullOrBlank()) return
        runCatching {
            val uri = Uri.parse(photoUriString)
            if (uri.scheme == "file") {
                val f = File(uri.path ?: return)
                // Удаляем только внутри собственного каталога фото — ничего чужого
                if (f.parentFile == File(appContext.filesDir, "diary_photos")) f.delete()
            }
        }
    }

    /**
     * Очистка осиротевших фото (аудит, этап 3): файлы без ссылки в дневнике
     * удаляются после первой загрузки записей.
     */
    private fun cleanupOrphanPhotos() {
        viewModelScope.launch {
            runCatching {
                val entries = dao.observeDiaryEntries().first()
                val referenced = entries.mapNotNull { it.photoUriString }.toSet()
                val photosDir = File(appContext.filesDir, "diary_photos")
                if (photosDir.isDirectory) {
                    photosDir.listFiles()?.forEach { file ->
                        if (Uri.fromFile(file).toString() !in referenced) {
                            file.delete()
                        }
                    }
                }
            }
        }
    }

    fun addWellnessDiaryEntry(
        emotion: EmotionalState,
        cravingLevel: Int,
        sleepHours: Float,
        symptomsPlain: String,
        commentPlain: String,
        photoUriString: String?,
        tookSupplements: Boolean,
        /** Вызывается с true только после фактического сохранения; форма очищается лишь тогда. */
        onSaved: (Boolean) -> Unit = {}
    ) {
        viewModelScope.launch {
            val result = runCatching {
                val internalPhotoUri = photoUriString?.let { Uri.parse(it) }?.let { copyPhotoToInternalVault(it) }
                val entry = WellnessDiaryEntity(
                    timestampMillis = System.currentTimeMillis(),
                    emotionalStateName = emotion.name,
                    cravingLevel = cravingLevel.coerceIn(0, 10),
                    sleepHours = sleepHours.coerceIn(0f, 16f),
                    encryptedSymptoms = CryptoVault.encrypt(symptomsPlain.trim()),
                    encryptedComment = CryptoVault.encrypt(commentPlain.trim()),
                    photoUriString = internalPhotoUri,
                    tookSupplements = tookSupplements
                )
                dao.insertDiaryEntry(entry)

                // Sync current emotion into profile so motivational messages adapt immediately
                val updatedProf = _profile.value.copy(currentEmotion = emotion)
                _profile.value = updatedProf
                saveProfileToPrefs(updatedProf)
            }
            result.fold(
                onSuccess = {
                    _statusToast.value = "Запись сохранена в офлайн-дневник. Оценка тяги — ваша заметка, не медицинский диагноз."
                    onSaved(true)
                    refreshRelapseAnalytics()
                },
                onFailure = { e ->
                    // Общий перехват: шифрование, запись фото, сбои БД — без молчаливой потери данных
                    // и без падения приложения (аудит, этап 0).
                    _statusToast.value = if (e is CryptoVault.EncryptionUnavailableException) {
                        "Не удалось зашифровать запись на устройстве. Данные не сохранены — перезапустите приложение и повторите."
                    } else {
                        "Не удалось сохранить запись дневника (${e.javaClass.simpleName}). Данные не потеряны — попробуйте ещё раз."
                    }
                    onSaved(false)
                }
            )
        }
    }

    fun deleteDiaryEntry(id: Long) {
        viewModelScope.launch {
            val photoUri = diaryEntries.value.firstOrNull { it.id == id }?.photoUriString
            val result = runCatching { dao.deleteDiaryEntry(id) }
            // Файл фото удаляется только после успешного удаления записи
            if (result.isSuccess) deleteDiaryPhotoFile(photoUri)
            result.fold(
                onSuccess = { _statusToast.value = "Запись удалена из дневника" },
                onFailure = { _statusToast.value = "Не удалось удалить запись (${it.javaClass.simpleName}). Попробуйте ещё раз." }
            )
        }
    }

    /**
     * Правка записи дневника (аудит, этап 2): тексты передаются уже
     * расшифрованными и шифруются заново; при ошибке шифрования запись
     * не перезаписывается.
     */
    fun updateDiaryEntry(
        entryId: Long,
        emotion: EmotionalState,
        cravingLevel: Int,
        sleepHours: Float,
        symptomsPlain: String,
        commentPlain: String,
        onSaved: (Boolean) -> Unit = {}
    ) {
        viewModelScope.launch {
            val result = runCatching {
                val existing = diaryEntries.value.firstOrNull { it.id == entryId }
                    ?: throw IllegalStateException("Запись не найдена")
                dao.updateDiaryEntry(
                    existing.copy(
                        emotionalStateName = emotion.name,
                        cravingLevel = cravingLevel.coerceIn(0, 10),
                        sleepHours = sleepHours.coerceIn(0f, 16f),
                        encryptedSymptoms = CryptoVault.encrypt(symptomsPlain.trim()),
                        encryptedComment = CryptoVault.encrypt(commentPlain.trim())
                    )
                )
            }
            result.fold(
                onSuccess = {
                    _statusToast.value = "Изменения сохранены и зашифрованы"
                    onSaved(true)
                },
                onFailure = {
                    _statusToast.value = if (it is CryptoVault.EncryptionUnavailableException) {
                        "Не удалось зашифровать запись — изменения не сохранены, исходная запись на месте."
                    } else {
                        "Не удалось изменить запись (${it.javaClass.simpleName}). Попробуйте ещё раз."
                    }
                    onSaved(false)
                }
            )
        }
    }

    fun addPhysiologicalReading(
        heartRateBpm: Int?,
        systolicBp: Int?,
        diastolicBp: Int?,
        sourceDevice: String,
        notePlain: String
    ) {
        // Защита в глубину: UI валидирует до вызова, но ViewModel не доверяет входу
        // и не подгоняет значения молча (аудит, этап 0).
        validateManualVitals(heartRateBpm, systolicBp, diastolicBp)?.let { error ->
            _statusToast.value = error
            return
        }
        viewModelScope.launch {
            val inserted = runCatching {
                val entity = PhysiologicalReadingEntity(
                    timestampMillis = System.currentTimeMillis(),
                    // null/отсутствующее значение хранится как 0 = «не измерено»
                    heartRateBpm = heartRateBpm ?: 0,
                    systolicBp = systolicBp ?: 0,
                    diastolicBp = diastolicBp ?: 0,
                    stressIndex = 0,
                    hrvRmssdMs = 0,
                    sourceDevice = sourceDevice,
                    isCriticalAlert = false,
                    encryptedNote = CryptoVault.encrypt(notePlain.trim())
                )
                dao.insertPhysiologicalReading(entity)
            }
            inserted.fold(
                onSuccess = {
                    _statusToast.value = if (systolicBp != null) {
                        "Замер сохранён. Расчёт медицинского риска, HRV и стресса по нему не выполняется."
                    } else {
                        "Замер сохранён (давление не измерялось). Расчёт риска и стресса по пульсу не выполняется."
                    }
                    refreshRelapseAnalytics()
                },
                onFailure = {
                    _statusToast.value = "Не удалось сохранить замер (${it.javaClass.simpleName}). Данные не сохранены — попробуйте ещё раз."
                }
            )
        }
    }

    fun saveCurrentBleReadingToVault() {
        val w = wearableState.value
        val bpm = w.currentHeartRateBpm
        if (bpm <= 0) {
            _statusToast.value = "Сначала подключите Bluetooth-датчик и дождитесь измерения пульса"
            return
        }
        viewModelScope.launch {
            try {
                dao.insertPhysiologicalReading(
                    PhysiologicalReadingEntity(
                        timestampMillis = System.currentTimeMillis(),
                        heartRateBpm = bpm.coerceIn(40, 220),
                        systolicBp = 0,
                        diastolicBp = 0,
                        stressIndex = 0,
                        hrvRmssdMs = w.currentHrvRmssdMs.coerceAtLeast(0),
                        sourceDevice = "${w.connectedDeviceName ?: "Bluetooth-датчик"} (пульс)",
                        isCriticalAlert = false,
                        encryptedNote = CryptoVault.encrypt("Замер с носимого датчика. Давление не измерялось; стресс-индекс не рассчитывается.")
                    )
                )
                _statusToast.value = "Пульс ${bpm} уд/мин сохранён в журнал здоровья (давление не измерялось)"
                refreshRelapseAnalytics()
            } catch (e: CryptoVault.EncryptionUnavailableException) {
                _statusToast.value = "Не удалось зашифровать замер на устройстве. Данные не сохранены."
            }
        }
    }

    fun refreshRelapseAnalytics(customQuery: String = "") {
        viewModelScope.launch {
            _isAnalyzingRisk.value = true
            val prof = _profile.value
            val report = analysisRepository.analyzeEmotionalStateAndRelapseRisk(
                soberDays = prof.soberDays,
                currentEmotion = prof.currentEmotion,
                diaryEntries = diaryEntries.value,
                vitalsReadings = vitalsReadings.value,
                toneMode = prof.toneMode,
                customUserQuery = customQuery
            )
            _relapseReport.value = report
            _isAnalyzingRisk.value = false
        }
    }

    fun recordMeditationOrPracticeCompleted(practiceName: String) {
        val nextCount = _profile.value.completedMeditationsCount + 1
        val updated = _profile.value.copy(completedMeditationsCount = nextCount)
        _profile.value = updated
        saveProfileToPrefs(updated)
        _statusToast.value = if (nextCount == 5) {
            "🏆 Достижение открыто: «Завершено 5 медитаций и практик»!"
        } else {
            "Засчитана практика «$practiceName» (Всего: $nextCount)"
        }
    }

    fun toggleMaterialStudied(materialId: String) {
        val current = _profile.value.studiedMaterialIds.toMutableSet()
        val added = if (current.contains(materialId)) {
            current.remove(materialId)
            false
        } else {
            current.add(materialId)
            true
        }
        val updated = _profile.value.copy(studiedMaterialIds = current)
        _profile.value = updated
        saveProfileToPrefs(updated)
        if (added) {
            _statusToast.value = if (current.size == 3) {
                "🏆 Достижение открыто: «Вооружен наукой (3 материала)»!"
            } else {
                "Материал отмечен изученным (${current.size} из ${ com.example.data.EducationAndAchievementsCatalog.educationalMaterials.size })"
            }
        }
    }

    fun addCommunitySupportPost(authorName: String, authorAge: Int, categoryTag: String, text: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            val inserted = runCatching {
                dao.insertCommunityPost(
                    CommunityPostEntity(
                        authorName = authorName.ifBlank { _profile.value.userName },
                        authorAge = authorAge.coerceIn(18, 105),
                        soberDays = _profile.value.soberDays,
                        categoryTag = categoryTag,
                        messageText = text.trim(),
                        // Честный старт: без фейковой поддержки от собственного имени
                        supportCount = 0,
                        isSupportedByMe = false
                    )
                )
            }
            inserted.fold(
                onSuccess = {
                    val nextComm = _profile.value.userCommunityActionsCount + 1
                    val updatedProf = _profile.value.copy(userCommunityActionsCount = nextComm)
                    _profile.value = updatedProf
                    saveProfileToPrefs(updatedProf)
                    _statusToast.value = "Запись добавлена в личную ленту и хранится только на этом устройстве."
                },
                onFailure = {
                    _statusToast.value = "Не удалось сохранить запись в ленту (${it.javaClass.simpleName}). Попробуйте ещё раз."
                }
            )
        }
    }

    fun toggleSupportCommunityPost(post: CommunityPostEntity) {
        viewModelScope.launch {
            val updated = if (post.isSupportedByMe) {
                post.copy(
                    supportCount = (post.supportCount - 1).coerceAtLeast(0),
                    isSupportedByMe = false
                )
            } else {
                val nextComm = _profile.value.userCommunityActionsCount + 1
                val updatedProf = _profile.value.copy(userCommunityActionsCount = nextComm)
                _profile.value = updatedProf
                saveProfileToPrefs(updatedProf)
                post.copy(
                    supportCount = post.supportCount + 1,
                    isSupportedByMe = true
                )
            }
            dao.updateCommunityPost(updated)
        }
    }

    override fun onCleared() {
        // BLE-ресурсы должны освобождаться вместе с ViewModel, иначе сканирование
        // и GATT-соединение переживают экран и жгут батарею (аудит 4.3).
        bleManager.stopScan()
        bleManager.disconnect()
        super.onCleared()
    }

    companion object {
        /**
         * Валидация ручного замера: единая для UI (мгновенная ошибка) и ViewModel.
         * null = ошибок нет, иначе текст ошибки для пользователя.
         * Частичные замеры разрешены: только пульс или только давление (тогда оба поля).
         */
        fun validateManualVitals(bpm: Int?, sys: Int?, dia: Int?): String? {
            val hasPulse = bpm != null
            val hasSys = sys != null
            val hasDia = dia != null
            if (!hasPulse && !hasSys && !hasDia) {
                return "Введите хотя бы одно значение: пульс или оба значения давления."
            }
            if (hasSys != hasDia) {
                return "Давление вводится парой: заполните и верхнее, и нижнее значение, либо оставьте оба пустыми."
            }
            if (hasPulse && bpm !in 40..220) {
                return "Пульс $bpm вне правдоподобного диапазона 40–220 уд/мин. Проверьте значение — приложение не подгоняет числа."
            }
            if (hasSys && sys !in 70..250) {
                return "Верхнее давление $sys вне диапазона 70–250 мм рт. ст. Проверьте значение."
            }
            if (hasDia && dia !in 40..150) {
                return "Нижнее давление $dia вне диапазона 40–150 мм рт. ст. Проверьте значение."
            }
            return null
        }

        fun provideFactory(context: Context): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val appContext = context.applicationContext
                    val db = SobrietyDatabase.getInstance(appContext)
                    return SobrietyViewModel(
                        appContext = appContext,
                        dao = db.sobrietyDao(),
                        analysisRepository = OfflineSampleRelapseAnalysisRepository()
                    ) as T
                }
            }
    }
}
