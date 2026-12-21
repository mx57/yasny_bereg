package com.example

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.fragment.app.FragmentActivity
import com.example.backup.BackupResult
import com.example.export.DoctorReportExporter
import com.example.safety.SafetyPlanData
import com.example.ui.AppTab
import com.example.ui.SobrietyViewModel
import com.example.ui.screens.DiaryAndCommunityScreen
import com.example.ui.screens.HealthAndDoctorExportScreen
import com.example.ui.screens.HomeAndTrackerScreen
import com.example.ui.screens.MethodsAndScienceScreen
import com.example.ui.screens.MotivationScreen
import com.example.ui.screens.SafetyPlanScreen
import com.example.ui.theme.YasnyBeregTheme

/**
 * FragmentActivity: BiometricPrompt из androidx работает только с FragmentActivity.
 */
class MainActivity : FragmentActivity() {

    /**
     * Показывает системный запрос биометрии/PIN. Если на устройстве вообще нет
     * блокировки экрана — возвращает управление через [onUnavailable], чтобы
     * приложение не запирало пользователя без возможности войти.
     */
    fun showAppLockPrompt(onSuccess: () -> Unit, onUnavailable: () -> Unit) {
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val canAuthenticate = BiometricManager.from(this).canAuthenticate(authenticators)
        if (canAuthenticate != BiometricManager.BIOMETRIC_SUCCESS) {
            onUnavailable()
            return
        }
        val executor = androidx.core.content.ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Ясный Берег заблокирован")
            .setSubtitle("Подтвердите, что это вы")
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Give CryptoVault access to the private files dir for its per-install
        // fallback key (used only when AndroidKeyStore is unavailable).
        com.example.security.CryptoVault.init(applicationContext)
        enableEdgeToEdge()
        setContent {
            YasnyBeregAppRoot()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YasnyBeregAppRoot() {
    val context = LocalContext.current
    val activity = context as? MainActivity
    val viewModel: SobrietyViewModel = viewModel(
        factory = SobrietyViewModel.provideFactory(context)
    )

    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val adaptedMotivation by viewModel.adaptedMotivation.collectAsStateWithLifecycle()
    val diaryEntries by viewModel.diaryEntries.collectAsStateWithLifecycle()
    val vitalsReadings by viewModel.vitalsReadings.collectAsStateWithLifecycle()
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val communityPosts by viewModel.communityPosts.collectAsStateWithLifecycle()
    val wearableState by viewModel.wearableState.collectAsStateWithLifecycle()
    val relapseReport by viewModel.relapseReport.collectAsStateWithLifecycle()
    val isAnalyzingRisk by viewModel.isAnalyzingRisk.collectAsStateWithLifecycle()
    val showEmergencyDialog by viewModel.showEmergencyDialog.collectAsStateWithLifecycle()
    val criticalAlertBanner by viewModel.criticalAlertBanner.collectAsStateWithLifecycle()
    val statusToast by viewModel.statusToast.collectAsStateWithLifecycle()
    val trustedContacts by viewModel.trustedContacts.collectAsStateWithLifecycle()
    val safetyPlan by viewModel.safetyPlan.collectAsStateWithLifecycle()
    val streakHistory by viewModel.streakHistory.collectAsStateWithLifecycle()
    val appLockEnabled by viewModel.appLockEnabled.collectAsStateWithLifecycle()

    // Замок приложения: запираем при уходе в фон, спрашиваем биометрию/PIN при возврате
    var isLocked by remember { mutableStateOf(true) }
    var lockNotice by remember { mutableStateOf<String?>(null) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(appLockEnabled) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                isLocked = true
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // План безопасности поверх табов (не отдельный таб — путь к нему с главного экрана)
    var showSafetyPlan by remember { mutableStateOf(false) }

    // Резервная копия: SAF-лаунчеры и диалог парольной фразы
    var backupPassphrase by remember { mutableStateOf("") }
    var backupMode by remember { mutableStateOf<String?>(null) } // "create" | "restore"
    var pendingRestoreContent by remember { mutableStateOf<String?>(null) }
    val createBackupLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val content = when (val result = viewModel.buildBackupContent(backupPassphrase)) {
            is BackupResult.Error -> {
                lockNotice = result.message
                null
            }
            is BackupResult.Success -> result.content
        }
        if (uri != null && content != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                }
            }.fold(
                onSuccess = { lockNotice = "Резервная копия сохранена в выбранный файл" },
                onFailure = { lockNotice = "Не удалось записать файл копии — попробуйте другое место" }
            )
        }
        backupPassphrase = ""
        backupMode = null
    }
    val openBackupLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.fold(
                onSuccess = { text ->
                    if (text.isNullOrBlank()) {
                        lockNotice = "Выбранный файл пуст"
                    } else {
                        pendingRestoreContent = text
                    }
                },
                onFailure = { lockNotice = "Не удалось прочитать выбранный файл" }
            )
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusToast) {
        val msg = statusToast
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusToast()
        }
    }

    LaunchedEffect(lockNotice) {
        val msg = lockNotice
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            lockNotice = null
        }
    }

    // Онбординг: первый запуск — дата последнего употребления + приватность
    if (!viewModel.onboardingCompleted) {
        var daysAgoInput by remember { mutableStateOf("0") }
        AlertDialog(
            onDismissRequest = { /* нельзя пропустить: счётчику нужна дата */ },
            title = { Text("Добро пожаловать в Ясный Берег") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Приложение полностью работает офлайн: дневник и замеры хранятся " +
                            "только на этом устройстве, зашифрованные AES-256, и никуда " +
                            "не отправляются. Это помощник, а не медицинское изделие и не замена специалиста."
                    )
                    Text("Когда был ваш последний день употребления?", style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(
                        value = daysAgoInput,
                        onValueChange = { daysAgoInput = it.filter { ch -> ch.isDigit() }.take(4) },
                        label = { Text("Сколько полных дней назад") },
                        supportingText = { Text("0 — сегодня, 3 — три дня назад") },
                        singleLine = true,
                        modifier = Modifier.testTag("onboarding_days_ago")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val daysAgo = (daysAgoInput.toIntOrNull() ?: 0).coerceIn(0, 3650)
                        viewModel.completeOnboarding(System.currentTimeMillis() - daysAgo * 86_400_000L)
                    },
                    modifier = Modifier.testTag("onboarding_start_button")
                ) { Text("Начать путь") }
            }
        )
    }

    // Замок: если включён и заперт — экран блокировки вместо содержимого
    if (appLockEnabled && isLocked && viewModel.onboardingCompleted) {
        Scaffold(
            contentWindowInsets = androidx.compose.foundation.layout.WindowInsets.safeDrawing
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(8.dp)
                )
                Text("Приложение заблокировано", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Дневник зашифрован и скрыт, пока вы не подтвердите, что это вы",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = {
                        activity?.showAppLockPrompt(
                            onSuccess = { isLocked = false },
                            onUnavailable = {
                                isLocked = false
                                lockNotice = "На устройстве не настроена блокировка экрана — замок временно не работает"
                            }
                        ) ?: run { isLocked = false }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .testTag("unlock_button")
                ) { Text("Разблокировать") }
            }
        }
        return
    }

    // Восстановление из копии: ввод парольной фразы для выбранного файла
    if (pendingRestoreContent != null) {
        AlertDialog(
            onDismissRequest = { pendingRestoreContent = null; backupPassphrase = "" },
            title = { Text("Восстановление из копии") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Введите парольную фразу, которой была зашифрована копия. Записи добавятся к текущим, профиль будет заменён.")
                    OutlinedTextField(
                        value = backupPassphrase,
                        onValueChange = { backupPassphrase = it },
                        label = { Text("Парольная фраза копии") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val content = pendingRestoreContent
                        val pass = backupPassphrase
                        if (content != null && pass.isNotBlank()) {
                            viewModel.restoreFromBackup(content, pass)
                        }
                        pendingRestoreContent = null
                        backupPassphrase = ""
                    }
                ) { Text("Восстановить") }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestoreContent = null; backupPassphrase = "" }) { Text("Отмена") }
            }
        )
    }

    // Создание копии: ввод парольной фразы, затем выбор места
    if (backupMode == "create") {
        AlertDialog(
            onDismissRequest = { backupMode = null; backupPassphrase = "" },
            title = { Text("Зашифрованная резервная копия") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Копия шифруется парольной фразой и переносима между устройствами. Без фразы копию не прочитать — сохраните её надёжно: в приложении её восстановить нельзя.")
                    OutlinedTextField(
                        value = backupPassphrase,
                        onValueChange = { backupPassphrase = it },
                        label = { Text("Парольная фраза (минимум 8 символов)") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { createBackupLauncher.launch("yasny-bereg-backup.ybbak") },
                    enabled = backupPassphrase.length >= 8
                ) { Text("Выбрать файл") }
            },
            dismissButton = {
                TextButton(onClick = { backupMode = null; backupPassphrase = "" }) { Text("Отмена") }
            }
        )
    }

    YasnyBeregTheme(elderlyLargeFont = profile.elderlyLargeFont) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = "Ясный Берег",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Трезвость: ${profile.soberDays} дн. • ${profile.toneMode.titleRu}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    },
                    actions = {
                        FilterChip(
                            selected = profile.elderlyLargeFont,
                            onClick = { viewModel.toggleElderlyLargeFont() },
                            label = {
                                Text(
                                    text = if (profile.elderlyLargeFont) "Крупно ✓" else "Крупно",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.FormatSize,
                                    contentDescription = "Крупный шрифт для пожилых"
                                )
                            },
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .testTag("elderly_font_toggle_chip")
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            },
            bottomBar = {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    AppTab.entries.forEach { tab ->
                        val icon = when (tab) {
                            AppTab.HOME -> Icons.Default.Home
                            AppTab.MOTIVATION -> Icons.Default.Star
                            AppTab.METHODS -> Icons.Default.Psychology
                            AppTab.DIARY -> Icons.Default.MenuBook
                            AppTab.HEALTH -> Icons.Default.Favorite
                        }
                        NavigationBarItem(
                            selected = selectedTab == tab,
                            onClick = { viewModel.selectTab(tab) },
                            icon = { Icon(imageVector = icon, contentDescription = tab.titleRu) },
                            label = { Text(text = tab.titleRu) },
                            modifier = Modifier.testTag("bottom_nav_${tab.name}")
                        )
                    }
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                // Critical Physiological or Craving State Alert Banner
                AnimatedVisibility(visible = !criticalAlertBanner.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .testTag("critical_alert_banner"),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = criticalAlertBanner.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { viewModel.dismissCriticalAlertBanner() }) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Закрыть"
                                )
                            }
                        }
                    }
                }

                when {
                    showSafetyPlan -> SafetyPlanScreen(
                        initialPlan = safetyPlan,
                        onSavePlan = { plan -> viewModel.saveSafetyPlan(plan) },
                        onPrintPlan = { plan: SafetyPlanData ->
                            val html = DoctorReportExporter.buildSafetyPlanHtml(
                                patientNameOrAlias = profile.userName,
                                blocksInOrder = com.example.safety.SafetyPlanData.ORDERED_KEYS.map { key ->
                                    (com.example.safety.SafetyPlanData.BLOCK_TITLES[key] ?: key) to (plan.blocks[key] ?: "")
                                }
                            )
                            DoctorReportExporter.printOrSavePdfReport(context, html)
                        },
                        onBackToHome = {
                            showSafetyPlan = false
                            viewModel.selectTab(AppTab.HOME)
                        }
                    )

                    selectedTab == AppTab.HOME -> HomeAndTrackerScreen(
                        profile = profile,
                        diaryEntriesCount = diaryEntries.size,
                        adaptedMotivation = adaptedMotivation,
                        relapseReport = relapseReport,
                        isAnalyzingRisk = isAnalyzingRisk,
                        trustedContacts = trustedContacts,
                        streakHistory = streakHistory,
                        bestStreakDays = viewModel.bestStreakDays,
                        appLockEnabled = appLockEnabled,
                        onSelectEmotion = { viewModel.updateEmotionalState(it) },
                        onSelectToneMode = { viewModel.updateTherapyToneMode(it) },
                        onUpdateTrackerParams = { days, spend, ethanol ->
                            viewModel.updateSobrietyDaysCount(days, spend, ethanol)
                        },
                        onOpenEmergencyHelp = { viewModel.setEmergencyDialogVisible(true) },
                        onNavigateToTab = { viewModel.selectTab(it) },
                        onSendInstantMotivationNotification = {
                            viewModel.sendAdaptiveMotivationalNotificationNow()
                        },
                        onRunDeepAnalysis = { query ->
                            viewModel.refreshRelapseAnalytics(query)
                        },
                        onAddTrustedContact = { viewModel.addTrustedContact(it) },
                        onRemoveTrustedContact = { viewModel.removeTrustedContact(it) },
                        onRegisterRelapse = { viewModel.registerRelapse(it) },
                        onOpenSafetyPlan = { showSafetyPlan = true },
                        onToggleAppLock = { enabled ->
                            if (enabled) {
                                // Проверяем до включения, что разблокировка вообще возможна
                                activity?.showAppLockPrompt(
                                    onSuccess = { viewModel.setAppLockEnabled(true) },
                                    onUnavailable = { lockNotice = "Сначала установите блокировку экрана в настройках устройства" }
                                ) ?: run { lockNotice = "Замок недоступен на этом устройстве" }
                            } else {
                                viewModel.setAppLockEnabled(false)
                            }
                        },
                        onBackupRequest = {
                            // закрыть модалку настроек — она внутри HomeScreen, повторный
                            // вызов не нужен: пользователь закрывает её сам
                            backupMode = "create"
                        },
                        onRestoreRequest = {
                            openBackupLauncher.launch(arrayOf("application/octet-stream"))
                        }
                    )

                    selectedTab == AppTab.MOTIVATION -> MotivationScreen(
                        profile = profile,
                        adaptedMotivation = adaptedMotivation,
                        bookmarks = bookmarks,
                        onToggleBookmark = { viewModel.toggleMotivationalBookmark(it) },
                        onUpdateNotificationSchedule = { times, enabled ->
                            viewModel.updateDailyNotificationTimes(times, enabled)
                        },
                        onSendNotificationNow = {
                            viewModel.sendAdaptiveMotivationalNotificationNow()
                        },
                        onBackToHome = { viewModel.selectTab(AppTab.HOME) }
                    )

                    selectedTab == AppTab.METHODS -> MethodsAndScienceScreen(
                        profile = profile,
                        onToggleSupplement = { viewModel.toggleSupplementChecked(it) },
                        onRecordMeditationCompleted = { viewModel.recordMeditationOrPracticeCompleted(it) },
                        onToggleMaterialStudied = { viewModel.toggleMaterialStudied(it) },
                        onBackToHome = { viewModel.selectTab(AppTab.HOME) }
                    )

                    selectedTab == AppTab.DIARY -> DiaryAndCommunityScreen(
                        profile = profile,
                        diaryEntries = diaryEntries,
                        communityPosts = communityPosts,
                        onAddDiaryEntry = { emo, craving, sleep, symp, comm, photo, supps, onSaved ->
                            viewModel.addWellnessDiaryEntry(
                                emo, craving, sleep, symp, comm, photo, supps, onSaved
                            )
                        },
                        onUpdateDiaryEntry = { id, emo, craving, sleep, symp, comm ->
                            viewModel.updateDiaryEntry(id, emo, craving, sleep, symp, comm)
                        },
                        onDeleteDiaryEntry = { viewModel.deleteDiaryEntry(it) },
                        onAddCommunityPost = { name, age, tag, msg ->
                            viewModel.addCommunitySupportPost(name, age, tag, msg)
                        },
                        onToggleSupportPost = { viewModel.toggleSupportCommunityPost(it) },
                        onBackToHome = { viewModel.selectTab(AppTab.HOME) }
                    )

                    selectedTab == AppTab.HEALTH -> HealthAndDoctorExportScreen(
                        profile = profile,
                        wearableState = wearableState,
                        vitalsReadings = vitalsReadings,
                        diaryEntries = diaryEntries,
                        onStartBleScan = { viewModel.bleManager.startScan() },
                        onStopBleScan = { viewModel.bleManager.stopScan() },
                        onConnectBleDevice = { viewModel.bleManager.connectToDevice(it) },
                        onSaveBleReading = { viewModel.saveCurrentBleReadingToVault() },
                        onAddManualVitals = { bpm, sys, dia, src, note ->
                            viewModel.addPhysiologicalReading(bpm, sys, dia, src, note)
                        },
                        onBackToHome = { viewModel.selectTab(AppTab.HOME) }
                    )
                }
            }
        }

        // Support and urgent-symptom guidance
        if (showEmergencyDialog) {
            AlertDialog(
                onDismissRequest = { viewModel.setEmergencyDialogVisible(false) },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Поддержка сейчас")
                    }
                },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Если после прекращения алкоголя возникли судороги, галлюцинации, спутанность сознания или тяжёлое ухудшение — вызовите местную экстренную помощь сейчас. Не оставайтесь в одиночестве и не садитесь за руль.",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Если опасных симптомов нет, но появилась тяга или тревога: перейдите в безопасное место, свяжитесь с надёжным человеком и выберите один посильный следующий шаг.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = "Важно:",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    text = "Приложение не определяет медицинскую срочность. Если вы не уверены, нужна ли помощь, позвоните медицинскому специалисту или в местную экстренную службу.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Button(
                            onClick = {
                                viewModel.setEmergencyDialogVisible(false)
                                viewModel.selectTab(AppTab.METHODS)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary
                            )
                        ) {
                            Text("Открыть безопасные практики")
                        }
                        OutlinedButton(
                            onClick = {
                                viewModel.setEmergencyDialogVisible(false)
                                viewModel.selectTab(AppTab.MOTIVATION)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                        ) {
                            Text("Открыть послания поддержки")
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { viewModel.setEmergencyDialogVisible(false) }) {
                        Text("Закрыть")
                    }
                }
            )
        }
    }
}
