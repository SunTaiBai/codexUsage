package cn.usage.pocket

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import io.github.yunhyok.usagering.data.NativeCodexBridgeNative as Bridge
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class AccountException(val reason: String): Exception()

/** Android Keystore protects a per-installation key used only by the Rust storage adapter. */
internal object Vault {
    private const val alias = "pocketQuota.session.v1"
    private fun ks() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun wrapped(c: Context) = AtomicFile(File(c.noBackupFilesDir, "session.key"))
    fun dir(c: Context) = File(c.noBackupFilesDir, "account")
    fun hasSession(c: Context) = File(dir(c),"account.pq").isFile
    fun unlock(c: Context): ByteArray {
        val file = wrapped(c)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val key = ks().getKey(alias,null) as? SecretKey
        if (file.baseFile.isFile) {
            checkNotNull(key)
            val data = file.readFully()
            check(data.size == 60)
            cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,data,0,12))
            return cipher.doFinal(data,12,data.size-12)
        }
        check(!hasSession(c))
        val wrapKey = key ?: KeyGenerator.getInstance("AES","AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
        val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
        cipher.init(Cipher.ENCRYPT_MODE,wrapKey)
        val data = cipher.iv + cipher.doFinal(raw)
        val stream = file.startWrite()
        try { stream.write(data); file.finishWrite(stream) }
        catch(e: Exception) { raw.fill(0); file.failWrite(stream); throw e }
        return raw
    }
    fun destroy(c: Context) {
        wrapped(c).delete()
        runCatching { ks().deleteEntry(alias) }
        dir(c).deleteRecursively()
    }
}

internal object Account {
    private var started=false
    private fun result(s: String?): JSONObject {
        val envelope = JSONObject(s ?: throw AccountException("JNI_ERROR"))
        if (!envelope.optBoolean("ok")) throw AccountException(envelope.optJSONObject("error")?.optString("code") ?: "JNI_ERROR")
        return envelope.getJSONObject("result")
    }
    private fun start(c: Context) {
        if (started) return
        if (!File(c.applicationInfo.nativeLibraryDir,"libusage_ring_codex.so").exists() &&
            android.os.Build.SUPPORTED_ABIS.none { it == "arm64-v8a" }) throw AccountException("NOT_NATIVE")
        val dir = Vault.dir(c).apply { mkdirs() }
        val raw = try { Vault.unlock(c) } catch(e: Exception){throw AccountException("VAULT")}
        try {
            val args=JSONObject().put("filesDir", dir.canonicalPath).put("schemaVersion",1)
            check(raw.size==32)
            val words=java.nio.ByteBuffer.wrap(raw).order(java.nio.ByteOrder.BIG_ENDIAN)
            result(Bridge.start(c.applicationContext,args.toString(),c.applicationContext.classLoader,
                words.long,words.long,words.long,words.long))
            started=true
        } catch(e: LinkageError){throw AccountException("JNI_ERROR")}
        finally { raw.fill(0) }
    }
    @Synchronized fun begin(c: Context): JSONObject { start(c); return result(Bridge.beginDeviceLogin("{}")) }
    @Synchronized fun poll() = result(Bridge.pollLogin("{}")).getString("status") == "authenticated"
    @Synchronized fun read(c: Context): JSONObject { start(c); return result(Bridge.readRateLimits("{}")) }
    @Synchronized fun usage(c: Context): JSONObject { start(c); return result(Bridge.readUsage("{}")) }
    @Synchronized fun models(c: Context): JSONObject { start(c); return result(Bridge.readModels("{}")) }
    @Synchronized fun clear(c: Context, logout: Boolean) {
        if (logout && Vault.hasSession(c)) runCatching { start(c); result(Bridge.logout("{}")) }
        if (started) runCatching { Bridge.shutdown("{}") }
        started=false
        Vault.destroy(c)
    }
}
