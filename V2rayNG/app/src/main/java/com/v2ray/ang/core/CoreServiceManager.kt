package com.v2ray.ang.core

import android.app.Activity
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import androidx.core.content.ContextCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.contracts.IDialerService
import com.v2ray.ang.contracts.ServiceControl
import com.v2ray.ang.dto.ConnectionTestResult
import com.v2ray.ang.dto.OutboundTrafficStat
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.BrowserDialerMode
import com.v2ray.ang.extension.delay
import com.v2ray.ang.extension.isNotNullEmpty
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.NotificationManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.handler.SpeedtestManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.service.DialerNativeService
import com.v2ray.ang.service.DialerWebviewService
import com.v2ray.ang.service.NetworkMonitor
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.ProcessFinder
import java.lang.ref.SoftReference
import java.net.InetSocketAddress
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

object CoreServiceManager {

    private val coreController: CoreController = CoreNativeManager.newCoreController(CoreCallback())
    private val mMsgReceive = ReceiveMessageHandler()
    private var currentConfig: ProfileItem? = null
    private var processFinder: XrayProcessFinder? = null
    private var browserDialer: IDialerService? = null
    private var networkMonitor: NetworkMonitor? = null
    private val connectionTestScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // ECLIPSE: health-monitor проверяет именно активное ядро (coreController.measureDelay).
    // Кандидаты на переключение дополнительно проверяются отдельным real-ping.
    private var healthCheckJob: Job? = null
    private var healthCheckConsecutiveFailures = 0
    private var lastServerSwitchAtMs = 0L
    private const val HEALTH_CHECK_INTERVAL_MS = 45_000L
    private const val HEALTH_CHECK_MAX_INTERVAL_MS = 15 * 60_000L
    private const val HEALTH_CHECK_FAILURE_THRESHOLD = 2
    private const val HEALTH_CHECK_MIN_SWITCH_INTERVAL_MS = 120_000L
    private const val LIVE_CHECK_TIMEOUT_MS = 8_000L
    private const val CANDIDATE_PROBE_TIMEOUT_MS = 12_000L
    private const val HEALTH_CHECK_ENABLED_KEY = "eclipse_auto_reconnect_enabled"
    private const val AUTO_SELECT_ENABLED_KEY = "eclipse_auto_select_enabled"
    private const val ROTATION_CURSOR_KEY = "eclipse_server_rotation_cursor"

    private val connectionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var connectionJob: Job? = null
    private val nativeMeasureMutex = Mutex()
    private val nativeProbeExecutor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "eclipse-native-probe").apply { isDaemon = true }
    }
    @Volatile
    private var expectedCoreStop = false
    @Volatile
    private var unexpectedShutdownHandling = false

    @Volatile
    private var isReloading = false

    /** Tun descriptor the core was started with, null in the proxy only and root run modes. */
    private var currentVpnInterface: ParcelFileDescriptor? = null

    var serviceControl: SoftReference<ServiceControl>? = null
        set(value) {
            field = value
            val service = value?.get()?.getService()
            CoreNativeManager.initCoreEnv(service)
            if (service != null && processFinder == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                processFinder = XrayProcessFinder(service)
                coreController.registerProcessFinder(processFinder)
            }
        }

    /**
     * Checks if the V2Ray service is running.
     * @return True if the service is running, false otherwise.
     */
    fun isRunning() = coreController.isRunning

    /**
     * Gets the name of the currently running server.
     * @return The name of the running server.
     */
    fun getRunningServerName() = currentConfig?.remarks.orEmpty()

    /**
     * Refer to the official documentation for [registerReceiver](https://developer.android.com/reference/androidx/core/content/ContextCompat#registerReceiver(android.content.Context,android.content.BroadcastReceiver,android.content.IntentFilter,int):
     * `registerReceiver(Context, BroadcastReceiver, IntentFilter, int)`.
     * Starts the V2Ray core service.
     */
    fun startCoreLoop(vpnInterface: ParcelFileDescriptor?): Boolean {
        if (isRunning()) {
            LogUtil.w(AppConfig.TAG, "StartCore-Manager: Core already running")
            return false
        }
        if (connectionJob?.isActive == true) {
            LogUtil.w(AppConfig.TAG, "StartCore-Manager: Connection attempt already in progress")
            return true
        }

        val service = getService()
        if (service == null) {
            LogUtil.e(AppConfig.TAG, "StartCore-Manager: Service is null")
            return false
        }

        try {
            doStartCoreLoop(service, vpnInterface)
            return true
        } catch (e: Exception) {
            val message = e.message?.takeUnless { it.isBlank() } ?: e.javaClass.simpleName
            LogUtil.e(AppConfig.TAG, "StartCore-Manager: $message", e)
            MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_START_FAILURE, message)
            NotificationManager.cancelNotification()
            return false
        }
    }

    @Throws(Exception::class)
    private fun doStartCoreLoop(service: Service, vpnInterface: ParcelFileDescriptor?) {
        val mFilter = IntentFilter(AppConfig.BROADCAST_ACTION_SERVICE)
        mFilter.addAction(Intent.ACTION_SCREEN_ON)
        mFilter.addAction(Intent.ACTION_SCREEN_OFF)
        mFilter.addAction(Intent.ACTION_USER_PRESENT)
        ContextCompat.registerReceiver(service, mMsgReceive, mFilter, Utils.receiverFlags())

        currentVpnInterface = vpnInterface
        startNetworkMonitor(service)
        // Подбор сервера, запуск ядра и проверка живого туннеля идут в фоне.
        // До успешной проверки UI получает только CONNECTING.
        startConnection(service, excludedGuid = null)
    }

    @Throws(Exception::class)
    private fun launchCore(service: Service, vpnInterface: ParcelFileDescriptor?, guid: String) {
        val config = MmkvManager.decodeServerConfig(guid) ?: error("Failed to decode server config")

        LogUtil.i(AppConfig.TAG, "StartCore-Manager: Starting core loop for ${config.remarks}")
        val result = CoreConfigManager.getV2rayConfig(service, guid)
        LogUtil.d(AppConfig.TAG, result.content)
        if (!result.status) {
            error(result.errorMessage.ifBlank { "Failed to get V2Ray config" })
        }

        currentConfig = config
        var tunFd = vpnInterface?.fd ?: 0
        val dialerMode = BrowserDialerMode.from(config.browserDialerMode)
        val dialerAddr = if (dialerMode != null) {
            "127.0.0.1:${Utils.findRandomFreePort()}"
        } else {
            ""
        }
        if (SettingsManager.isUsingHevTun()) {
            tunFd = 0
        }

        NotificationManager.showNotification(currentConfig)
        if (dialerAddr.isNotNullEmpty()) {
            CoreNativeManager.reconcileBrowserDialer(dialerAddr)
        }
        coreController.startLoop(result.content, tunFd)

        if (!isRunning()) {
            error("Core failed to start")
        }
        // Only clear the intentional-stop guard after the new core is confirmed running;
        // a late shutdown callback from the previous core must not tear the new session down.
        expectedCoreStop = false

        if (browserDialer != null) {
            browserDialer!!.stop()
            browserDialer = null
        }
        when (dialerMode) {
            BrowserDialerMode.OKHTTP -> {
                browserDialer = DialerNativeService()
                browserDialer!!.start(service, dialerAddr)
            }

            BrowserDialerMode.WEBVIEW -> {
                browserDialer = DialerWebviewService()
                browserDialer!!.start(service, dialerAddr)
            }

            else -> {}
        }

        NotificationManager.startSpeedNotification()
        LogUtil.i(AppConfig.TAG, "StartCore-Manager: Core started successfully")
    }

    private fun startConnection(service: Service, excludedGuid: String?) {
        val previous = connectionJob
        connectionJob = connectionScope.launch {
            previous?.cancelAndJoin()
            runConnectionSession(service, excludedGuid)
        }
    }

    /**
     * One connection session: probe server candidates, launch the chosen one and verify its
     * live data plane. Nothing is reported as connected until [launchCandidate] succeeds.
     */
    private suspend fun runConnectionSession(service: Service, excludedGuid: String?) {
        stopHealthCheck()
        isReloading = true
        MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_STARTING, "")
        val previousGuid = MmkvManager.getSelectServer()
        var connected = false
        try {
            val candidates = buildServerCandidates(previousGuid, excludedGuid)
            if (candidates.isEmpty()) error("No servers available")

            val autoSelect = previousGuid.isNullOrBlank() ||
                MmkvManager.decodeSettingsBool(AUTO_SELECT_ENABLED_KEY, false)
            val preferFastest = autoSelect || excludedGuid != null
            // The window keeps a fresh winner at position 0 but rotates stale/failed
            // tails, so repeated attempts eventually reach every server in a long list.
            val rotationStart = readRotationCursor()

            val coordinator = ConnectionCoordinator(
                probe = object : ConnectionProbe {
                    override suspend fun probe(guid: String): Long {
                        val result = CoreConfigManager.getV2rayConfig4Speedtest(service, guid)
                        if (!result.status) {
                            MmkvManager.encodeServerTestDelayMillis(guid, -1L)
                            return -1L
                        }
                        val delay = nativeMeasureMutex.withLock {
                            nativeWithTimeout(CANDIDATE_PROBE_TIMEOUT_MS, -1L) {
                                CoreNativeManager.measureOutboundDelay(
                                    result.content,
                                    SettingsManager.getDelayTestUrl(),
                                )
                            }
                        }
                        MmkvManager.encodeServerTestDelayMillis(guid, if (delay > 0L) delay else -1L)
                        return if (delay > 0L) delay else -1L
                    }
                },
                launcher = object : ConnectionLauncher {
                    override suspend fun launch(guid: String): Boolean = launchCandidate(service, guid)
                },
            )

            val outcome = coordinator.connect(
                candidates = candidates,
                selectedGuid = previousGuid,
                preferFastest = preferFastest,
                rotationStart = rotationStart,
                now = System.currentTimeMillis(),
            )
            if (outcome.connectedGuid == null) {
                writeRotationCursor(outcome.nextCursor)
                error("All servers failed the live connection check")
            }

            connected = true
            isReloading = false
            writeRotationCursor(0)
            if (excludedGuid != null) lastServerSwitchAtMs = System.currentTimeMillis()
            MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_SERVER_SELECTED, outcome.connectedGuid)
            MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_START_SUCCESS, "")
            startHealthCheck(service)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "StartCore-Manager: Connection failed: ${e.message}", e)
            MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_SERVER_SELECTED, previousGuid.orEmpty())
            MessageHelper.sendMsg2UI(
                service,
                AppConfig.MSG_STATE_START_FAILURE,
                e.message?.takeIf { it.isNotBlank() } ?: "Connection failed",
            )
            stopServiceAfterFailure(service)
        } finally {
            if (!connected && previousGuid != null) {
                MmkvManager.setSelectServer(previousGuid)
            }
            isReloading = false
        }
    }

    private fun buildServerCandidates(
        selectedGuid: String?,
        excludedGuid: String?,
    ): List<ServerCandidate> {
        val selectedConfig = selectedGuid?.let { MmkvManager.decodeServerConfig(it) }
        val group = selectedConfig
            ?.let { MmkvManager.decodeServerList(it.subscriptionId.orEmpty()) }
            ?.takeIf { it.isNotEmpty() }
            ?: MmkvManager.decodeAllServerList()
        val guids = LinkedHashSet<String>()
        selectedGuid?.let { if (selectedConfig != null) guids.add(it) }
        guids.addAll(group)

        return guids
            .filter { it != excludedGuid && MmkvManager.decodeServerConfig(it) != null }
            .map { guid ->
                val affiliation = MmkvManager.decodeServerAffiliationInfo(guid)
                ServerCandidate(
                    guid = guid,
                    delayMillis = affiliation?.testDelayMillis ?: 0L,
                    testedAtMillis = affiliation?.testDelayTimeMillis ?: 0L,
                )
            }
    }

    /**
     * A native measurement can hang on a half-dead node. Bound every real probe/live check
     * so a stuck JNI call cannot keep the UI in CONNECTING forever.
     */
    private suspend fun <T> nativeWithTimeout(timeoutMs: Long, fallback: T, block: () -> T): T =
        withContext(Dispatchers.IO) {
            val future = nativeProbeExecutor.submit(Callable { block() })
            try {
                future.get(timeoutMs, TimeUnit.MILLISECONDS)
            } catch (e: TimeoutException) {
                future.cancel(true)
                LogUtil.w(AppConfig.TAG, "StartCore-Manager: Native measurement timed out after ${timeoutMs}ms")
                fallback
            } catch (e: InterruptedException) {
                future.cancel(true)
                Thread.currentThread().interrupt()
                fallback
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "StartCore-Manager: Native measurement failed", e)
                fallback
            }
        }

    private suspend fun launchCandidate(service: Service, guid: String): Boolean {
        return try {
            MmkvManager.setSelectServer(guid)
            stopCoreForAttempt()
            launchCore(service, currentVpnInterface, guid)
            val delay = nativeMeasureMutex.withLock {
                nativeWithTimeout(LIVE_CHECK_TIMEOUT_MS, -1L) {
                    coreController.measureDelay(SettingsManager.getDelayTestUrl())
                }
            }
            if (delay > 0L) {
                MmkvManager.encodeServerTestDelayMillis(guid, delay)
                LogUtil.i(AppConfig.TAG, "StartCore-Manager: Live tunnel verified for $guid, ${delay}ms")
                true
            } else {
                LogUtil.w(AppConfig.TAG, "StartCore-Manager: Live tunnel check failed for $guid")
                MmkvManager.encodeServerTestDelayMillis(guid, -1L)
                stopCoreForAttempt()
                false
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "StartCore-Manager: Candidate $guid failed to start", e)
            MmkvManager.encodeServerTestDelayMillis(guid, -1L)
            stopCoreForAttempt()
            false
        }
    }

    private fun stopCoreForAttempt() {
        expectedCoreStop = true
        try {
            if (isRunning()) coreController.stopLoop()
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to stop core after a failed attempt", e)
        }
    }

    private suspend fun stopServiceAfterFailure(service: Service) {
        withContext(NonCancellable) {
            expectedCoreStop = true
            stopHealthCheck()
            try {
                if (isRunning()) coreController.stopLoop()
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to stop core after connection failure", e)
            }
            // CoreVpnService.stopAllService() closes the TUN descriptor.
            try {
                val control = serviceControl?.get()
                if (control != null) {
                    control.stopService()
                } else {
                    LogUtil.w(
                        AppConfig.TAG,
                        "StartCore-Manager: No VPN service control, cannot close TUN after failure",
                    )
                }
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to stop service after connection failure", e)
            }
        }
    }

    private fun readRotationCursor(): Int =
        MmkvManager.decodeSettingsInt(ROTATION_CURSOR_KEY, 0).coerceAtLeast(0)

    private fun writeRotationCursor(value: Int) {
        MmkvManager.encodeSettings(ROTATION_CURSOR_KEY, value.coerceAtLeast(0))
    }

    /**
     * A shutdown that was not requested by a session/reload/stop means the core died.
     * Leaving the TUN up in that state would show a VPN key while all traffic is black-holed,
     * so stop the service and let [CoreVpnService.stopAllService] close the descriptor.
     */
    private fun handleUnexpectedCoreShutdown() {
        if (unexpectedShutdownHandling || expectedCoreStop || isReloading) return
        unexpectedShutdownHandling = true
        CoroutineScope(Dispatchers.IO).launch {
            try {
                clearConnectionStateAfterCoreStop()
                val service = getService()
                LogUtil.w(AppConfig.TAG, "StartCore-Manager: Core stopped unexpectedly, closing TUN")
                if (service != null) {
                    MessageHelper.sendMsg2UI(
                        service,
                        AppConfig.MSG_STATE_START_FAILURE,
                        "Core stopped unexpectedly",
                    )
                    serviceControl?.get()?.stopService()
                }
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to handle unexpected core shutdown", e)
            } finally {
                unexpectedShutdownHandling = false
            }
        }
    }

    private fun clearConnectionStateAfterCoreStop() {
        stopHealthCheck()
        connectionTestScope.coroutineContext.cancelChildren()
    }

    /**
     * Stops the V2Ray core service.
     * Unregisters broadcast receivers, stops notifications, and shuts down plugins.
     * @return True if the core was stopped successfully, false otherwise.
     */
    fun stopCoreLoop(): Boolean {
        connectionTestScope.coroutineContext.cancelChildren()
        connectionJob?.cancel()
        connectionJob = null
        expectedCoreStop = true
        isReloading = false
        val service = getService() ?: return false

        networkMonitor?.unregister()
        networkMonitor = null
        currentVpnInterface = null
        stopHealthCheck()

        if (isRunning()) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    coreController.stopLoop()
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to stop V2Ray loop", e)
                }
            }
        }

        // Close existing browser dialer
        CoreNativeManager.reconcileBrowserDialer("")
        if (browserDialer != null) {
            browserDialer!!.stop()
            browserDialer = null
        }

        MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_STOP_SUCCESS, "")
        NotificationManager.cancelNotification()

        try {
            service.unregisterReceiver(mMsgReceive)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to unregister receiver", e)
        }

        return true
    }

    /**
     * Subscribes to upstream network changes for whichever run mode is active.
     * All three services share this manager, so the tunnel recovers from a handover in proxy only
     * and root mode as well, not just behind the VPN interface.
     */
    // ECLIPSE: запускается один раз при реальном старте соединения (не
    // при каждой перезагрузке ядра из-за смены сети — тот случай уже
    // обрабатывается отдельно через NetworkMonitor/reloadCore).
    private fun startHealthCheck(service: Service) {
        healthCheckJob?.cancel()
        healthCheckConsecutiveFailures = 0
        healthCheckJob = CoroutineScope(Dispatchers.IO).launch {
            var interval = HEALTH_CHECK_INTERVAL_MS
            while (isActive) {
                delay(interval)
                if (!MmkvManager.decodeSettingsBool(HEALTH_CHECK_ENABLED_KEY, true)) {
                    interval = HEALTH_CHECK_INTERVAL_MS
                    continue
                }
                if (!isRunning() || isReloading) continue
                val healthy = checkTunnelHealth(service)
                if (healthy) {
                    healthCheckConsecutiveFailures = 0
                    interval = HEALTH_CHECK_INTERVAL_MS
                } else {
                    healthCheckConsecutiveFailures++
                    interval = (interval * 2).coerceAtMost(HEALTH_CHECK_MAX_INTERVAL_MS)
                    LogUtil.w(
                        AppConfig.TAG,
                        "StartCore-Manager: Health check failed ($healthCheckConsecutiveFailures/$HEALTH_CHECK_FAILURE_THRESHOLD)"
                    )
                    if (healthCheckConsecutiveFailures >= HEALTH_CHECK_FAILURE_THRESHOLD) {
                        healthCheckConsecutiveFailures = 0
                        if (trySwitchToFasterAlternative(service)) return@launch
                    }
                }
            }
        }
    }

    private fun stopHealthCheck() {
        healthCheckJob?.cancel()
        healthCheckJob = null
        healthCheckConsecutiveFailures = 0
    }

    // ECLIPSE: проверяем именно активное ядро (coreController.measureDelay), а не
    // отдельный временный конфиг. measureDelay использует тот же живой core и его
    // текущий outbound, поэтому ловит мёртвый VLESS/REALITY при формально живом TUN.
    private suspend fun checkTunnelHealth(service: Service): Boolean {
        if (!isRunning() || MmkvManager.getSelectServer() == null) return false
        val delayMs = nativeMeasureMutex.withLock {
            nativeWithTimeout(LIVE_CHECK_TIMEOUT_MS, -1L) {
                coreController.measureDelay(SettingsManager.getDelayTestUrl())
            }
        }
        return delayMs > 0L
    }

    // ECLIPSE: перед переключением кандидаты заново проверяются реальным пингом
    // (ConnectionCoordinator), после запуска — живым measureDelay. Старые
    // testDelayMillis используются только в пределах TTL и не являются истиной.
    private fun trySwitchToFasterAlternative(service: Service): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastServerSwitchAtMs < HEALTH_CHECK_MIN_SWITCH_INTERVAL_MS) {
            LogUtil.w(AppConfig.TAG, "StartCore-Manager: Skip auto-switch, too soon since last switch")
            return false
        }
        val currentGuid = MmkvManager.getSelectServer() ?: return false
        LogUtil.i(AppConfig.TAG, "StartCore-Manager: Health failed, probing alternatives to $currentGuid")
        lastServerSwitchAtMs = now
        if (isReloading) return false
        // The new session excludes the current node, probes candidates and verifies the
        // selected one before reporting success. On total failure it tears the service down.
        startConnection(service, excludedGuid = currentGuid)
        return true
    }

    private fun startNetworkMonitor(service: Service) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        if (networkMonitor != null) return

        val connectivity = service.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        networkMonitor = NetworkMonitor(
            connectivity = connectivity,
            onUnderlyingNetworksChanged = { networks -> serviceControl?.get()?.setUnderlyingNetworks(networks) },
            onHandover = { reloadCore() },
        ).also { it.register() }
    }

    /**
     * Restarts the core in place after the upstream network changed: the service, the notification
     * and the VPN interface all stay up, so nothing of this is visible.
     *
     * The config is rebuilt on purpose, outbound server domains are resolved while building it and
     * an address resolved on a network that is gone can be unusable on the new one.
     *
     * @return True if the core is running again.
     */
    private fun reloadCore(): Boolean {
        if (isReloading) return false
        val service = getService() ?: return false
        if (serviceControl?.get() == null) return false

        LogUtil.i(AppConfig.TAG, "StartCore-Manager: Core reload start...")
        connectionTestScope.coroutineContext.cancelChildren()
        startConnection(service, excludedGuid = null)
        return true
    }

    /**
     * Queries and resets all outbound traffic counters in one core call.
     * Go side format: tag,direction,value;tag,direction,value;
     */
    fun queryAllOutboundTrafficStats(): List<OutboundTrafficStat> {
        // The stats manager is gone once the core stops, querying it then reaches into freed state.
        if (!isRunning()) return emptyList()

        val payload = coreController.queryAllOutboundTrafficStats()

        val result = ArrayList<OutboundTrafficStat>()

        payload.split(';').forEach { entry ->
            if (entry.isBlank()) return@forEach

            val parts = entry.split(',', limit = 3)
            if (parts.size != 3) return@forEach

            val value = parts[2].toLongOrNull() ?: return@forEach

            result.add(
                OutboundTrafficStat(
                    tag = parts[0],
                    direction = parts[1],
                    value = value,
                )
            )
        }
//        LogUtil.d(AppConfig.TAG, "Queried outbound traffic stats: $result")
        return result
    }

    /**
     * Measures the connection delay for the current V2Ray configuration.
     * Tests with primary URL first, then falls back to alternative URL if needed.
     * Also fetches remote IP information if the delay test was successful.
     */
    private fun measureV2rayDelay(requestId: String) {
        val service = getService() ?: return
        if (!isRunning() || isReloading) {
            MessageHelper.sendMsg2UI(service, AppConfig.MSG_MEASURE_DELAY_CANCEL, "", requestId)
            return
        }

        connectionTestScope.coroutineContext.cancelChildren()
        connectionTestScope.launch {
            var time = -1L
            var errorStr = ""

            try {
                time = nativeMeasureMutex.withLock {
                    coreController.measureDelay(SettingsManager.getDelayTestUrl())
                }
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to measure delay", e)
                errorStr = e.message?.substringAfter("\":").orEmpty()
            }
            if (time == -1L) {
                ensureActive()
                try {
                    time = nativeMeasureMutex.withLock {
                        coreController.measureDelay(SettingsManager.getDelayTestUrl(true))
                    }
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to measure delay", e)
                    errorStr = e.message?.substringAfter("\":").orEmpty()
                }
            }

            ensureActive()
            val endpoint = if (time >= 0) SpeedtestManager.getRemoteIPInfo() else null
            val result = ConnectionTestResult(
                delayMillis = time,
                errorMessage = errorStr,
                country = endpoint?.country,
                ipAddress = endpoint?.ipAddress,
            )
            withContext(Dispatchers.Main.immediate) {
                if (isRunning()) {
                    MessageHelper.sendMsg2UI(service, AppConfig.MSG_MEASURE_DELAY_RESULT, result, requestId)
                } else {
                    MessageHelper.sendMsg2UI(service, AppConfig.MSG_MEASURE_DELAY_CANCEL, "", requestId)
                }
            }
        }.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                MessageHelper.sendMsg2UI(service, AppConfig.MSG_MEASURE_DELAY_CANCEL, "", requestId)
            }
        }
    }

    /**
     * Gets the current service instance.
     * @return The current service instance, or null if not available.
     */
    private fun getService(): Service? {
        return serviceControl?.get()?.getService()
    }

    /**
     * Core callback handler implementation for handling V2Ray core events.
     * Handles startup, shutdown, socket protection, and status emission.
     */
    private class CoreCallback : CoreCallbackHandler {
        /**
         * Called when V2Ray core starts up.
         * @return 0 for success, any other value for failure.
         */
        override fun startup(): Long {
            LogUtil.i(AppConfig.TAG, "StartCore-Manager: CoreCallback startup")
            return 0
        }

        /**
         * Called when V2Ray core shuts down.
         * @return 0 for success, any other value for failure.
         */
        override fun shutdown(): Long {
            LogUtil.i(AppConfig.TAG, "StartCore-Manager: CoreCallback shutdown")
            if (!expectedCoreStop && !isReloading) {
                handleUnexpectedCoreShutdown()
            }
            return 0
        }

        /**
         * Called when V2Ray core emits status information.
         * @param l Status code.
         * @param s Status message.
         * @return Always returns 0.
         */
        override fun onEmitStatus(l: Long, s: String?): Long {
            LogUtil.i(AppConfig.TAG, "StartCore-Manager: CoreCallback onEmitStatus $s")
            return 0
        }
    }

    /**
     * Process finder implementation for Xray core.
     * Uses ConnectivityManager to find the owning UID of a connection based on network parameters.
     */
    private class XrayProcessFinder(context: Context) : ProcessFinder {
        private val cm: ConnectivityManager? = context.getSystemService(ConnectivityManager::class.java)

        override fun findProcessByConnection(network: String, srcIP: String, srcPort: Long, destIP: String, destPort: Long): Long {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return -1L
            if (cm == null) return -1L
            val proto = when (network) {
                "tcp" -> OsConstants.IPPROTO_TCP
                "udp" -> OsConstants.IPPROTO_UDP
                else -> return -1L
            }

            if (destIP.isBlank() || destPort == 0L) {
                LogUtil.d(AppConfig.TAG, "ProcessFinder: Find $network connection from $srcIP:$srcPort to :$destPort, (no dest)")
                return -1L
            }

            return try {
                val uid = cm.getConnectionOwnerUid(
                    proto,
                    InetSocketAddress(srcIP, srcPort.toInt()),
                    InetSocketAddress(destIP, destPort.toInt())
                ).toLong()
                LogUtil.d(AppConfig.TAG, "ProcessFinder: Find $network connection from $srcIP:$srcPort to $destIP:$destPort, uid=$uid")
                //LogUtil.d(AppConfig.TAG, "ProcessFinder: Find $network connection from $srcIP:$srcPort to $destIP:$destPort, uid=$uid,${PackageUidResolver.uidToPackageName(uid.toString())}")

                uid
            } catch (_: Exception) {
                -1L
            }
        }
    }

    /**
     * Broadcast receiver for handling messages sent to the service.
     * Handles registration, service control, and screen events.
     */
    private class ReceiveMessageHandler : BroadcastReceiver() {
        /**
         * Handles received broadcast messages.
         * Processes service control messages and screen state changes.
         * @param ctx The context in which the receiver is running.
         * @param intent The intent being received.
         */
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val serviceControl = serviceControl?.get() ?: return
            when (intent?.getIntExtra("key", 0)) {
                AppConfig.MSG_REGISTER_CLIENT -> {
                    if (isRunning()) {
                        MessageHelper.sendMsg2UI(serviceControl.getService(), AppConfig.MSG_STATE_RUNNING, "")
                    } else {
                        MessageHelper.sendMsg2UI(serviceControl.getService(), AppConfig.MSG_STATE_NOT_RUNNING, "")
                    }
                }

                AppConfig.MSG_UNREGISTER_CLIENT -> {
                    // nothing to do
                }

                AppConfig.MSG_STATE_START -> {
                    // nothing to do
                }

                AppConfig.MSG_STATE_STOP -> {
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Stop service")
                    serviceControl.stopService()
                }

                AppConfig.MSG_STATE_RESTART -> {
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Restart service")
                    // The UI and daemon run in separate processes, so acknowledge the active
                    // daemon before stopping it instead of relying on possibly stale UI state.
                    if (isOrderedBroadcast) resultCode = Activity.RESULT_OK

                    val pendingResult = goAsync()
                    CoroutineScope(Dispatchers.Default).launch {
                        try {
                            serviceControl.stopService()
                            delay(500L)
                            LauncherManager.startService(serviceControl.getService())
                        } finally {
                            pendingResult.finish()
                        }
                    }
                }

                AppConfig.MSG_MEASURE_DELAY -> {
                    if (isOrderedBroadcast) resultCode = Activity.RESULT_OK
                    measureV2rayDelay(intent.getStringExtra("content").orEmpty())
                }
            }

            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Screen off")
                    NotificationManager.stopSpeedNotification()
                }

                Intent.ACTION_SCREEN_ON -> {
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Screen on")
                    NotificationManager.startSpeedNotification()
                }
            }
        }
    }
}
