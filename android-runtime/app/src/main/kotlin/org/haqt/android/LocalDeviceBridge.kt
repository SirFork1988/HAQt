package org.haqt.android

import android.content.Context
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
import io.music_assistant.sendspin.api.DeviceInfo
import io.music_assistant.sendspin.api.Endpoint
import io.music_assistant.sendspin.api.LocalPlayerConfig
import io.music_assistant.sendspin.api.PlayerEvent
import io.music_assistant.sendspin.api.PlayerState
import io.music_assistant.sendspin.api.SendspinDeps
import io.music_assistant.sendspin.api.SendspinKeyStore
import io.music_assistant.sendspin.api.WireVersion
import java.net.URI
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect

/** Foreground-only local player prototype, explicitly enabled by the user.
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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val config = MutableStateFlow<LocalPlayerConfig?>(null)
    private val sinkDispatcher = sendspinAudioDispatcher()
    private val client = HttpClient(OkHttp) {
        followRedirects = false // never forward a proxy token to a different origin
    }
    private val endpoint = URI(origin).also {
        require(it.scheme == "https" && it.host != null && it.userInfo == null && it.query == null && it.fragment == null && (it.path.isEmpty() || it.path == "/"))
    }
    private val player = SendspinPlayer(
        config,
        SendspinDeps(
            sink = AudioTrackSink(appContext, ElapsedRealtimeClock),
            decoders = AndroidDecoderFactory(),
            keyStore = EncryptedIdentityStore(appContext, origin),
            httpClient = client,
            online = connectivityOnline(appContext, scope),
            approvePairing = { proof -> withContext(Dispatchers.IO) { pairer.approve(proof) } },
            audioDispatcher = sinkDispatcher,
            deviceInfo = DeviceInfo(productName = "HAQt This Device", manufacturer = "HAQt", softwareVersion = "1.0-prototype"),
            clock = ElapsedRealtimeClock,
        ),
        scope,
    )
    private var closed = false
    private var lastId: String? = null
    private var lastStatus: String? = null

    init {
        scope.launch {
            player.state.collect { state ->
                if (closed) return@collect
                val id = (state as? PlayerState.Connected)?.playerId?.takeIf { it.isNotBlank() && it.length <= 180 }
                val status = when (state) {
                    is PlayerState.Connected -> if (id != null) "This Device connected" else "Waiting for player identity"
                    is PlayerState.Connecting -> "Connecting This Device"
                    is PlayerState.Reconnecting -> "Reconnecting This Device"
                    is PlayerState.Failed -> "This Device failed: " + state.cause.name
                    PlayerState.Disabled -> "This Device disabled"
                }
                if (lastStatus != status || lastId != id) {
                    lastStatus = status
                    lastId = id
                    listener.onStatus(status, id)
                }
            }
        }
        scope.launch {
            player.events.collect { event ->
                if (!closed && event == PlayerEvent.ServerRefreshNeeded) {
                    // A fresh SDK state/player list is needed after server remapping.
                    listener.onStatus("Refreshing This Device registration", lastId)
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
    }

    override fun close() {
        if (closed) return
        closed = true
        config.value = null
        player.hold(true)
        // Let the SDK cancel/drain its own jobs before closing the dedicated audio dispatcher.
        val job = scope.coroutineContext[Job]
        scope.cancel()
        CoroutineScope(Dispatchers.IO).launch {
            job?.join()
            client.close()
            sinkDispatcher.close()
        }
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
