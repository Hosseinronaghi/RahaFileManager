package ir.raha.filemanager

import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.cert.Certificate
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import org.conscrypt.Conscrypt
import java.security.Security

class AdbDiagnostics : AbsAdbConnectionManager() {
    private val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private val alias = "raha-adb-v1"
    init {
        Security.insertProviderAt(Conscrypt.newProvider(), 1)
        if (!store.containsAlias(alias)) {
            KeyPairGenerator.getInstance("RSA", "AndroidKeyStore").apply {
                initialize(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(2048)
                    .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA1, KeyProperties.DIGEST_SHA256)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_PKCS1).build())
                generateKeyPair()
            }
        }
        setApi(Build.VERSION.SDK_INT)
    }
    override fun getPrivateKey(): PrivateKey = store.getKey(alias, null) as PrivateKey
    override fun getCertificate(): Certificate = store.getCertificate(alias)
    override fun getDeviceName(): String = "Raha File Manager"
    fun pairLocal(port: Int, code: String): Boolean {
        require(port in 1..65535 && code.matches(Regex("[0-9]{6}")))
        return pair("127.0.0.1", port, code)
    }
    fun connectLocal(port: Int): Boolean {
        require(port in 1..65535)
        return connect("127.0.0.1", port)
    }
    data class Entry(val name: String, val directory: Boolean)
    fun listFolder(path: String): List<Entry> {
        require(path == "/sdcard/Android/data" || path == "/sdcard/Android/obb" ||
            path.startsWith("/sdcard/Android/data/") || path.startsWith("/sdcard/Android/obb/"))
        require(path.split('/').none { it == "." || it == ".." } && !path.contains('\u0000'))
        val quoted = "'" + path.replace("'", "'\\''") + "'"
        val command = "cd $quoted && find . -mindepth 1 -maxdepth 1 -type d -print0 && printf '\\000' && find . -mindepth 1 -maxdepth 1 ! -type d -print0 && printf '\\000RAHA_OK\\000'"
        val bytes = openStream("shell:$command").use { stream ->
            val input = stream.openInputStream()
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                require(out.size() + n <= 8 * 1024 * 1024) { "Directory listing too large" }
                out.write(buffer, 0, n)
            }
            out.toString("UTF-8")
        }
        val parts = bytes.split('\u0000')
        check(parts.lastOrNull { it.isNotEmpty() } == "RAHA_OK") { "Cannot read directory" }
        val separator = parts.indexOf("")
        check(separator >= 0)
        return parts.take(separator).map { Entry(it.removePrefix("./"), true) } +
            parts.drop(separator + 1).takeWhile { it.isNotEmpty() }.map { Entry(it.removePrefix("./"), false) }
    }
    fun probe(): String = listOf("id", "ls -ld /sdcard/Android/data", "ls -ld /sdcard/Android/obb", "ls /sdcard/Android/data").joinToString("\n\n") { command ->
        openStream("shell:$command").use { stream ->
            val input = stream.openInputStream()
            val buffer = ByteArray(4096)
            val out = java.io.ByteArrayOutputStream()
            while (out.size() < 65536) {
                val n = input.read(buffer, 0, minOf(buffer.size, 65536 - out.size()))
                if (n < 0) break
                out.write(buffer, 0, n)
            }
            "$command\n${out.toString("UTF-8")}"
        }
    }
}
