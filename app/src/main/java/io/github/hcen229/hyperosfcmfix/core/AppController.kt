package io.github.hcen229.hyperosfcmfix.core

import android.content.Context
import io.github.hcen229.hyperosfcmfix.BuildConfig
import io.github.hcen229.hyperosfcmfix.FcmFixApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

enum class ThemeMode(val storage: String, val label: String) {
    SYSTEM("system", "跟随系统"),
    LIGHT("light", "浅色"),
    DARK("dark", "深色"),
}

data class UiState(
    val connecting: Boolean = true,
    val busy: Boolean = false,
    val mode: BackendMode = BackendMode.AUTO,
    val activeBackend: BackendKind? = null,
    val status: BackendStatus? = null,
    val connectionError: String? = null,
    val connectionCode: String? = null,
    val rootSuAvailable: Boolean = false,
    val shizukuInstalled: Boolean = false,
    val shizukuRunning: Boolean = false,
    val shizukuPermission: Boolean = false,
    val apps: List<InstalledFcmApp>? = null,
    val loadingApps: Boolean = false,
    val users: List<AndroidUserSelection> = emptyList(),
    val logs: List<LogEntry> = emptyList(),
    val logsLoading: Boolean = false,
    val updateChannel: UpdateChannel = UpdateChannel.STABLE,
    val silentUpdateCheck: Boolean = true,
    val ignoredUpdateTag: String? = null,
    val updateInfo: UpdateInfo? = null,
    val updateChecking: Boolean = false,
    val pendingUpdateRelease: GithubRelease? = null,
    val monetEnabled: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val autoExitInBackground: Boolean = true,
)

class AppController(private val app: FcmFixApplication) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = app.getSharedPreferences(NotificationTokens.PREFS, Context.MODE_PRIVATE)
    val notifyToken: String = NotificationTokens.getOrCreate(app)

    private val _state = MutableStateFlow(
        UiState(
            mode = BackendMode.entries.firstOrNull { it.storage == prefs.getString(KEY_BACKEND_MODE, null) }
                ?: BackendMode.AUTO,
            updateChannel = UpdateChannel.entries.firstOrNull {
                it.storage == prefs.getString(KEY_UPDATE_CHANNEL, null)
            } ?: UpdateChannel.STABLE,
            silentUpdateCheck = prefs.getBoolean(KEY_SILENT_UPDATE_CHECK, true),
            ignoredUpdateTag = prefs.getString(KEY_IGNORED_UPDATE_TAG, null),
            monetEnabled = prefs.getBoolean(KEY_MONET_ENABLED, false),
            themeMode = ThemeMode.entries.firstOrNull {
                it.storage == prefs.getString(KEY_THEME_MODE, null)
            } ?: ThemeMode.SYSTEM,
            autoExitInBackground = prefs.getBoolean(KEY_AUTO_EXIT_BG, true),
        ),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 16)

    private val rootBackend = RootBackend(app) { notifyToken }
    private val shizukuBackend = ShizukuBackend(app) { notifyToken }
    private val connectMutex = Mutex()
    private val interactiveStarted = AtomicBoolean(false)
    private val backgroundStarted = AtomicBoolean(false)
    private var activeBackend: PrivilegedBackend? = null
    private var lastAttemptedKind: BackendKind? = null
    private var lastCachedConfig: GuardConfig? = null
    @Volatile var suppressNextAutoExit: Boolean = false

    init {
        SystemNotifier.ensureChannel(app)
    }

    fun startInteractive() {
        if (!interactiveStarted.compareAndSet(false, true)) return
        scope.launch {
            refreshPlatform()
            connectCurrent(snapshot = null, applySnapshot = false)
            val st = _state.value
            if (st.updateChannel != UpdateChannel.OFF && st.silentUpdateCheck) {
                checkForUpdates(silent = true)
            }
        }
    }

    fun startBackground() {
        if (!backgroundStarted.compareAndSet(false, true)) return
        scope.launch {
            refreshPlatform()
            if (_state.value.mode == BackendMode.SHIZUKU) return@launch
            connectCurrent(snapshot = null, applySnapshot = false)
        }
    }

    private fun snack(message: String) {
        messages.tryEmit(message)
    }

    private suspend fun refreshPlatform() {
        val shizukuInstalled = runCatching {
            app.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0)
            true
        }.getOrDefault(false)
        _state.update {
            it.copy(
                shizukuInstalled = shizukuInstalled,
                shizukuRunning = shizukuBackend.binderAlive(),
                shizukuPermission = shizukuBackend.permissionGranted(),
            )
        }
    }

    fun refreshPlatformPublic() {
        scope.launch { refreshPlatform() }
    }

    fun requestShizukuPermission() {
        refreshPlatformPublic()
        if (!_state.value.shizukuRunning) {
            suppressNextAutoExit = true
            shizukuBackend.openManager()
            snack("请先启动 Shizuku，再返回授权")
            return
        }
        suppressNextAutoExit = true
        shizukuBackend.requestPermission()
        snack("请在 Shizuku 弹窗中允许本应用")
    }

    fun openShizukuManager() {
        suppressNextAutoExit = true
        shizukuBackend.openManager()
    }

    fun markExternalNavigation() {
        suppressNextAutoExit = true
    }

    suspend fun onShizukuPermissionResult(granted: Boolean) {
        refreshPlatform()
        snack(if (granted) "已获得 Shizuku 权限" else "Shizuku 权限未授予")
        if (granted && _state.value.mode != BackendMode.ROOT) reconnect()
    }

    fun reconnect() {
        scope.launch {
            if (_state.value.connecting || _state.value.busy) return@launch
            refreshPlatform()
            connectCurrent(
                snapshot = _state.value.status?.config ?: cachedConfig(),
                applySnapshot = lastAttemptedKind != null,
            )
        }
    }

    private suspend fun connectCurrent(snapshot: GuardConfig?, applySnapshot: Boolean) {
        connectMutex.withLock {
            _state.update { it.copy(connecting = true, connectionError = null, connectionCode = null) }
            val mode = _state.value.mode
            val errors = mutableListOf<BackendFailure>()
            try {
                if (mode == BackendMode.AUTO || mode == BackendMode.ROOT) {
                    try {
                        connectWith(
                            rootBackend,
                            snapshot,
                            applySnapshot && lastAttemptedKind != null && lastAttemptedKind != BackendKind.ROOT,
                        )
                        return@withLock
                    } catch (failure: BackendFailure) {
                        errors += failure
                        if (mode == BackendMode.ROOT) throw failure
                    }
                }
                if (mode == BackendMode.AUTO || mode == BackendMode.SHIZUKU) {
                    if (_state.value.shizukuRunning && _state.value.shizukuPermission) {
                        connectWith(
                            shizukuBackend,
                            snapshot,
                            applySnapshot && lastAttemptedKind != null && lastAttemptedKind != BackendKind.SHIZUKU,
                        )
                        return@withLock
                    }
                    val shizukuError = when {
                        !_state.value.shizukuInstalled ->
                            BackendFailure("shizuku_unavailable", "未安装 Shizuku")
                        !_state.value.shizukuRunning ->
                            BackendFailure("shizuku_unavailable", "Shizuku 未运行")
                        else ->
                            BackendFailure("shizuku_permission_required", "尚未授予本应用 Shizuku 权限")
                    }
                    errors += shizukuError
                    if (mode == BackendMode.SHIZUKU) throw shizukuError
                }
                val primary = errors.firstOrNull() ?: BackendFailure("backend_unavailable", "没有可用的后端")
                val detail = if (errors.size > 1) {
                    errors.joinToString("\n") { "${it.message}" }
                } else {
                    primary.message
                }
                throw BackendFailure(primary.code, detail)
            } catch (failure: BackendFailure) {
                activeBackend = null
                _state.update {
                    it.copy(
                        connecting = false,
                        busy = false,
                        activeBackend = null,
                        connectionError = failure.message,
                        connectionCode = failure.code,
                    )
                }
            } catch (error: Exception) {
                activeBackend = null
                _state.update {
                    it.copy(
                        connecting = false,
                        busy = false,
                        activeBackend = null,
                        connectionError = error.message ?: error.javaClass.simpleName,
                        connectionCode = "unexpected",
                    )
                }
            }
        }
    }

    private suspend fun connectWith(
        backend: PrivilegedBackend,
        snapshot: GuardConfig?,
        applySnapshot: Boolean,
    ) {
        var backendStatus = backend.ensureConnected()
        runCatching { backend.setEventToken(notifyToken) }
        if (snapshot != null && applySnapshot) {
            backendStatus = backend.replaceConfig(snapshot, backendStatus.generation, apply = true)
        }
        activeBackend = backend
        lastAttemptedKind = backend.kind
        cacheConfig(backendStatus.config)
        _state.update {
            it.copy(
                connecting = false,
                busy = false,
                activeBackend = backend.kind,
                rootSuAvailable = it.rootSuAvailable || backend.kind == BackendKind.ROOT,
                status = backendStatus,
                connectionError = null,
                connectionCode = null,
            )
        }
        refreshUsersInternal()
        refreshLogsInternal()
    }

    fun selectMode(mode: BackendMode) {
        if (_state.value.connecting || _state.value.busy) return
        if (mode == _state.value.mode && activeBackend != null) {
            snack("当前已是 ${mode.label}")
            return
        }
        scope.launch {
            connectMutex.withLock {
                _state.update { it.copy(connecting = true, busy = true, connectionError = null, connectionCode = null) }
                refreshPlatform()
                val oldBackend = activeBackend
                val snapshot = _state.value.status?.config ?: cachedConfig()
                if (oldBackend != null) {
                    runCatching { oldBackend.shutdown(cleanup = false) }
                    activeBackend = null
                }
                prefs.edit().putString(KEY_BACKEND_MODE, mode.storage).apply()
                _state.update { it.copy(mode = mode, activeBackend = null) }
                val previousKind = oldBackend?.kind ?: lastAttemptedKind
                // connectCurrent performs its own handoff snapshot based on lastAttemptedKind.
                lastAttemptedKind = previousKind
                connectWithModeLocked(mode, snapshot)
            }
        }
    }

    private suspend fun connectWithModeLocked(mode: BackendMode, snapshot: GuardConfig?) {
        // Reuse the same selection logic as connectCurrent, but this is already under connectMutex.
        val previousKind = lastAttemptedKind
        activeBackend = null
        val errors = mutableListOf<BackendFailure>()
        try {
            if (mode == BackendMode.AUTO || mode == BackendMode.ROOT) {
                try {
                    connectWith(rootBackend, snapshot, previousKind != null && previousKind != BackendKind.ROOT)
                    return
                } catch (failure: BackendFailure) {
                    errors += failure
                    if (mode == BackendMode.ROOT) throw failure
                }
            }
            if (mode == BackendMode.AUTO || mode == BackendMode.SHIZUKU) {
                if (_state.value.shizukuRunning && _state.value.shizukuPermission) {
                    connectWith(shizukuBackend, snapshot, previousKind != null && previousKind != BackendKind.SHIZUKU)
                    return
                }
                val failure = when {
                    !_state.value.shizukuInstalled -> BackendFailure("shizuku_unavailable", "未安装 Shizuku")
                    !_state.value.shizukuRunning -> BackendFailure("shizuku_unavailable", "Shizuku 未运行")
                    else -> BackendFailure("shizuku_permission_required", "尚未授予本应用 Shizuku 权限")
                }
                errors += failure
                throw failure
            }
        } catch (failure: BackendFailure) {
            activeBackend = null
            _state.update {
                it.copy(
                    connecting = false,
                    busy = false,
                    activeBackend = null,
                    connectionError = failure.message,
                    connectionCode = failure.code,
                )
            }
        } catch (error: Exception) {
            activeBackend = null
            _state.update {
                it.copy(
                    connecting = false,
                    busy = false,
                    activeBackend = null,
                    connectionError = error.message ?: error.javaClass.simpleName,
                    connectionCode = "unexpected",
                )
            }
        }
    }

    fun refreshStatus() {
        if (_state.value.connecting || _state.value.busy) return
        val backend = activeBackend ?: return
        scope.launch {
            try {
                val status = backend.status()
                cacheConfig(status.config)
                _state.update { it.copy(status = status, activeBackend = backend.kind) }
            } catch (error: Exception) {
                activeBackend = null
                _state.update {
                    it.copy(
                        activeBackend = null,
                        connectionError = error.message ?: "与 ${backend.kind.label} 后端的连接已断开",
                        connectionCode = (error as? BackendFailure)?.code ?: "backend_disconnected",
                    )
                }
            }
        }
    }

    private fun mutateConfig(
        successMessage: String? = null,
        transform: (GuardConfig) -> GuardConfig,
    ) {
        if (_state.value.busy || _state.value.connecting) return
        val backend = activeBackend
        val current = _state.value.status
        if (backend == null || current == null) {
            snack("后端未连接，无法修改配置")
            return
        }
        scope.launch {
            _state.update { it.copy(busy = true) }
            try {
                val nextConfig = transform(current.config)
                var result = backend.replaceConfig(nextConfig, current.generation, apply = true)
                cacheConfig(result.config)
                _state.update {
                    it.copy(
                        busy = false,
                        status = result,
                        activeBackend = backend.kind,
                        connectionError = null,
                        connectionCode = null,
                    )
                }
                if (successMessage != null) snack(successMessage)
                refreshUsersInternal()
                refreshLogsInternal()
            } catch (failure: BackendFailure) {
                _state.update { it.copy(busy = false) }
                if (failure.code == "generation_conflict") {
                    snack("配置已在其他位置更新，已刷新最新状态")
                    refreshStatus()
                } else if (failure.code in CONNECTION_ERROR_CODES) {
                    activeBackend = null
                    _state.update {
                        it.copy(
                            activeBackend = null,
                            connectionError = failure.message,
                            connectionCode = failure.code,
                        )
                    }
                } else {
                    snack(failure.message)
                }
            } catch (error: Exception) {
                _state.update { it.copy(busy = false) }
                snack(error.message ?: "配置提交失败")
            }
        }
    }

    fun applyNow() {
        if (_state.value.busy || _state.value.connecting) return
        val backend = activeBackend
        if (backend == null) {
            snack("后端未连接")
            return
        }
        scope.launch {
            _state.update { it.copy(busy = true) }
            try {
                val result = backend.applyNow()
                cacheConfig(result.config)
                _state.update { it.copy(busy = false, status = result) }
                snack(if (result.lastOk == true) "保护策略已重新应用" else "已执行，部分操作失败，请查看诊断")
                refreshLogsInternal()
            } catch (failure: BackendFailure) {
                _state.update { it.copy(busy = false) }
                snack(failure.message)
            } catch (error: Exception) {
                _state.update { it.copy(busy = false) }
                snack(error.message ?: "执行失败")
            }
        }
    }

    fun setProtectionEnabled(enabled: Boolean) {
        mutateConfig(
            successMessage = if (enabled) "保护已启用" else "保护已停用，受管策略已清理",
        ) { config -> config.copy(enabled = enabled) }
    }

    fun setPollInterval(seconds: Long) {
        mutateConfig { it.copy(pollIntervalSecs = seconds.coerceIn(30, 120)) }
    }

    fun setEnforcementInterval(minutes: Long) {
        mutateConfig { it.copy(intervalMinutes = if (minutes == 0L) 0L else minutes.coerceAtLeast(15L)) }
    }

    fun setReconnectEnabled(enabled: Boolean) {
        mutateConfig { it.copy(fcmReconnectEnabled = enabled) }
    }

    fun setNighttimeEnabled(enabled: Boolean) {
        mutateConfig { it.copy(nighttimeProtectionEnabled = enabled) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        mutateConfig { it.copy(notificationsEnabled = enabled) }
    }

    fun setUpdateChannel(channel: UpdateChannel) {
        prefs.edit().putString(KEY_UPDATE_CHANNEL, channel.storage).apply()
        _state.update { it.copy(updateChannel = channel, updateInfo = null, pendingUpdateRelease = null) }
        if (channel != UpdateChannel.OFF) checkForUpdates(silent = false)
    }

    fun setSilentUpdateCheck(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SILENT_UPDATE_CHECK, enabled).apply()
        _state.update { it.copy(silentUpdateCheck = enabled) }
    }

    fun openUpdateSheet(release: GithubRelease) {
        _state.update { it.copy(pendingUpdateRelease = release) }
    }

    fun dismissUpdateSheet() {
        _state.update { it.copy(pendingUpdateRelease = null) }
    }

    fun ignoreUpdateVersion(tagName: String) {
        prefs.edit().putString(KEY_IGNORED_UPDATE_TAG, tagName).apply()
        _state.update { it.copy(ignoredUpdateTag = tagName, pendingUpdateRelease = null) }
        snack("已忽略 $tagName")
    }

    fun setMonetEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MONET_ENABLED, enabled).apply()
        _state.update { it.copy(monetEnabled = enabled) }
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.storage).apply()
        _state.update { it.copy(themeMode = mode) }
    }

    fun setAutoExitInBackground(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_EXIT_BG, enabled).apply()
        _state.update { it.copy(autoExitInBackground = enabled) }
    }

    fun checkForUpdates(silent: Boolean = false) {
        if (_state.value.updateChecking) return
        val channel = _state.value.updateChannel
        if (channel == UpdateChannel.OFF) {
            if (!silent) snack("更新通道已关闭")
            return
        }
        scope.launch {
            _state.update { it.copy(updateChecking = true) }
            val info = UpdateChecker.check(channel, BuildConfig.VERSION_NAME)
            val shouldPopSheet = info.newer &&
                info.release != null &&
                (!silent || info.release.tagName != _state.value.ignoredUpdateTag)
            _state.update {
                it.copy(
                    updateChecking = false,
                    updateInfo = info,
                    pendingUpdateRelease = if (shouldPopSheet) info.release else it.pendingUpdateRelease,
                )
            }
            if (!silent && !shouldPopSheet) snack(info.message)
        }
    }

    fun updatePolicy(policy: AppPolicy, initializeDefaults: Boolean = false) {
        val transformed = policy.copy(packageName = policy.packageName)
        mutateConfig { config ->
            val existing = config.apps[transformed.packageName]
            val next = if (initializeDefaults && existing == null && transformed.appEnabled) {
                transformed.withAppEnabled(true, initializeDefaults = true)
            } else {
                transformed
            }
            config.withPolicy(next)
        }
    }

    fun setAppEnabled(packageName: String, enabled: Boolean) {
        mutateConfig { config ->
            val existing = config.apps[packageName]
            val base = existing ?: AppPolicy.defaultFor(packageName)
            config.withPolicy(base.withAppEnabled(enabled, initializeDefaults = existing == null))
        }
    }

    fun setUserEnabled(userId: Int, enabled: Boolean) {
        val discovered = _state.value.users
        mutateConfig { config ->
            val currentEnabled = config.androidUsers.associate { it.userId to it.enabled }
            val merged = discovered.map { user ->
                val isEnabled = if (user.userId == userId) enabled else currentEnabled[user.userId] ?: user.enabled
                user.copy(enabled = isEnabled)
            }
            config.copy(androidUsers = merged)
        }
    }

    fun loadApps() {
        if (_state.value.loadingApps) return
        scope.launch {
            _state.update { it.copy(loadingApps = true) }
            val saved = (_state.value.status?.config?.apps?.keys ?: emptySet()) + AppPolicy.TELEGRAM
            val apps = runCatching { InstalledApps.load(app, saved) }.getOrDefault(emptyList())
            _state.update { it.copy(loadingApps = false, apps = apps) }
        }
    }

    fun refreshUsers() {
        scope.launch { refreshUsersInternal() }
    }

    private suspend fun refreshUsersInternal() {
        val backend = activeBackend ?: return
        val discovered = runCatching { backend.listUsers() }.getOrDefault(emptyList())
        val config = _state.value.status?.config
        val configured = config?.androidUsers.orEmpty().associate { it.userId to it.enabled }
        val merged = discovered.map { user ->
            user.copy(enabled = configured[user.userId] ?: (user.userId == 0 || user.userId == 999))
        }
        _state.update { it.copy(users = merged) }
    }

    fun refreshLogs() {
        scope.launch { refreshLogsInternal() }
    }

    private suspend fun refreshLogsInternal() {
        val backend = activeBackend ?: return
        _state.update { it.copy(logsLoading = true) }
        val logs = runCatching { backend.logs(400) }.getOrDefault(emptyList())
        _state.update { it.copy(logsLoading = false, logs = logs) }
    }

    fun postTestNotification() {
        val posted = SystemNotifier.post(
            app,
            "test",
            "HyperFCM 测试通知",
            "通知通道工作正常。",
        )
        snack(if (posted) "测试通知已发送" else "请先授予通知权限")
    }

    fun openNotificationSettings() {
        suppressNextAutoExit = true
        SystemNotifier.openChannelSettings(app)
    }

    private fun cacheConfig(config: GuardConfig) {
        if (config == lastCachedConfig) return
        lastCachedConfig = config
        prefs.edit().putString(KEY_CACHED_CONFIG, AppJson.encodeToString(GuardConfig.serializer(), config)).apply()
    }

    private fun cachedConfig(): GuardConfig? =
        prefs.getString(KEY_CACHED_CONFIG, null)?.let { raw ->
            runCatching { AppJson.decodeFromString(GuardConfig.serializer(), raw) }.getOrNull()
        }

    private companion object {
        const val KEY_BACKEND_MODE = "backend_mode"
        const val KEY_UPDATE_CHANNEL = "update_channel"
        const val KEY_SILENT_UPDATE_CHECK = "silent_update_check"
        const val KEY_IGNORED_UPDATE_TAG = "ignored_update_tag"
        const val KEY_CACHED_CONFIG = "cached_config"
        const val KEY_MONET_ENABLED = "monet_enabled"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_AUTO_EXIT_BG = "auto_exit_bg"
        val CONNECTION_ERROR_CODES = setOf(
            "root_disconnected",
            "root_denied",
            "root_timeout",
            "root_start_timeout",
            "shizuku_disconnected",
            "shizuku_call_failed",
            "shizuku_bind_failed",
            "shizuku_unavailable",
            "backend_disconnected",
        )
    }
}
