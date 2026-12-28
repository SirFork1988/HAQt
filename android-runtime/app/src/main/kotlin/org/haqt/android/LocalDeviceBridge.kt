package org.haqt.android

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.music_assistant.sendspin.SendspinPlayer
import io.music_assistant.sendspin.android.AndroidDecoderFactory
import io.music_assistant.sendspin.android.AudioTrackSink
import io.music_assistant.sendspin.android.ElapsedRealtimeClock
import io.music_assistant.sendspin.android.connectivityOnline
import io.music_assistant.sendspin.android.sendspinAudioDispatcher
import io.music_assistant.sendspin.api.AudioCodec
import io.music_assistant.sendspin.api.AudioPhase
import io.music_assistant.sendspin.api.StopCause
import io.music_assistant.sendspin.api.DeviceInfo
import io.music_assistant.sendspin.api.Endpoint
import io.music_assistant.sendspin.api.LocalPlayerConfig
import io.music_assistant.sendspin.api.PlayerEvent
import io.music_assistant.sendspin.api.PlayerState
import io.music_assistant.sendspin.api.SendspinDeps
import io.music_assistant.sendspin.api.SendspinPlayer as SdkPlayer
import io.music_assistant.sendspin.api.SendspinKeyStore
import io.music_assistant.sendspin.api.WireVersion
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.EmptyCoroutineContext
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect

/** Local player owned by an explicitly enabled foreground mediaPlayback service.
 * The real player ID is supplied by the encrypted SDK, never manufactured.
 * No capture/source role, autoplay, or arbitrary playback commands.
 */
class LocalDeviceBridge(
    context: Context,
    origin: String,
    token: String,
    pairer: LocalDevice.Pairer,
    private val listener: LocalDevice.Listener,
) : LocalDevice {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val closed = AtomicBoolean(false)
    private val reported = AtomicBoolean(false)
    private val config = MutableStateFlow<LocalPlayerConfig?>(null)
    private var scope: CoroutineScope? = null
    private var sinkDispatcher: ExecutorCoroutineDispatcher? = null
    private var client: HttpClient? = null
    private var player: SdkPlayer? = null
    private var lastId: String? = null
    private var lastStatus: String? = null
    private var lastAudio = LocalDevice.AudioState.IDLE
    private var sinkProblem: LocalDevice.AudioState? = null
    private fun reportAudio(value: LocalDevice.AudioState) {
        if (closed.get() || lastAudio == value) return
        lastAudio = value
        try { listener.onAudioState(value) } catch (e: Exception) { LocalDeviceDiagnostics.failure("audio-state",e) }
    }

    private fun status(value: String, id: String?) {
        if (closed.get()) return
        try { listener.onStatus(value,id) }
        catch (e: Exception) { LocalDeviceDiagnostics.failure("ui-callback",e) }
        catch (e: LinkageError) { LocalDeviceDiagnostics.failure("ui-callback",e) }
    }
    private fun failed(stage: String, error: Throwable) {
        if (error is CancellationException || closed.get() || !reported.compareAndSet(false,true)) return
        // No raw exception messages or stacktrace can expose proxy auth, origin or user data.
        val report = LocalDeviceDiagnostics.failure(stage,error)
        close()
        mainHandler.post {
            try { listener.onStatus(report,null) }
            catch (e: Exception) { LocalDeviceDiagnostics.failure("ui-callback",e) }
            catch (e: LinkageError) { LocalDeviceDiagnostics.failure("ui-callback",e) }
        }
    }

    init {
        try {
            val endpoint = URI(origin).also {
                require(it.scheme == "https" && it.host != null && it.userInfo == null && it.query == null && it.fragment == null && (it.path.isEmpty() || it.path == "/"))
            }
            // Probe before allocating resources: kotlinx-coroutines-android supplies this dispatcher.
            // A missing provider now fails synchronously as a redacted startup diagnostic.
            val main = Dispatchers.Main.immediate
            main.isDispatchNeeded(EmptyCoroutineContext)
            val guard = CoroutineExceptionHandler { _, error -> failed("sdk-async",error) }
            val localScope = CoroutineScope(SupervisorJob() + main + guard).also { scope = it }
            val audio = sendspinAudioDispatcher().also { sinkDispatcher = it }
            val http = HttpClient(OkHttp) { followRedirects = false }.also { client = it }
            val sdk = SendspinPlayer(
                config,
                SendspinDeps(
                    sink = AudioTrackSink(appContext, ElapsedRealtimeClock),
                    decoders = AndroidDecoderFactory(),
                    keyStore = EncryptedIdentityStore(appContext, origin),
                    httpClient = http,
                    online = connectivityOnline(appContext, localScope),
                    approvePairing = { proof ->
                        try { withContext(Dispatchers.IO) { pairer.approve(proof) } }
                        catch (e: CancellationException) { throw e }
                        catch (e: Exception) {
                            val message=LocalDeviceDiagnostics.failure("pairing",e)
                            mainHandler.post { status(message,lastId) }
                            throw e
                        }
                    },
                    audioDispatcher = audio,
                    // MA classifies authenticated app players by their generic product category.
                    // Keep our actual manufacturer and display name; no official-app impersonation.
                    deviceInfo = DeviceInfo(productName = "Mobile Application", manufacturer = "HAQt", softwareVersion = "1.0-prototype"),
                    clock = ElapsedRealtimeClock,
                ),
                localScope,
            ).also { player = it }
            localScope.launch {
                sdk.state.collect { state ->
                    if (closed.get()) return@collect
                    val id = (state as? PlayerState.Connected)?.playerId?.takeIf { it.isNotBlank() && it.length <= 180 }
                    val message = when (state) {
                        is PlayerState.Connected -> if (id != null) "This Device connected" else "Waiting for player identity"
                        is PlayerState.Connecting -> "Connecting This Device"
                        is PlayerState.Reconnecting -> "Reconnecting This Device"
                        is PlayerState.Failed -> "This Device failed: " + state.cause.name
                        PlayerState.Disabled -> "This Device disabled"
                    }
                    val audio = when (state) {
                        is PlayerState.Connected -> state.audio
                        is PlayerState.Reconnecting -> state.audio
                        else -> null
                    }
                    if (audio != null) {
                        val phase = when {
                            audio.starved && audio.phase == AudioPhase.Playing -> LocalDevice.AudioState.BUFFERING
                            audio.phase == AudioPhase.Playing -> LocalDevice.AudioState.PLAYING
                            audio.phase == AudioPhase.Buffering -> LocalDevice.AudioState.BUFFERING
                            else -> sinkProblem ?: LocalDevice.AudioState.IDLE
                        }
                        reportAudio(phase)
                    } else reportAudio(if (state is PlayerState.Failed) LocalDevice.AudioState.FAILED else LocalDevice.AudioState.IDLE)
                    if (lastStatus != message || lastId != id) {
                        lastStatus = message
                        lastId = id
                        status(message, id)
                    }
                }
            }
            localScope.launch {
                sdk.events.collect { event ->
                    if (closed.get()) return@collect
                    when (event) {
                        PlayerEvent.ServerRefreshNeeded -> status("Refreshing This Device registration", lastId)
                        is PlayerEvent.PlaybackStarted -> { sinkProblem = null; reportAudio(LocalDevice.AudioState.PLAYING) }
                        is PlayerEvent.PlaybackStopped -> {
                            android.util.Log.i("HAQtLocalDevice", "SDK playback stopped: " + event.cause.name)
                            sinkProblem = when(event.cause) {
                                StopCause.FocusLost -> LocalDevice.AudioState.INTERRUPTED
                                StopCause.SinkFailed, StopCause.Starved -> LocalDevice.AudioState.FAILED
                                else -> null
                            }
                            reportAudio(sinkProblem ?: LocalDevice.AudioState.IDLE)
                        }
                        PlayerEvent.FocusRegained -> { sinkProblem = null; reportAudio(LocalDevice.AudioState.IDLE) }
                        else -> Unit
                    }
                }
            }
            config.value = LocalPlayerConfig(
                endpoint = Endpoint.WebSocket("wss://" + endpoint.rawAuthority + "/sendspin", WireVersion.SPEC_1_0, token),
                deviceName = "HAQt This Device",
                codecPreference = listOf(AudioCodec.OPUS, AudioCodec.FLAC),
                bufferSeconds = 5,
                userDelayMs = 0,
            )
        } catch (error: Throwable) {
            close()
            // Java reflection catches this as InvocationTargetException. Preserve the type only.
            throw error
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false,true)) return
        val localScope = scope
        val http = client
        val audio = sinkDispatcher
        try { config.value = null } catch (e: Exception) { LocalDeviceDiagnostics.failure("cleanup-config",e) }
        try { player?.hold(true) } catch (e: Throwable) { LocalDeviceDiagnostics.failure("cleanup-hold",e) }
        try { localScope?.cancel() } catch (e: Throwable) { LocalDeviceDiagnostics.failure("cleanup-scope",e) }
        // Do not delay UI teardown. The isolated cleanup scope itself never sends a command.
        CoroutineScope(Dispatchers.IO + CoroutineExceptionHandler { _, error ->
            LocalDeviceDiagnostics.failure("cleanup-async",error)
        }).launch {
            try { localScope?.coroutineContext?.get(Job)?.join() }
            finally {
                try { http?.close() } catch (e: Throwable) { LocalDeviceDiagnostics.failure("cleanup-http",e) }
                try { audio?.close() } catch (e: Throwable) { LocalDeviceDiagnostics.failure("cleanup-audio",e) }
            }
        }
        scope = null; client = null; sinkDispatcher = null; player = null
    }

}

/** Identity/trust secrets encrypted with a non-exportable Android Keystore AES key.
 * Origin-scoped storage prevents accidental identity sharing across servers.
 */
private class EncryptedIdentityStore(context: Context, origin: String) : SendspinKeyStore {
    private val prefs = context.getSharedPreferences("haqt_sendspin_identity", Context.MODE_PRIVATE)
    private val scopeKey = hash(origin)
    private fun hash(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    private fun name(key: String) = hash("$scopeKey:$key")
    private fun secret(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "haqt_sendspin_$scopeKey"
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
        }.generateKey()
    }
    override fun read(key: String): ByteArray? = runCatching {
        val raw = Base64.decode(prefs.getString(name(key), null) ?: return null, Base64.NO_WRAP)
        require(raw.size >= 12 + 16)
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, raw.copyOfRange(0, 12)))
            updateAAD(name(key).toByteArray(Charsets.UTF_8))
        }.doFinal(raw.copyOfRange(12, raw.size))
    }.getOrNull()
    override fun write(key: String, value: ByteArray) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, secret())
            updateAAD(name(key).toByteArray(Charsets.UTF_8))
        }
        require(cipher.iv.size == 12)
        check(prefs.edit().putString(name(key), Base64.encodeToString(cipher.iv + cipher.doFinal(value), Base64.NO_WRAP)).commit())
    }
    override fun delete(key: String) { prefs.edit().remove(name(key)).apply() }
}
