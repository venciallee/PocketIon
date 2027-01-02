package dev.antigravity.android.core.platform

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Base64
import android.util.Log
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.content.IntentCompat
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import dev.antigravity.shared.domain.DurableOutboxEntry
import dev.antigravity.shared.domain.FailedSendRequest
import dev.antigravity.shared.domain.HostProjectionShard
import dev.antigravity.shared.domain.ProjectionStoragePort
import dev.antigravity.shared.domain.StoredOutbox
import dev.antigravity.shared.domain.StoredSkillLists
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CloudRelayWebNavigationPolicy
import dev.antigravity.shared.model.QueuedMessageItem
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.platform.KeyValuePreferencesStore
import dev.antigravity.shared.platform.LiveCookieProvider
import dev.antigravity.shared.platform.NetworkReachabilityMonitoring
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import dev.antigravity.shared.platform.PowerStateProviding
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.platform.SecretStore
import dev.antigravity.shared.platform.SilentCookieRenewalResult
import dev.antigravity.shared.protocol.ConnectionPowerPolicy
import dev.antigravity.shared.protocol.SapisidHashGenerator
import dev.antigravity.shared.protocol.SkillInventory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

private val PlatformJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/**
 * Hardware-backed encrypted [SecretStore] using Google Tink (`AES256_GCM` keyset wrapped by an
 * Android Keystore master key) with in-memory-only fallback if AEAD initialization is unavailable
 * (never persisting unencrypted plaintext Base64 secrets to `SharedPreferences`).
 */
class AndroidSecretStore(
    context: Context,
    prefsName: String = DEFAULT_PREFS_NAME,
    private val stripCloudRelayCookies: Boolean = true,
) : SecretStore {
    private val appContext: Context = context.applicationContext
    private val prefs by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        appContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    }
    private val mutex = Mutex()
    private val memoryFallback = ConcurrentHashMap<String, String>()

    private val aead: Aead? by lazy { createAead(appContext) }

    override suspend fun storeSecret(value: String, key: String) {
        memoryFallback[key] = value
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val encoded = encryptValue(value, key)
                if (encoded != null) {
                    prefs.edit().putString(key, encoded).apply()
                } else {
                    prefs.edit().remove(key).apply()
                }
            }
        }
    }

    override suspend fun readSecret(key: String): String? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val stored = prefs.getString(key, null) ?: return@withLock memoryFallback[key]
            if (stored.startsWith(LEGACY_PLAINTEXT_PREFIX)) {
                val migrated = decryptLegacyPlaintext(stored)
                val reEncrypted = migrated?.let { encryptValue(it, key) }
                if (reEncrypted != null) {
                    prefs.edit().putString(key, reEncrypted).apply()
                } else {
                    prefs.edit().remove(key).apply()
                }
                if (migrated != null) {
                    memoryFallback[key] = migrated
                }
                return@withLock migrated ?: memoryFallback[key]
            }
            decryptValue(stored, key) ?: memoryFallback[key]
        }
    }

    override suspend fun removeSecret(key: String) {
        memoryFallback.remove(key)
        withContext(Dispatchers.IO) {
            mutex.withLock {
                prefs.edit().remove(key).apply()
            }
        }
    }

    override suspend fun saveCredentials(credentials: SavedBackendCredentials) {
        val sanitized = credentials.sanitizedForCloudRelayStorage(stripSessionCookie = stripCloudRelayCookies)
        val json = PlatformJson.encodeToString(sanitized)
        storeSecret(json, KEY_SAVED_CREDENTIALS)
    }

    override suspend fun loadCredentials(): SavedBackendCredentials? {
        val raw = readSecret(KEY_SAVED_CREDENTIALS) ?: return null
        val decoded = runCatching { PlatformJson.decodeFromString<SavedBackendCredentials>(raw) }.getOrNull()
            ?: return null
        if (decoded.channel == RemoteConnectionChannel.CLOUD_RELAY) {
            // Preserve any legacy cookie transiently in memory so ConnectionDomainStore can
            // perform a one-time migration if CookieManager is empty, then immediately strip on save.
            return decoded.sanitizedForCloudRelayStorage(stripSessionCookie = false)
        }
        return decoded
    }

    override suspend fun clearCredentials() {
        removeSecret(KEY_SAVED_CREDENTIALS)
    }

    private fun encryptValue(plaintext: String, key: String): String? {
        val cipher = aead ?: return null
        val bytes = plaintext.toByteArray(Charsets.UTF_8)
        val aad = key.toByteArray(Charsets.UTF_8)
        val encrypted = runCatching { cipher.encrypt(bytes, aad) }.getOrNull() ?: return null
        return ENCRYPTED_PREFIX + Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    private fun decryptValue(encoded: String, key: String): String? {
        if (!encoded.startsWith(ENCRYPTED_PREFIX)) return null
        val cipher = aead ?: return null
        val aad = key.toByteArray(Charsets.UTF_8)
        return runCatching {
            val payload = Base64.decode(encoded.removePrefix(ENCRYPTED_PREFIX), Base64.NO_WRAP)
            String(cipher.decrypt(payload, aad), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun decryptLegacyPlaintext(encoded: String): String? = runCatching {
        val payload = Base64.decode(encoded.removePrefix(LEGACY_PLAINTEXT_PREFIX), Base64.NO_WRAP)
        String(payload, Charsets.UTF_8)
    }.getOrNull()

    companion object {
        private const val DEFAULT_PREFS_NAME = "antigravity_secure_secrets"
        private const val KEYSET_NAME = "antigravity_master_keyset_v1"
        private const val KEYSET_PREF_FILE = "antigravity_tink_keyset_prefs"
        private const val FALLBACK_KEYSET_NAME = "antigravity_software_keyset_v1"
        private const val FALLBACK_KEYSET_PREF_FILE = "antigravity_tink_software_prefs"
        private const val MASTER_KEY_URI = "android-keystore://antigravity_master_key_v1"
        private const val KEY_SAVED_CREDENTIALS = "__antigravity_saved_credentials__"
        private const val ENCRYPTED_PREFIX = "v1:tink:"
        private const val LEGACY_PLAINTEXT_PREFIX = "v1:b64:"

        private val tinkInitLock = Any()
        @Volatile
        private var tinkRegistered: Boolean = false

        private fun ensureTinkRegistered() {
            if (tinkRegistered) return
            synchronized(tinkInitLock) {
                if (!tinkRegistered) {
                    AeadConfig.register()
                    tinkRegistered = true
                }
            }
        }

        private fun createAead(context: Context): Aead? {
            runCatching { ensureTinkRegistered() }.onFailure { return null }

            // 1. Hardware-backed Android Keystore wrapped Tink keyset (production Android devices)
            runCatching {
                val handle = AndroidKeysetManager.Builder()
                    .withSharedPref(context, KEYSET_NAME, KEYSET_PREF_FILE)
                    .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
                    .withMasterKeyUri(MASTER_KEY_URI)
                    .build()
                    .keysetHandle
                return handle.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
            }

            // 2. Software Tink keyset persisted in private prefs (Robolectric / keystore-unavailable)
            runCatching {
                val handle = AndroidKeysetManager.Builder()
                    .withSharedPref(context, FALLBACK_KEYSET_NAME, FALLBACK_KEYSET_PREF_FILE)
                    .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
                    .build()
                    .keysetHandle
                return handle.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
            }

            // 3. Ephemeral in-memory Tink AES256-GCM fallback
            return runCatching {
                val handle = KeysetHandle.generateNew(KeyTemplates.get("AES256_GCM"))
                handle.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
            }.getOrNull()
        }
    }
}

/**
 * Connectivity observer backed by [ConnectivityManager.NetworkCallback], emitting interface
 * fingerprint and metered/congested status to the KMP domain layer.
 */
class AndroidNetworkReachabilityMonitor(
    context: Context,
    private val unsatisfiedDebounceMs: Long = ConnectionPowerPolicy.NETWORK_UNSATISFIED_DEBOUNCE_MS,
) : NetworkReachabilityMonitoring {
    private val connectivityManager: ConnectivityManager? =
        context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private val lock = Any()
    private val debounceHandler = Handler(Looper.getMainLooper())
    private var activeCallback: ConnectivityManager.NetworkCallback? = null
    private var lastEmittedStatus: NetworkReachabilityStatus? = null
    private var pendingUnsatisfiedRunnable: Runnable? = null

    @SuppressLint("MissingPermission")
    override fun start(onChange: (NetworkReachabilityStatus) -> Unit) {
        var initialEmit: NetworkReachabilityStatus? = null
        synchronized(lock) {
            stopLocked()
            val manager = connectivityManager
            if (manager == null) {
                lastEmittedStatus = NetworkReachabilityStatus.Unsatisfied
                initialEmit = NetworkReachabilityStatus.Unsatisfied
            } else {
                fun dispatchStatus(status: NetworkReachabilityStatus, allowDebounce: Boolean) {
                    var emitImmediately: NetworkReachabilityStatus? = null
                    synchronized(lock) {
                        if (status.isSatisfied) {
                            pendingUnsatisfiedRunnable?.let { debounceHandler.removeCallbacks(it) }
                            pendingUnsatisfiedRunnable = null
                            if (lastEmittedStatus != status) {
                                lastEmittedStatus = status
                                emitImmediately = status
                            }
                        } else if (!allowDebounce || lastEmittedStatus == null || unsatisfiedDebounceMs <= 0L) {
                            pendingUnsatisfiedRunnable?.let { debounceHandler.removeCallbacks(it) }
                            pendingUnsatisfiedRunnable = null
                            if (lastEmittedStatus != status) {
                                lastEmittedStatus = status
                                emitImmediately = status
                            }
                        } else if (lastEmittedStatus != NetworkReachabilityStatus.Unsatisfied && pendingUnsatisfiedRunnable == null) {
                            val runnable = Runnable {
                                var shouldEmit = false
                                synchronized(lock) {
                                    pendingUnsatisfiedRunnable = null
                                    if (activeCallback != null && lastEmittedStatus != NetworkReachabilityStatus.Unsatisfied) {
                                        lastEmittedStatus = NetworkReachabilityStatus.Unsatisfied
                                        shouldEmit = true
                                    }
                                }
                                if (shouldEmit) {
                                    onChange(NetworkReachabilityStatus.Unsatisfied)
                                }
                            }
                            pendingUnsatisfiedRunnable = runnable
                            debounceHandler.postDelayed(runnable, unsatisfiedDebounceMs)
                        }
                    }
                    emitImmediately?.let(onChange)
                }

                val snap = currentSnapshot(manager)
                lastEmittedStatus = snap
                initialEmit = snap

                val callback = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        dispatchStatus(snapshotFor(network, manager.getNetworkCapabilities(network)), allowDebounce = true)
                    }

                    override fun onCapabilitiesChanged(
                        network: Network,
                        networkCapabilities: NetworkCapabilities,
                    ) {
                        dispatchStatus(snapshotFor(network, networkCapabilities), allowDebounce = true)
                    }

                    override fun onLost(network: Network) {
                        dispatchStatus(currentSnapshot(manager, excludingNetwork = network), allowDebounce = true)
                    }

                    override fun onUnavailable() {
                        dispatchStatus(NetworkReachabilityStatus.Unsatisfied, allowDebounce = true)
                    }
                }

                runCatching {
                    manager.registerDefaultNetworkCallback(callback)
                    activeCallback = callback
                }.onFailure {
                    val fallbackSnap = currentSnapshot(manager)
                    lastEmittedStatus = fallbackSnap
                    initialEmit = fallbackSnap
                }
            }
        }
        // Invoke initial callback strictly outside `synchronized(lock)` to avoid re-entrant deadlocks.
        initialEmit?.let(onChange)
    }

    override fun stop() {
        synchronized(lock) {
            stopLocked()
        }
    }

    private fun stopLocked() {
        pendingUnsatisfiedRunnable?.let { debounceHandler.removeCallbacks(it) }
        pendingUnsatisfiedRunnable = null
        lastEmittedStatus = null
        val callback = activeCallback ?: return
        activeCallback = null
        runCatching {
            connectivityManager?.unregisterNetworkCallback(callback)
        }
    }

    @SuppressLint("MissingPermission")
    private fun currentSnapshot(
        manager: ConnectivityManager,
        excludingNetwork: Network? = null,
    ): NetworkReachabilityStatus {
        val active = runCatching { manager.activeNetwork }.getOrNull()
            ?: return NetworkReachabilityStatus.Unsatisfied
        if (excludingNetwork != null && active == excludingNetwork) {
            return NetworkReachabilityStatus.Unsatisfied
        }
        val caps = runCatching { manager.getNetworkCapabilities(active) }.getOrNull()
        return snapshotFor(active, caps)
    }

    private fun snapshotFor(
        network: Network,
        capabilities: NetworkCapabilities?,
    ): NetworkReachabilityStatus {
        if (capabilities == null) return NetworkReachabilityStatus.Unsatisfied
        val hasInternet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        if (!hasInternet) return NetworkReachabilityStatus.Unsatisfied

        val transports = buildList {
            if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) add("wifi")
            if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) add("cellular")
            if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) add("ethernet")
            if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                // Include the OS network handle so VPN tunnel restarts that stay on Wi-Fi/5G
                // emit a distinct fingerprint and evict half-open HTTP/2 sockets.
                add("vpn:${network.networkHandle}")
            }
            if (isEmpty()) add("other")
        }.joinToString("+")

        val isExpensive = !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        val isConstrained = !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_CONGESTED)

        return NetworkReachabilityStatus.Satisfied(
            interfaceFingerprint = "$transports:$network",
            isExpensive = isExpensive,
            isConstrained = isConstrained,
        )
    }
}

/**
 * Power, thermal, and memory resource-state adapter backed by [PowerManager] and [ActivityManager].
 */
class AndroidPowerStateProvider(
    context: Context,
) : PowerStateProviding {
    private val powerManager: PowerManager? =
        context.applicationContext.getSystemService(PowerManager::class.java)
    private val activityManager: ActivityManager? =
        context.applicationContext.getSystemService(ActivityManager::class.java)

    override val isLowPowerModeEnabled: Boolean
        get() = runCatching { powerManager?.isPowerSaveMode == true }.getOrDefault(false)

    override val isThermalThrottled: Boolean
        get() = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                (powerManager?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE) >=
                    PowerManager.THERMAL_STATUS_SEVERE
            } else {
                false
            }
        }.getOrDefault(false)

    override val isMemoryUnderPressure: Boolean
        get() = runCatching {
            val am = activityManager ?: return@runCatching false
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            info.lowMemory
        }.getOrDefault(false)
}

/**
 * Lightweight [KeyValuePreferencesStore] backed by private Android `SharedPreferences`
 * with an in-memory cache that can be prewarmed off the main thread during startup so
 * Frame 0 reads never block the UI thread on XML disk I/O.
 */
class AndroidPreferencesStore(
    context: Context,
    private val prefsName: String = "antigravity_prefs",
) : KeyValuePreferencesStore {
    private val appContext: Context = context.applicationContext
    private val prefs by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        appContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    }
    private val cache = ConcurrentHashMap<String, String>()
    private val cacheLoaded = AtomicBoolean(false)
    private val loadLock = Any()

    /** Hydrates the in-memory snapshot from disk once; safe to invoke on `Dispatchers.IO`. */
    fun prewarm() {
        if (cacheLoaded.get()) return
        synchronized(loadLock) {
            if (cacheLoaded.get()) return
            val allEntries = prefs.all
            for ((k, v) in allEntries) {
                if (v is String) {
                    cache[k] = v
                }
            }
            cacheLoaded.set(true)
        }
    }

    override fun getString(key: String): String? {
        if (!cacheLoaded.get()) {
            AntigravityPerfTrace.recordPreferencesReadIfMainThread()
            prewarm()
        }
        return cache[key]
    }

    override fun putString(key: String, value: String?) {
        if (cacheLoaded.get()) {
            if (value == null) cache.remove(key) else cache[key] = value
        }
        prefs.edit().apply {
            if (value == null) remove(key) else putString(key, value)
        }.apply()
    }
}

/**
 * Atomic JSON file persistence implementing KMP [ProjectionStoragePort] under
 * `context.filesDir/projections`, plus direct atomic text file helpers for local caches & tests.
 */
class AndroidProjectionStorage(
    context: Context,
    private val maxPersistedStepFiles: Int = DEFAULT_MAX_PERSISTED_STEP_FILES,
    private val maxPersistedStepsBytes: Long = DEFAULT_MAX_PERSISTED_STEPS_BYTES,
    private val maxStepCacheAgeMs: Long = DEFAULT_MAX_STEP_CACHE_AGE_MS,
) : ProjectionStoragePort {
    private val projectionsDir: File = File(context.applicationContext.filesDir, "projections")
    private val effectiveMaxPersistedStepFiles: Int = maxPersistedStepFiles.coerceAtLeast(4)
    private val effectiveMaxPersistedStepsBytes: Long = maxPersistedStepsBytes.coerceAtLeast(64L * 1024L)
    private val fileLocks = ConcurrentHashMap<String, Mutex>()
    private val stepsPruneLock = Mutex()
    // Guarded by stepsPruneLock. Lazily populated from disk once so routine saveSteps calls
    // avoid rescanning projectionsDir on every write when file count and byte budgets are healthy.
    private var persistedStepFileBytesByName: MutableMap<String, Long>? = null
    private val stepsCacheLock = Any()
    @Volatile
    private var protectedCascadeIdsProvider: (() -> Set<String>)? = null
    private val stepsCacheStoredAtMs = HashMap<String, Long>()
    private val stepsMemoryCache = LinkedHashMap<String, List<CascadeStep>>(64, 0.75f, true)

    override fun setProtectedCascadeIdsProvider(provider: (() -> Set<String>)?) {
        protectedCascadeIdsProvider = provider
    }

    override fun trimInMemorySteps(protectedCascadeIds: Set<String>, maxEntries: Int) {
        val cap = maxEntries.coerceAtLeast(1)
        val protected = protectedCascadeIds + (protectedCascadeIdsProvider?.invoke().orEmpty())
        synchronized(stepsCacheLock) {
            pruneStepsMemoryLocked(protectedIds = protected, maxCount = cap)
        }
    }

    private fun pruneStepsMemoryLocked(protectedIds: Set<String>, maxCount: Int) {
        if (stepsMemoryCache.size <= maxCount) return
        val victims = stepsMemoryCache.keys.filter { it !in protectedIds }
        var overflow = stepsMemoryCache.size - maxCount
        for (cid in victims) {
            if (overflow <= 0) break
            stepsMemoryCache.remove(cid)
            stepsCacheStoredAtMs.remove(cid)
            overflow -= 1
        }
        // Only evict protected entries if still strictly above 2x cap under extreme load.
        val hardCap = maxCount * 2
        if (stepsMemoryCache.size > hardCap) {
            val iter = stepsMemoryCache.keys.iterator()
            while (stepsMemoryCache.size > hardCap && iter.hasNext()) {
                val k = iter.next()
                iter.remove()
                stepsCacheStoredAtMs.remove(k)
            }
        }
    }

    private fun lockFor(key: String): Mutex =
        fileLocks.computeIfAbsent(key) { Mutex() }

    fun writeText(fileName: String, content: String) {
        val target = resolveFile(fileName)
        target.parentFile?.mkdirs()
        val tempFile = File(target.parentFile, "${target.name}.tmp")
        tempFile.writeText(content, Charsets.UTF_8)
        if (!tempFile.renameTo(target)) {
            target.writeText(content, Charsets.UTF_8)
            tempFile.delete()
        }
    }

    fun readText(fileName: String): String? {
        val target = resolveFile(fileName)
        if (!target.exists() || !target.isFile) return null
        return runCatching { target.readText(Charsets.UTF_8) }.getOrNull()
    }

    fun delete(fileName: String): Boolean {
        val target = resolveFile(fileName)
        return if (target.exists()) target.delete() else false
    }

    override suspend fun loadAllHostShards(): List<HostProjectionShard> = withContext(Dispatchers.IO) {
        lockFor(FILE_HOST_SHARDS).withLock {
            val raw = readText(FILE_HOST_SHARDS) ?: return@withLock emptyList()
            runCatching { PlatformJson.decodeFromString<List<HostProjectionShard>>(raw) }
                .getOrDefault(emptyList())
                .sortedWith(
                    compareByDescending<HostProjectionShard> { it.updatedAtEpochMs }
                        .thenBy { it.hostKey },
                )
        }
    }

    override suspend fun saveHostShards(shards: List<HostProjectionShard>) {
        withContext(Dispatchers.IO) {
            lockFor(FILE_HOST_SHARDS).withLock {
                val existing = readText(FILE_HOST_SHARDS)?.let { raw ->
                    runCatching { PlatformJson.decodeFromString<List<HostProjectionShard>>(raw) }.getOrNull()
                }.orEmpty().associateBy { it.hostKey }.toMutableMap()

                for (shard in shards) {
                    existing[shard.hostKey] = shard
                }
                val sorted = existing.values.sortedWith(
                    compareByDescending<HostProjectionShard> { it.updatedAtEpochMs }
                        .thenBy { it.hostKey },
                )
                writeText(FILE_HOST_SHARDS, PlatformJson.encodeToString(sorted))
            }
        }
    }

    override suspend fun removeHostShard(hostKey: String) {
        val cleanKey = hostKey.trim()
        if (cleanKey.isEmpty()) return
        withContext(Dispatchers.IO) {
            lockFor(FILE_HOST_SHARDS).withLock {
                val existing = readText(FILE_HOST_SHARDS)?.let { raw ->
                    runCatching { PlatformJson.decodeFromString<List<HostProjectionShard>>(raw) }.getOrNull()
                }.orEmpty().associateBy { it.hostKey }.toMutableMap()
                if (existing.remove(cleanKey) != null) {
                    if (existing.isEmpty()) {
                        delete(FILE_HOST_SHARDS)
                    } else {
                        val sorted = existing.values.sortedWith(
                            compareByDescending<HostProjectionShard> { it.updatedAtEpochMs }
                                .thenBy { it.hostKey },
                        )
                        writeText(FILE_HOST_SHARDS, PlatformJson.encodeToString(sorted))
                    }
                }
            }
        }
    }

    override suspend fun loadKnownHosts(): List<RemoteHostInstance> = withContext(Dispatchers.IO) {
        lockFor(FILE_KNOWN_HOSTS).withLock {
            val raw = readText(FILE_KNOWN_HOSTS) ?: return@withLock emptyList()
            runCatching { PlatformJson.decodeFromString<List<RemoteHostInstance>>(raw) }
                .getOrDefault(emptyList())
        }
    }

    override suspend fun saveKnownHosts(hosts: List<RemoteHostInstance>) {
        withContext(Dispatchers.IO) {
            lockFor(FILE_KNOWN_HOSTS).withLock {
                writeText(FILE_KNOWN_HOSTS, PlatformJson.encodeToString(hosts))
            }
        }
    }

    override suspend fun loadSteps(cascadeId: String): List<CascadeStep> {
        val nowMs = System.currentTimeMillis()
        synchronized(stepsCacheLock) {
            val cached = stepsMemoryCache[cascadeId]
            if (cached != null) {
                val storedAt = stepsCacheStoredAtMs[cascadeId] ?: nowMs
                if (maxStepCacheAgeMs <= 0L || (nowMs - storedAt) <= maxStepCacheAgeMs) {
                    return cached
                }
                stepsMemoryCache.remove(cascadeId)
                stepsCacheStoredAtMs.remove(cascadeId)
            }
        }
        val fileName = stepsFileName(cascadeId)
        return withContext(Dispatchers.IO) {
            var expiredPurged = false
            val loaded = lockFor(fileName).withLock {
                synchronized(stepsCacheLock) {
                    val cached = stepsMemoryCache[cascadeId]
                    val storedAt = stepsCacheStoredAtMs[cascadeId] ?: nowMs
                    if (cached != null && (maxStepCacheAgeMs <= 0L || (nowMs - storedAt) <= maxStepCacheAgeMs)) {
                        return@withLock cached
                    }
                }
                val targetFile = resolveFile(fileName)
                if (targetFile.exists() && maxStepCacheAgeMs > 0L) {
                    val ageMs = System.currentTimeMillis() - targetFile.lastModified()
                    if (ageMs > maxStepCacheAgeMs) {
                        runCatching { targetFile.delete() }
                        expiredPurged = true
                        return@withLock emptyList()
                    }
                }
                val raw = readText(fileName) ?: return@withLock emptyList()
                val decoded = runCatching { PlatformJson.decodeFromString<List<CascadeStep>>(raw) }
                    .getOrDefault(emptyList())
                if (decoded.isNotEmpty()) {
                    val protected = protectedCascadeIdsProvider?.invoke().orEmpty() + cascadeId
                    synchronized(stepsCacheLock) {
                        stepsMemoryCache[cascadeId] = decoded
                        stepsCacheStoredAtMs[cascadeId] = System.currentTimeMillis()
                        pruneStepsMemoryLocked(protectedIds = protected, maxCount = MAX_CACHED_CONVERSATIONS)
                    }
                    runCatching { resolveFile(fileName).setLastModified(System.currentTimeMillis()) }
                }
                decoded
            }
            if (expiredPurged) {
                stepsPruneLock.withLock {
                    persistedStepFileBytesByName?.remove(fileName)
                }
            }
            loaded
        }
    }

    override fun peekCachedSteps(cascadeId: String): List<CascadeStep>? {
        if (cascadeId.isBlank()) return null
        return synchronized(stepsCacheLock) {
            stepsMemoryCache[cascadeId]?.takeIf { it.isNotEmpty() }
        }
    }

    override suspend fun saveSteps(cascadeId: String, steps: List<CascadeStep>) {
        val protected = protectedCascadeIdsProvider?.invoke().orEmpty() + cascadeId
        synchronized(stepsCacheLock) {
            stepsMemoryCache[cascadeId] = steps
            stepsCacheStoredAtMs[cascadeId] = System.currentTimeMillis()
            pruneStepsMemoryLocked(protectedIds = protected, maxCount = MAX_CACHED_CONVERSATIONS)
        }
        val fileName = stepsFileName(cascadeId)
        withContext(Dispatchers.IO) {
            // Serialize JSON off the caller thread to keep UI / Main threads zero-blocking.
            val encoded = PlatformJson.encodeToString(steps)
            val writtenBytes = encoded.toByteArray(Charsets.UTF_8).size.toLong()
            lockFor(fileName).withLock {
                writeText(fileName, encoded)
            }
            prunePersistedStepFilesIfNeeded(
                protectingFileName = fileName,
                writtenBytes = writtenBytes,
            )
        }
    }

    override suspend fun removeSteps(cascadeId: String) {
        if (cascadeId.isBlank()) return
        synchronized(stepsCacheLock) {
            stepsMemoryCache.remove(cascadeId)
        }
        val fileName = stepsFileName(cascadeId)
        withContext(Dispatchers.IO) {
            lockFor(fileName).withLock {
                delete(fileName)
            }
            stepsPruneLock.withLock {
                persistedStepFileBytesByName?.remove(fileName)
            }
        }
    }

    private suspend fun prunePersistedStepFilesIfNeeded(
        protectingFileName: String,
        writtenBytes: Long,
    ) {
        stepsPruneLock.withLock {
            val index = persistedStepFileBytesByName ?: buildPersistedStepFileIndex().also {
                persistedStepFileBytesByName = it
            }
            index[protectingFileName] = writtenBytes

            var totalBytes = 0L
            for (bytes in index.values) {
                totalBytes += bytes
            }
            var remainingCount = index.size
            if (remainingCount <= effectiveMaxPersistedStepFiles && totalBytes <= effectiveMaxPersistedStepsBytes) {
                return@withLock
            }

            // Over budget: scan disk once for authoritative modification timestamps and exact sizes.
            val files = projectionsDir.listFiles { file ->
                file.isFile && file.name.startsWith("steps_") && file.name.endsWith(".json")
            } ?: return@withLock
            val nowMs = System.currentTimeMillis()
            val survivingFiles = ArrayList<File>(files.size)
            val refreshed = HashMap<String, Long>(files.size)
            totalBytes = 0L
            for (file in files) {
                val isExpired = maxStepCacheAgeMs > 0L &&
                    file.name != protectingFileName &&
                    (nowMs - file.lastModified()) > maxStepCacheAgeMs
                if (isExpired && runCatching { file.delete() }.getOrDefault(false)) {
                    continue
                }
                val len = file.length()
                refreshed[file.name] = len
                totalBytes += len
                survivingFiles.add(file)
            }
            remainingCount = survivingFiles.size
            if (remainingCount <= effectiveMaxPersistedStepFiles && totalBytes <= effectiveMaxPersistedStepsBytes) {
                persistedStepFileBytesByName = refreshed
                return@withLock
            }

            val protectedFileNames = protectedCascadeIdsProvider?.invoke().orEmpty()
                .mapTo(HashSet()) { stepsFileName(it) }
            val sortedOldestFirst = survivingFiles.sortedWith(
                compareBy<File> { it.name in protectedFileNames }
                    .thenBy { it.lastModified() }
                    .thenBy { it.name },
            )
            for (file in sortedOldestFirst) {
                if (remainingCount <= effectiveMaxPersistedStepFiles && totalBytes <= effectiveMaxPersistedStepsBytes) {
                    break
                }
                if (file.name == protectingFileName) continue
                val fileBytes = file.length()
                if (runCatching { file.delete() }.getOrDefault(false)) {
                    remainingCount -= 1
                    totalBytes = (totalBytes - fileBytes).coerceAtLeast(0L)
                    refreshed.remove(file.name)
                }
            }
            persistedStepFileBytesByName = refreshed
        }
    }

    private fun buildPersistedStepFileIndex(): MutableMap<String, Long> {
        val files = projectionsDir.listFiles { file ->
            file.isFile && file.name.startsWith("steps_") && file.name.endsWith(".json")
        } ?: return HashMap()
        val index = HashMap<String, Long>(files.size)
        for (file in files) {
            index[file.name] = file.length()
        }
        return index
    }

    override suspend fun loadPendingOutbox(): List<DurableOutboxEntry> = withContext(Dispatchers.IO) {
        lockFor(FILE_PENDING_OUTBOX).withLock { readOutboxLocked() }
    }

    override suspend fun enqueueOutbox(entry: DurableOutboxEntry) = changeOutbox { queue ->
        if (queue.any { it.id == entry.id }) queue else queue + entry
    }

    override suspend fun enqueueOutboxFirst(entry: DurableOutboxEntry) = changeOutbox { queue ->
        listOf(entry) + queue.filterNot { it.id == entry.id }
    }

    override suspend fun updateOutbox(entry: DurableOutboxEntry) = changeOutbox { queue ->
        if (queue.any { it.id == entry.id }) queue.map { if (it.id == entry.id) entry else it } else queue + entry
    }

    override suspend fun removeOutbox(entryId: String) = changeOutbox { queue ->
        queue.filterNot { it.id == entryId }
    }

    override suspend fun loadFailedSends(): List<FailedSendRequest> = withContext(Dispatchers.IO) {
        lockFor(FILE_FAILED_SENDS).withLock { readFailedSendsLocked() }
    }

    override suspend fun saveFailedSend(request: FailedSendRequest) {
        if (request.cascadeId.isBlank()) return
        changeFailedSends { failed -> failed.filterNot { it.cascadeId == request.cascadeId } + request }
    }

    override suspend fun removeFailedSend(cascadeId: String) {
        if (cascadeId.isBlank()) return
        changeFailedSends { failed -> failed.filterNot { it.cascadeId == cascadeId } }
    }

    override suspend fun loadSkillInventories(): List<SkillInventory> = withContext(Dispatchers.IO) {
        lockFor(FILE_SKILL_LISTS).withLock { StoredSkillLists.read(readText(FILE_SKILL_LISTS)) }
    }

    override suspend fun saveSkillInventories(inventories: List<SkillInventory>) {
        withContext(Dispatchers.IO) {
            lockFor(FILE_SKILL_LISTS).withLock {
                if (inventories.isEmpty()) {
                    delete(FILE_SKILL_LISTS)
                } else {
                    writeText(FILE_SKILL_LISTS, StoredSkillLists.write(inventories))
                }
            }
        }
    }

    override suspend fun loadQueuedMessages(): List<QueuedMessageItem> = withContext(Dispatchers.IO) {
        lockFor(FILE_QUEUED_MESSAGES).withLock {
            val raw = readText(FILE_QUEUED_MESSAGES) ?: return@withLock emptyList()
            runCatching { PlatformJson.decodeFromString<List<QueuedMessageItem>>(raw) }
                .getOrDefault(emptyList())
        }
    }

    override suspend fun saveQueuedMessages(items: List<QueuedMessageItem>) {
        withContext(Dispatchers.IO) {
            lockFor(FILE_QUEUED_MESSAGES).withLock {
                if (items.isEmpty()) {
                    delete(FILE_QUEUED_MESSAGES)
                } else {
                    writeText(FILE_QUEUED_MESSAGES, PlatformJson.encodeToString(items))
                }
            }
        }
    }

    private suspend fun changeOutbox(change: (List<DurableOutboxEntry>) -> List<DurableOutboxEntry>) {
        withContext(Dispatchers.IO) {
            lockFor(FILE_PENDING_OUTBOX).withLock {
                val before = readOutboxLocked()
                val after = change(before)
                if (after != before) writeText(FILE_PENDING_OUTBOX, PlatformJson.encodeToString(after))
            }
        }
    }

    private suspend fun changeFailedSends(change: (List<FailedSendRequest>) -> List<FailedSendRequest>) {
        withContext(Dispatchers.IO) {
            lockFor(FILE_FAILED_SENDS).withLock {
                val before = readFailedSendsLocked()
                val after = change(before)
                if (after != before) writeText(FILE_FAILED_SENDS, PlatformJson.encodeToString(after))
            }
        }
    }

    private fun readOutboxLocked(): List<DurableOutboxEntry> =
        StoredOutbox.readMessages(readText(FILE_PENDING_OUTBOX).orEmpty()) { keepDamagedCopy(FILE_PENDING_OUTBOX, it) }

    private fun readFailedSendsLocked(): List<FailedSendRequest> =
        StoredOutbox.readFailedSends(readText(FILE_FAILED_SENDS).orEmpty()) { keepDamagedCopy(FILE_FAILED_SENDS, it) }

    private fun keepDamagedCopy(fileName: String, raw: String) {
        Log.w("AndroidProjectionStorage", "Some entries in $fileName could not be read; a copy was kept")
        writeText(StoredOutbox.damagedCopyName(fileName), raw)
    }

    override suspend fun clearAll() {
        synchronized(stepsCacheLock) {
            stepsMemoryCache.clear()
            stepsCacheStoredAtMs.clear()
        }
        withContext(Dispatchers.IO) {
            stepsPruneLock.withLock {
                lockFor("__clear_all__").withLock {
                    if (projectionsDir.exists()) {
                        projectionsDir.listFiles()?.forEach { file ->
                            runCatching { file.deleteRecursively() }
                        }
                    }
                }
                persistedStepFileBytesByName = null
                fileLocks.clear()
            }
        }
    }

    override suspend fun cacheStatsSnapshot(): dev.antigravity.shared.domain.ProjectionCacheStats {
        val inMem = synchronized(stepsCacheLock) { stepsMemoryCache.size }
        return withContext(Dispatchers.IO) {
            stepsPruneLock.withLock {
                val files = projectionsDir.listFiles()?.filter { it.isFile && it.name.startsWith("steps_") && it.name.endsWith(".json") }.orEmpty()
                val totalBytes = files.sumOf { it.length().coerceAtLeast(0L) }
                dev.antigravity.shared.domain.ProjectionCacheStats(
                    inMemoryStepSessions = inMem,
                    persistedStepSessions = files.size,
                    persistedStepBytes = totalBytes,
                )
            }
        }
    }

    override suspend fun clearLocalCachesOnly(): Long {
        synchronized(stepsCacheLock) {
            stepsMemoryCache.clear()
            stepsCacheStoredAtMs.clear()
        }
        return withContext(Dispatchers.IO) {
            stepsPruneLock.withLock {
                var reclaimed = 0L
                val stepFiles = projectionsDir.listFiles()?.filter {
                    it.isFile && it.name.startsWith("steps_") && it.name.endsWith(".json")
                }.orEmpty()
                for (file in stepFiles) {
                    reclaimed += file.length().coerceAtLeast(0L)
                    runCatching { file.delete() }
                }
                for (cacheFileName in listOf(FILE_HOST_SHARDS, FILE_SKILL_LISTS)) {
                    val f = resolveFile(cacheFileName)
                    if (f.isFile) {
                        reclaimed += f.length().coerceAtLeast(0L)
                        runCatching { f.delete() }
                    }
                }
                persistedStepFileBytesByName = null
                reclaimed
            }
        }
    }

    private fun resolveFile(rawName: String): File {
        val safeName = rawName
            .replace('/', '_')
            .replace('\\', '_')
            .replace("..", "_")
            .trim()
            .ifEmpty { "unnamed.json" }
        return File(projectionsDir, safeName)
    }

    private fun stepsFileName(cascadeId: String): String {
        val sanitized = cascadeId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return "steps_$sanitized.json"
    }

    companion object {
        private const val FILE_HOST_SHARDS = "host_shards.json"
        private const val FILE_KNOWN_HOSTS = "known_hosts.json"
        private const val FILE_PENDING_OUTBOX = "pending_outbox.json"
        private const val FILE_FAILED_SENDS = "failed_sends.json"
        private const val FILE_SKILL_LISTS = "skill_lists.json"
        private const val FILE_QUEUED_MESSAGES = "queued_messages.json"
        private const val MAX_CACHED_CONVERSATIONS = 48
        const val DEFAULT_MAX_PERSISTED_STEP_FILES = 80
        const val DEFAULT_MAX_PERSISTED_STEPS_BYTES = 40L * 1024L * 1024L
        const val DEFAULT_MAX_STEP_CACHE_AGE_MS = 7L * 24L * 60L * 60L * 1000L
    }
}

/**
 * Normalized payload extracted from an incoming Android `ACTION_SEND` / `ACTION_SEND_MULTIPLE` share intent.
 */
data class SharedIncomingPayload(
    val subject: String?,
    val text: String,
    val uris: List<String>,
    val mimeType: String?,
    /** Files left out because they are not offered as `content://` or belong to this app. */
    val refusedFileCount: Int = 0,
    /** Files left out because one message takes [AndroidSharePayloadParser.MAX_FILES]. */
    val extraFileCount: Int = 0,
)

/**
 * Safely extracts text, subject, MIME type, and attachment URIs from incoming Android Share intents.
 */
object AndroidSharePayloadParser {
    /** As many as the iPhone share sheet accepts: five pictures and five other files. */
    const val MAX_FILES = 10

    fun parse(context: Context, intent: Intent?): SharedIncomingPayload? {
        if (intent == null) return null
        val action = intent.action
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) {
            return null
        }

        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        var text = intent.getStringExtra(Intent.EXTRA_TEXT)
            ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            ?: ""

        val uris = LinkedHashSet<Uri>()

        if (action == Intent.ACTION_SEND) {
            val streamUri = runCatching {
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            }.getOrNull()
            if (streamUri != null) {
                uris.add(streamUri)
            }
        } else {
            val streamUris = runCatching {
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            }.getOrNull().orEmpty()
            uris.addAll(streamUris.filterNotNull())
        }

        val clipData = intent.clipData
        if (clipData != null) {
            for (i in 0 until clipData.itemCount) {
                val item = clipData.getItemAt(i)
                item.uri?.let { uris.add(it) }
                if (text.isBlank()) {
                    // Only real words: `coerceToText` would turn a picture into its `content://` address.
                    text = item.text?.toString().orEmpty()
                }
            }
        }

        val fromAnotherApp = uris.filter { isFromAnotherApp(context, it) }
        val accepted = fromAnotherApp.take(MAX_FILES)
        val mimeType = intent.type
            ?: accepted.firstOrNull()?.let { uri ->
                runCatching { context.contentResolver.getType(uri) }.getOrNull()
            }

        val cleanedText = text.trim()
        if (subject == null && cleanedText.isEmpty() && uris.isEmpty()) {
            return null
        }

        return SharedIncomingPayload(
            subject = subject,
            text = cleanedText,
            uris = accepted.map { it.toString() },
            mimeType = mimeType,
            refusedFileCount = uris.size - fromAnotherApp.size,
            extraFileCount = fromAnotherApp.size - accepted.size,
        )
    }

    /** Another app could name a file of this one and have it sent along, so only its own `content://` files count. */
    private fun isFromAnotherApp(context: Context, uri: Uri): Boolean {
        if (!uri.scheme.equals("content", ignoreCase = true)) return false
        // A work profile address has a user number in front: `content://10@authority/…`.
        val authority = uri.authority?.substringAfterLast('@')?.takeIf { it.isNotEmpty() } ?: return false
        val ownPackage = context.packageName
        if (authority == ownPackage || authority.startsWith("$ownPackage.")) return false
        val provider = runCatching { context.packageManager.resolveContentProvider(authority, 0) }.getOrNull()
        return provider?.packageName != ownPackage
    }
}

/**
 * Extracts Google Cloud Relay authentication cookies (`SAPISID`, `__Secure-1PAPISID`,
 * `__Secure-3PAPISID`, and sibling session cookies) from Android `WebView` [CookieManager].
 */
object CloudRelayCookieBridge {
    val DEFAULT_RELAY_URLS: List<String> = listOf(
        "https://google.com",
        "https://www.google.com",
        "https://accounts.google.com",
        "https://antigravity.google",
        "https://antigravity.google.com",
    )

    val REQUIRED_SAPISID_KEYS: Set<String> = setOf(
        "SAPISID",
        "__Secure-1PAPISID",
        "__Secure-3PAPISID",
    )

    fun urlsForHost(targetHost: String): List<String> {
        val raw = targetHost.trim().lowercase().ifEmpty { "antigravity.google.com" }
        val normalized = if (raw == "antigravity.google") "antigravity.google.com" else raw
        val urls = LinkedHashSet<String>(DEFAULT_RELAY_URLS)
        urls.add("https://$raw")
        urls.add("https://$normalized")
        return urls.toList()
    }

    fun extractAuthCookies(urls: List<String> = DEFAULT_RELAY_URLS): Map<String, String> {
        val cookieManager = runCatching { CookieManager.getInstance() }.getOrNull() ?: return emptyMap()
        val merged = linkedMapOf<String, String>()
        for (url in urls) {
            val rawHeader = runCatching { cookieManager.getCookie(url) }.getOrNull() ?: continue
            parseCookieHeader(rawHeader).forEach { (name, value) ->
                merged[name] = value
            }
        }
        return merged
    }

    fun extractSessionCookieHeader(urls: List<String> = DEFAULT_RELAY_URLS): String? {
        val cookies = extractAuthCookies(urls)
        if (cookies.keys.none { it in REQUIRED_SAPISID_KEYS }) {
            return null
        }
        val rawJoined = cookies.entries.joinToString("; ") { (k, v) -> "$k=$v" }
        return SapisidHashGenerator.sanitizeGoogleRelayCookieHeader(rawJoined).takeIf { it.isNotEmpty() }
    }

    fun extractSessionCookieHeaderForHost(targetHost: String): String? =
        extractSessionCookieHeader(urlsForHost(targetHost))

    fun applySetCookieHeaders(originUrl: String, setCookieHeaders: List<String>) {
        if (setCookieHeaders.isEmpty()) return
        val manager = runCatching { CookieManager.getInstance() }.getOrNull() ?: return
        val targetUrl = originUrl.trim().ifEmpty { SapisidHashGenerator.DEFAULT_ORIGIN }
        val expanded = setCookieHeaders.flatMap(SapisidHashGenerator::splitFoldedSetCookieHeader)
        for (header in expanded) {
            if (header.isNotBlank()) {
                runCatching { manager.setCookie(targetUrl, header) }
            }
        }
        runCatching { manager.flush() }
    }

    fun sanitizeUserAgentForGoogleOAuth(rawUserAgent: String?): String {
        val base = rawUserAgent?.trim().orEmpty()
        if (base.isEmpty()) {
            return defaultAndroidChromeUserAgent()
        }
        return base
            .replace("; wv)", ")")
            .replace(" wv)", ")")
            .replace(Regex("Version/[0-9.]+\\s*"), "")
    }

    fun defaultAndroidChromeUserAgent(): String {
        val release = android.os.Build.VERSION.RELEASE?.takeIf { it.isNotBlank() } ?: "15"
        val model = android.os.Build.MODEL?.takeIf { it.isNotBlank() } ?: "Pixel 9"
        return "Mozilla/5.0 (Linux; Android $release; $model) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }

    fun extractSapisidToken(urls: List<String> = DEFAULT_RELAY_URLS): String? {
        val cookies = extractAuthCookies(urls)
        return cookies["__Secure-3PAPISID"]
            ?: cookies["__Secure-1PAPISID"]
            ?: cookies["SAPISID"]
    }

    fun hasRequiredAuthCookies(cookieHeader: String?): Boolean {
        if (cookieHeader.isNullOrBlank()) return false
        val parsed = parseCookieHeader(cookieHeader)
        return parsed.keys.any { it in REQUIRED_SAPISID_KEYS }
    }

    fun clearGoogleCookies(onComplete: (() -> Unit)? = null) {
        val manager = runCatching { CookieManager.getInstance() }.getOrNull()
        if (manager == null) {
            onComplete?.invoke()
            return
        }
        val dispatched = runCatching {
            manager.removeAllCookies {
                runCatching { manager.flush() }
                onComplete?.invoke()
            }
            true
        }.getOrDefault(false)
        if (!dispatched) {
            onComplete?.invoke()
        }
    }

    internal fun parseCookieHeader(rawHeader: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        rawHeader.split(';').forEach { segment ->
            val trimmed = segment.trim()
            val eqIdx = trimmed.indexOf('=')
            if (eqIdx > 0) {
                val name = trimmed.substring(0, eqIdx).trim()
                val value = trimmed.substring(eqIdx + 1).trim()
                if (name.isNotEmpty() && value.isNotEmpty()) {
                    result[name] = value
                }
            }
        }
        return result
    }
}

/**
 * On-demand, zero-idle-memory offscreen Android `WebView` session renewer with 1:1 parity against
 * iOS `CloudRelayHeadlessSessionRenewer`.
 *
 * Reuses Android's persistent `CookieManager` (including `accounts.google.com` SSO cookies) to
 * silently load `antigravity.google.com` so Google's native `accounts.google.com/RotateCookies`
 * flow mints fresh `__Secure-1PSIDTS` / `SIDCC` cookies, then immediately destroys the `WebView`.
 */
class AndroidHeadlessCookieRenewer(
    context: Context,
) {
    private val appContext: Context = context.applicationContext
    private val renewalMutex = Mutex()

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun renewSession(
        originUrl: String,
        reason: String,
    ): SilentCookieRenewalResult {
        if (isInteractiveSignInActive()) {
            runCatching {
                Log.d(TAG, "Skipping headless WebView renewal reason=$reason (interactive sign-in active)")
            }
            return SilentCookieRenewalResult(
                requiresInteractiveSignIn = true,
                failureReason = "interactive-signin-active",
            )
        }
        return renewalMutex.withLock {
        if (isInteractiveSignInActive()) {
            return@withLock SilentCookieRenewalResult(
                requiresInteractiveSignIn = true,
                failureReason = "interactive-signin-active",
            )
        }
        val normalizedOrigin = SapisidHashGenerator.normalizeOrigin(originUrl)
        val startUrl = "${normalizedOrigin.trimEnd('/')}/"
        val targetHost = runCatching { Uri.parse(startUrl).host }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: "antigravity.google.com"
        val resultDeferred = CompletableDeferred<SilentCookieRenewalResult>()
        activeRenewalDeferred.set(resultDeferred)
        val mainHandler = Handler(Looper.getMainLooper())
        var webView: WebView? = null
        var postLoadRunnable: Runnable? = null
        var interactiveRunnable: Runnable? = null

        fun cancelPendingRunnables() {
            postLoadRunnable?.let { mainHandler.removeCallbacks(it) }
            postLoadRunnable = null
            interactiveRunnable?.let { mainHandler.removeCallbacks(it) }
            interactiveRunnable = null
        }

        fun completeOnce(outcome: SilentCookieRenewalResult) {
            cancelPendingRunnables()
            resultDeferred.complete(outcome)
        }

        try {
            withContext(Dispatchers.Main.immediate) {
                var verifiedApiKey: String? = null
                var fallbackApiKey: String? = null
                var capturedAuthUser: String? = null
                var latestUrl: String = startUrl

                val wv = WebView(appContext)
                webView = wv
                wv.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    @Suppress("DEPRECATION")
                    allowFileAccessFromFileURLs = false
                    @Suppress("DEPRECATION")
                    allowUniversalAccessFromFileURLs = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    userAgentString = CloudRelayCookieBridge.sanitizeUserAgentForGoogleOAuth(userAgentString)
                }
                val cookieManager = runCatching { CookieManager.getInstance() }.getOrNull()
                runCatching {
                    cookieManager?.setAcceptCookie(true)
                    cookieManager?.setAcceptThirdPartyCookies(wv, true)
                }

                fun extractFreshCookiesAndComplete(explicitKey: String? = null) {
                    runCatching { cookieManager?.flush() }
                    val host = runCatching { Uri.parse(latestUrl).host }.getOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?: targetHost
                    val freshCookie = CloudRelayCookieBridge.extractSessionCookieHeaderForHost(host)
                    if (!freshCookie.isNullOrBlank()) {
                        val parsed = RemoteHostInstance.parseRemoteControlTarget(latestUrl)
                        val isLoopback = SapisidHashGenerator.isLoopbackOrigin(latestUrl)
                        val emittedKey = explicitKey ?: verifiedApiKey ?: if (isLoopback) fallbackApiKey else null
                        completeOnce(
                            SilentCookieRenewalResult(
                                cookieHeader = freshCookie,
                                relayApiKey = emittedKey,
                                authUser = capturedAuthUser ?: parsed?.authUser,
                                requiresInteractiveSignIn = false,
                            ),
                        )
                    } else {
                        completeOnce(
                            SilentCookieRenewalResult(
                                requiresInteractiveSignIn = true,
                                failureReason = "no-cookies-after-load",
                            ),
                        )
                    }
                }

                val bridge = object {
                    @JavascriptInterface
                    fun onSignal(kind: String?, apiKey: String?, authUser: String?) {
                        val cleanKind = kind?.trim().orEmpty()
                        val cleanUser = authUser?.trim().orEmpty()
                        val cleanKey = apiKey?.trim().orEmpty()
                        mainHandler.post {
                            if (resultDeferred.isCompleted) return@post
                            val liveWebUrl = wv.url
                            if (!CloudRelayWebNavigationPolicy.isTrustedRelayBridgeUrl(liveWebUrl)) {
                                return@post
                            }
                            if (cleanUser.isNotEmpty()) {
                                capturedAuthUser = cleanUser
                            }
                            if (cleanKey.length in 8..128) {
                                val extracted = SapisidHashGenerator.extractWebApiKey(cleanKey) ?: cleanKey
                                val isLoopback = SapisidHashGenerator.isLoopbackOrigin(liveWebUrl ?: latestUrl)
                                if (isLoopback || SapisidHashGenerator.isPlausibleGoogleApiKey(extracted)) {
                                    if (cleanKind == "apiServiceKey" || cleanKind == "apiServiceVerified") {
                                        verifiedApiKey = extracted
                                    } else if (fallbackApiKey == null) {
                                        fallbackApiKey = extracted
                                    }
                                }
                            }
                            if (cleanKind == "apiServiceVerified") {
                                cancelPendingRunnables()
                                val verifiedRunnable = Runnable {
                                    if (!resultDeferred.isCompleted) {
                                        extractFreshCookiesAndComplete()
                                    }
                                }
                                postLoadRunnable = verifiedRunnable
                                mainHandler.postDelayed(verifiedRunnable, 150L)
                            }
                        }
                    }
                }
                wv.addJavascriptInterface(bridge, JS_BRIDGE_NAME)

                wv.webViewClient = object : WebViewClient() {
                    private var lastIntentFallbackUrl: String? = null

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        val rawUrl = request?.url?.toString()
                        val isMainFrame = request?.isForMainFrame ?: true
                        return when (
                            val decision = CloudRelayWebNavigationPolicy.decide(
                                rawUrl = rawUrl,
                                isMainFrame = isMainFrame,
                            )
                        ) {
                            CloudRelayWebNavigationPolicy.Decision.Allow -> false
                            CloudRelayWebNavigationPolicy.Decision.Block -> true
                            is CloudRelayWebNavigationPolicy.Decision.LoadFallbackUrl -> {
                                if (lastIntentFallbackUrl != decision.url) {
                                    lastIntentFallbackUrl = decision.url
                                    view?.loadUrl(decision.url)
                                }
                                true
                            }
                        }
                    }

                    override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                        if (!url.isNullOrBlank()) {
                            latestUrl = url
                            val host = runCatching { Uri.parse(url).host }.getOrNull()?.lowercase().orEmpty()
                            if (RemoteHostInstance.isAntigravityRelayHost(host)) {
                                interactiveRunnable?.let { mainHandler.removeCallbacks(it) }
                                interactiveRunnable = null
                                runCatching { view?.evaluateJavascript(HEADLESS_API_KEY_HOOK_JS, null) }
                            }
                        }
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        if (resultDeferred.isCompleted) return
                        val resolvedUrl = url?.takeIf { it.isNotBlank() } ?: latestUrl
                        latestUrl = resolvedUrl
                        val host = runCatching { Uri.parse(resolvedUrl).host }.getOrNull()?.lowercase().orEmpty()
                        if (RemoteHostInstance.isAntigravityRelayHost(host)) {
                            interactiveRunnable?.let { mainHandler.removeCallbacks(it) }
                            interactiveRunnable = null
                            runCatching { view?.evaluateJavascript(HEADLESS_API_KEY_HOOK_JS, null) }
                            postLoadRunnable?.let { mainHandler.removeCallbacks(it) }
                            val grace = Runnable {
                                if (resultDeferred.isCompleted) return@Runnable
                                runCatching {
                                    view?.evaluateJavascript(HEADLESS_DOM_KEY_INSPECT_JS) { raw ->
                                        val unquoted = raw?.trim()?.trim('"')?.takeIf {
                                            it.isNotEmpty() && !it.equals("null", ignoreCase = true)
                                        }
                                        val isLoopback = SapisidHashGenerator.isLoopbackOrigin(latestUrl)
                                        val isHighConfidence = unquoted?.startsWith("hi:") == true
                                        val payload = unquoted?.removePrefix("hi:")?.removePrefix("lo:")?.trim()
                                        val domKey = if (payload != null && payload.isNotEmpty() && (isHighConfidence || isLoopback)) {
                                            SapisidHashGenerator.extractWebApiKey(payload) ?: payload
                                        } else {
                                            null
                                        }
                                        extractFreshCookiesAndComplete(explicitKey = verifiedApiKey ?: domKey)
                                    }
                                }.onFailure {
                                    extractFreshCookiesAndComplete()
                                }
                            }
                            postLoadRunnable = grace
                            mainHandler.postDelayed(grace, 3_500L)
                        } else if (isInteractiveGoogleSignInUrl(resolvedUrl)) {
                            postLoadRunnable?.let { mainHandler.removeCallbacks(it) }
                            postLoadRunnable = null
                            interactiveRunnable?.let { mainHandler.removeCallbacks(it) }
                            val signInCheck = Runnable {
                                if (resultDeferred.isCompleted) return@Runnable
                                val settledHost = runCatching { Uri.parse(latestUrl).host }.getOrNull()?.lowercase().orEmpty()
                                if (!RemoteHostInstance.isAntigravityRelayHost(settledHost)) {
                                    completeOnce(
                                        SilentCookieRenewalResult(
                                            requiresInteractiveSignIn = true,
                                            failureReason = "interactive-signin-required",
                                        ),
                                    )
                                }
                            }
                            interactiveRunnable = signInCheck
                            mainHandler.postDelayed(signInCheck, 1_800L)
                        }
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?,
                    ) {
                        if (request?.isForMainFrame == true && !resultDeferred.isCompleted) {
                            completeOnce(
                                SilentCookieRenewalResult(
                                    requiresInteractiveSignIn = false,
                                    failureReason = "webview-error-${error?.errorCode ?: -1}",
                                ),
                            )
                        }
                    }
                }

                runCatching {
                    Log.d(TAG, "Starting headless WebView renewal reason=$reason host=$targetHost")
                }
                wv.loadUrl(startUrl)
            }

            withTimeoutOrNull(12_000L) {
                resultDeferred.await()
            } ?: run {
                val finalCookies = CloudRelayCookieBridge.extractSessionCookieHeaderForHost(targetHost)
                val settledHost = runCatching {
                    withContext(Dispatchers.Main.immediate) { webView?.url }
                }.getOrNull()
                if (settledHost != null && isInteractiveGoogleSignInUrl(settledHost)) {
                    SilentCookieRenewalResult(
                        requiresInteractiveSignIn = true,
                        failureReason = "interactive-signin-timeout",
                    )
                } else if (!finalCookies.isNullOrBlank() &&
                    settledHost != null &&
                    RemoteHostInstance.isAntigravityRelayHost(
                        runCatching { Uri.parse(settledHost).host }.getOrNull()?.lowercase().orEmpty(),
                    )
                ) {
                    SilentCookieRenewalResult(
                        cookieHeader = finalCookies,
                        requiresInteractiveSignIn = false,
                    )
                } else {
                    SilentCookieRenewalResult(
                        requiresInteractiveSignIn = false,
                        failureReason = "timeout",
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            SilentCookieRenewalResult(
                requiresInteractiveSignIn = false,
                failureReason = "webview-unavailable:${t::class.simpleName}",
            )
        } finally {
            activeRenewalDeferred.compareAndSet(resultDeferred, null)
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                cancelPendingRunnables()
                webView?.let { wv ->
                    runCatching { wv.stopLoading() }
                    runCatching { wv.removeJavascriptInterface(JS_BRIDGE_NAME) }
                    runCatching { wv.webViewClient = WebViewClient() }
                    runCatching { wv.destroy() }
                }
                webView = null
                runCatching { CookieManager.getInstance().flush() }
            }
        }
        }
    }

    companion object {
        private const val TAG = "CloudRelayHeadlessRenew"
        private const val JS_BRIDGE_NAME = "AntigravityHeadlessBridge"
        private val interactiveSignInCount = AtomicInteger(0)
        private val activeRenewalDeferred = AtomicReference<CompletableDeferred<SilentCookieRenewalResult>?>(null)

        fun beginInteractiveSignIn() {
            interactiveSignInCount.incrementAndGet()
            activeRenewalDeferred.get()?.complete(
                SilentCookieRenewalResult(
                    requiresInteractiveSignIn = true,
                    failureReason = "interactive-signin-active",
                ),
            )
        }

        fun endInteractiveSignIn() {
            interactiveSignInCount.updateAndGet { current -> (current - 1).coerceAtLeast(0) }
        }

        fun isInteractiveSignInActive(): Boolean = interactiveSignInCount.get() > 0

        fun isInteractiveGoogleSignInUrl(rawUrl: String): Boolean {
            val uri = runCatching { Uri.parse(rawUrl) }.getOrNull() ?: return false
            val host = uri.host?.lowercase().orEmpty()
            if (host != "accounts.google.com" && !host.endsWith(".accounts.google.com")) {
                return false
            }
            val path = uri.path?.lowercase().orEmpty()
            if (path.contains("checkcookie") || path.contains("rotatecookies")) {
                return false
            }
            return true
        }

        private const val HEADLESS_API_KEY_HOOK_JS: String = """
            (function() {
              if (window.__agHeadlessHookInstalled) { return; }
              window.__agHeadlessHookInstalled = true;
              function isAllowedRelayFallbackUrl(rawUrl) {
                if (!rawUrl || typeof rawUrl !== 'string') { return false; }
                var lower = rawUrl.toLowerCase();
                if (lower.indexOf('firebase') !== -1
                  || lower.indexOf('fcmregistrations') !== -1
                  || lower.indexOf('feedback-pa') !== -1
                  || lower.indexOf('play.google.com') !== -1
                  || lower.indexOf('ogs.google.com') !== -1
                  || lower.indexOf('ogads-pa') !== -1
                  || lower.indexOf('waa-pa') !== -1
                  || lower.indexOf('people-pa') !== -1
                  || lower.indexOf('notifications-pa') !== -1
                  || lower.indexOf('addons-pa') !== -1
                  || lower.indexOf('appsgrowthpromo-pa') !== -1
                  || lower.indexOf('accounts.google.com') !== -1
                  || lower.indexOf('apis.google.com') !== -1
                  || lower.indexOf('csp.withgoogle.com') !== -1) {
                  return false;
                }
                try {
                  var parsed = new URL(rawUrl, window.location.href);
                  var host = (parsed.hostname || '').toLowerCase();
                  return host === 'antigravity.google.com'
                    || host === 'antigravity.google'
                    || host.endsWith('.antigravity.google.com')
                    || host.endsWith('.antigravity.google')
                    || host === 'aicode.clients6.google.com'
                    || host === 'aicode.googleapis.com'
                    || host === 'staging-aicode-googleapis.sandbox.google.com'
                    || host === 'autopush-aicode-googleapis.sandbox.google.com'
                    || host === '127.0.0.1'
                    || host === 'localhost';
                } catch (_) {
                  return rawUrl.charAt(0) === '/';
                }
              }
              function isApiServiceUrl(rawUrl) {
                if (!isAllowedRelayFallbackUrl(rawUrl)) { return false; }
                var lower = rawUrl.toLowerCase();
                if (lower.indexOf('devtools_jetski_boq_api_proto') !== -1
                  || lower.indexOf('apiservice/listinstances') !== -1
                  || lower.indexOf('apiservice/proxycommand') !== -1
                  || lower.indexOf('jetskiremoteagentproxyservice') !== -1) {
                  return true;
                }
                if (lower.indexOf('/${'$'}rpc/') !== -1 || lower.indexOf('/%24rpc/') !== -1) {
                  return lower.indexOf('feedback') === -1
                    && lower.indexOf('onebar') === -1
                    && lower.indexOf('people') === -1
                    && lower.indexOf('notifications') === -1
                    && lower.indexOf('clearcut') === -1
                    && lower.indexOf('logservice') === -1;
                }
                return false;
              }
              function extractQueryKey(rawUrl) {
                if (!rawUrl || typeof rawUrl !== 'string') { return ''; }
                var m = rawUrl.match(/[?&]key=([A-Za-z0-9_.-]{16,128})/i);
                return m && m[1] ? m[1] : '';
              }
              function postSignal(kind, apiKey, authUser) {
                try {
                  if (window.$JS_BRIDGE_NAME && typeof window.$JS_BRIDGE_NAME.onSignal === 'function') {
                    window.$JS_BRIDGE_NAME.onSignal(kind || '', apiKey || '', authUser || '');
                  }
                } catch (_) {}
              }
              function extractHeader(headers, targetLower) {
                if (!headers) { return ''; }
                try {
                  if (typeof headers.get === 'function') {
                    var direct = headers.get(targetLower);
                    if (direct) { return String(direct); }
                  }
                  if (Array.isArray(headers)) {
                    for (var i = 0; i < headers.length; i++) {
                      var pair = headers[i];
                      if (Array.isArray(pair) && pair.length >= 2 && String(pair[0]).toLowerCase() === targetLower) {
                        return String(pair[1]);
                      }
                    }
                  } else if (typeof headers === 'object') {
                    var keys = Object.keys(headers);
                    for (var j = 0; j < keys.length; j++) {
                      if (keys[j].toLowerCase() === targetLower) {
                        return String(headers[keys[j]]);
                      }
                    }
                  }
                } catch (_) {}
                return '';
              }
              var origOpen = XMLHttpRequest.prototype.open;
              if (typeof origOpen === 'function') {
                XMLHttpRequest.prototype.open = function(method, url) {
                  try {
                    this.__agReqUrl = (typeof url === 'string') ? url : String(url || '');
                    this.__agReqHeaders = {};
                  } catch (_) {}
                  return origOpen.apply(this, arguments);
                };
              }
              var origSetHeader = XMLHttpRequest.prototype.setRequestHeader;
              if (typeof origSetHeader === 'function') {
                XMLHttpRequest.prototype.setRequestHeader = function(name, value) {
                  try {
                    if (typeof name === 'string') {
                      var lowerName = name.toLowerCase();
                      if (!this.__agReqHeaders) { this.__agReqHeaders = {}; }
                      this.__agReqHeaders[lowerName] = String(value);
                      if (lowerName === 'x-goog-api-key' && isApiServiceUrl(this.__agReqUrl || '')) {
                        postSignal('apiServiceKey', String(value), this.__agReqHeaders['x-goog-authuser'] || '');
                      }
                    }
                  } catch (_) {}
                  return origSetHeader.apply(this, arguments);
                };
              }
              var origSend = XMLHttpRequest.prototype.send;
              if (typeof origSend === 'function') {
                XMLHttpRequest.prototype.send = function() {
                  try {
                    var reqUrl = this.__agReqUrl || '';
                    if (isApiServiceUrl(reqUrl)) {
                      var hdrs = this.__agReqHeaders || {};
                      var xhrKey = hdrs['x-goog-api-key'] || extractQueryKey(reqUrl);
                      if (xhrKey) {
                        postSignal('apiServiceKey', xhrKey, hdrs['x-goog-authuser'] || '');
                      }
                      this.addEventListener('load', function() {
                        if (this.status >= 200 && this.status < 300) {
                          var h = this.__agReqHeaders || {};
                          var verifiedKey = h['x-goog-api-key'] || extractQueryKey(this.__agReqUrl || '') || '';
                          postSignal('apiServiceVerified', verifiedKey, h['x-goog-authuser'] || '');
                        }
                      });
                    }
                  } catch (_) {}
                  return origSend.apply(this, arguments);
                };
              }
              if (typeof window.fetch === 'function') {
                var origFetch = window.fetch;
                window.fetch = function(input, init) {
                  var reqUrl = '';
                  var apiKey = '';
                  var authUser = '';
                  try {
                    reqUrl = (typeof input === 'string') ? input : ((input && input.url) ? String(input.url) : '');
                    if (init && init.headers) {
                      apiKey = extractHeader(init.headers, 'x-goog-api-key');
                      authUser = extractHeader(init.headers, 'x-goog-authuser');
                    }
                    if (!apiKey && input && typeof input === 'object' && input.headers) {
                      apiKey = extractHeader(input.headers, 'x-goog-api-key');
                      if (!authUser) { authUser = extractHeader(input.headers, 'x-goog-authuser'); }
                    }
                    if (!apiKey && isApiServiceUrl(reqUrl)) {
                      apiKey = extractQueryKey(reqUrl);
                    }
                    if (apiKey && isApiServiceUrl(reqUrl)) {
                      postSignal('apiServiceKey', apiKey, authUser);
                    }
                  } catch (_) {}
                  var promise = origFetch.apply(this, arguments);
                  if (isApiServiceUrl(reqUrl) && promise && typeof promise.then === 'function') {
                    promise.then(function(resp) {
                      if (resp && resp.status >= 200 && resp.status < 300) {
                        postSignal('apiServiceVerified', apiKey || '', authUser || '');
                      }
                    }, function() {});
                  }
                  return promise;
                };
              }
            })();
        """

        private const val HEADLESS_DOM_KEY_INSPECT_JS: String = """
            (function() {
              try {
                var meta = document.querySelector('meta[name="antigravity-relay-api-key"]');
                if (meta && meta.getAttribute('content')) { return 'hi:' + meta.getAttribute('content'); }
                var cfgPat = new RegExp("ConfigService\\.API_KEY\\s*=\\s*[\"'](AI" + "za[0-9A-Za-z_-]{35})[\"']", "i");
                var scripts = document.scripts || [];
                for (var s = 0; s < scripts.length && s < 24; s++) {
                  var txt = scripts[s] && scripts[s].textContent ? scripts[s].textContent : '';
                  if (txt.length > 0 && txt.length < 250000) {
                    var cm = txt.match(cfgPat);
                    if (cm && cm[1]) { return 'hi:' + cm[1]; }
                  }
                }
                var keyPattern = new RegExp("^AI" + "za[0-9A-Za-z_-]{35}$");
                var wiz = window.WIZ_global_data;
                if (wiz && typeof wiz === 'object') {
                  var priority = ['WIu0Nc', 'QrtxK', 'P10xbc', 'apiKey', 'api_key', 'webApiKey'];
                  for (var i = 0; i < priority.length; i++) {
                    var v = wiz[priority[i]];
                    if (typeof v === 'string' && keyPattern.test(v.trim())) { return 'lo:' + v.trim(); }
                  }
                }
              } catch (_) {}
              return '';
            })();
        """
    }
}

/**
 * Live [LiveCookieProvider] backed directly by Android `WebView` [CookieManager] so Google auth
 * cookies remain owned by the native browser Cookie Jar with rolling `SIDCC`/`PSIDTS` writeback
 * and on-demand headless `WebView` silent session renewal.
 */
class AndroidLiveCookieProvider(
    context: Context? = null,
) : LiveCookieProvider {
    private val headlessRenewer: AndroidHeadlessCookieRenewer? = context?.let { AndroidHeadlessCookieRenewer(it) }

    @Volatile
    private var cachedHeader: String? = null

    @Volatile
    private var earliestKnownExpiryEpochMs: Long? = null

    override suspend fun readCookieHeader(targetOrigin: String): String? = withContext(Dispatchers.IO) {
        val host = runCatching { Uri.parse(targetOrigin).host }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: "antigravity.google.com"
        val extracted = CloudRelayCookieBridge.extractSessionCookieHeaderForHost(host)
        if (!extracted.isNullOrEmpty()) {
            cachedHeader = extracted
            extracted
        } else {
            cachedHeader
        }
    }

    override suspend fun earliestAuthCookieExpiryEpochMs(targetOrigin: String): Long? =
        earliestKnownExpiryEpochMs

    override suspend fun applySetCookieHeaders(originUrl: String, setCookieHeaders: List<String>) {
        if (setCookieHeaders.isEmpty()) return
        val nowMs = System.currentTimeMillis()
        val updated = SapisidHashGenerator.applySetCookieHeaders(
            currentCookieHeader = cachedHeader.orEmpty(),
            setCookieHeaders = setCookieHeaders,
        )
        if (updated.isNotEmpty()) {
            cachedHeader = updated
        }
        val observedExpiry = SapisidHashGenerator.earliestAuthCookieExpiryEpochMs(
            setCookieHeaders = setCookieHeaders,
            nowEpochMs = nowMs,
        )
        if (observedExpiry != null) {
            val prev = earliestKnownExpiryEpochMs
            earliestKnownExpiryEpochMs = if (prev == null || prev <= nowMs) {
                observedExpiry
            } else {
                minOf(prev, observedExpiry)
            }
        }
        withContext(Dispatchers.IO) {
            CloudRelayCookieBridge.applySetCookieHeaders(originUrl, setCookieHeaders)
        }
    }

    override suspend fun renewSessionSilently(
        originUrl: String,
        reason: String,
    ): SilentCookieRenewalResult? {
        val outcome = headlessRenewer?.renewSession(originUrl, reason)
        val renewed = outcome?.cookieHeader?.trim()?.takeIf { it.isNotEmpty() }
        if (renewed != null) {
            cachedHeader = renewed
            val refreshedExpiry = outcome.earliestCookieExpiresAtEpochMs
            val nowMs = System.currentTimeMillis()
            val existingExpiry = earliestKnownExpiryEpochMs
            if (refreshedExpiry != null && refreshedExpiry > nowMs) {
                earliestKnownExpiryEpochMs = refreshedExpiry
            } else if (existingExpiry != null && existingExpiry <= nowMs + 60L * 60L * 1_000L) {
                earliestKnownExpiryEpochMs = null
            }
        }
        return outcome
    }

    override suspend fun clearCookies() {
        cachedHeader = null
        earliestKnownExpiryEpochMs = null
        withContext(Dispatchers.IO) {
            CloudRelayCookieBridge.clearGoogleCookies()
        }
    }
}
