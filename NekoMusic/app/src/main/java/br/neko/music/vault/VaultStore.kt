package br.neko.music.vault

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

enum class VerifyResult { OK, WRONG, UNVERIFIABLE }

/**
 * Senha numérica do cofre "Segredos da Neko". O PIN NUNCA é guardado em texto puro:
 *  - grava-se só uma "etiqueta" HMAC-SHA256(salt + PIN) calculada com uma chave do Android Keystore (não exportável;
 *    por isso o arquivo de preferências sozinho não permite descobrir o PIN offline);
 *  - se o Keystore falhar neste aparelho, usa PBKDF2 com salt como alternativa.
 * O arquivo é excluído do backup automático (a chave do Keystore não acompanha o backup).
 * Esta versão ainda não protege conteúdo algum: só guarda e verifica a senha.
 */
object VaultStore {
    private const val PREFS = "neko_vault"
    private const val ALIAS = "neko_vault_hmac"
    const val MIN_LEN = 4
    const val MAX_LEN = 6

    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)

    fun hasPin(ctx: Context) = p(ctx).contains("tag")

    private fun ksKey(create: Boolean): SecretKey? {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (create) {
            ks.deleteEntry(ALIAS)
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore")
                .apply { init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN).build()) }.generateKey()
        }
        return ks.getKey(ALIAS, null) as? SecretKey
    }

    private fun hmacKs(key: SecretKey, salt: ByteArray, pin: String): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(key) }.doFinal(salt + pin.toByteArray(Charsets.UTF_8))

    private fun pbkdf2(salt: ByteArray, pin: String): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pin.toCharArray(), salt, 120_000, 256)).encoded

    /** Define (ou troca) a senha. [pin] deve ter de 4 a 6 dígitos. */
    fun setPin(ctx: Context, pin: String) {
        require(pin.length in MIN_LEN..MAX_LEN && pin.all { it.isDigit() })
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val (method, tag) = try {
            "ks" to hmacKs(ksKey(create = true)!!, salt, pin)
        } catch (e: Exception) { "pbkdf2" to pbkdf2(salt, pin) }
        p(ctx).edit().putString("salt", b64(salt)).putString("tag", b64(tag)).putString("method", method)
            .also { put(it, LockState()) }.apply()
    }

    fun verify(ctx: Context, pin: String): VerifyResult {
        val sp = p(ctx)
        val salt = sp.getString("salt", null)?.let(::unb64) ?: return VerifyResult.UNVERIFIABLE
        val tag = sp.getString("tag", null)?.let(::unb64) ?: return VerifyResult.UNVERIFIABLE
        val calc = try {
            if (sp.getString("method", "pbkdf2") == "ks") hmacKs(ksKey(create = false) ?: return VerifyResult.UNVERIFIABLE, salt, pin) else pbkdf2(salt, pin)
        } catch (e: Exception) { return VerifyResult.UNVERIFIABLE }
        return if (MessageDigest.isEqual(calc, tag)) { sp.edit().also { put(it, LockState()) }.apply(); VerifyResult.OK }
        else { registerFail(ctx); VerifyResult.WRONG }
    }

    private fun now() = SystemClock.elapsedRealtime()
    private fun boot(ctx: Context) = Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, 0)

    private fun put(e: SharedPreferences.Editor, s: LockState) {
        e.putInt("fails", s.fails).putInt("rounds", s.rounds).putLong("untilElapsed", s.untilElapsed).putInt("boot", s.boot).remove("lockedUntil")
    }

    private fun lockState(ctx: Context): LockState {
        val sp = p(ctx)
        val saved = LockState(sp.getInt("fails", 0), sp.getInt("rounds", 0), sp.getLong("untilElapsed", 0L), sp.getInt("boot", 0))
        val cur = LockPolicy.current(saved, now(), boot(ctx))
        if (cur != saved) sp.edit().also { put(it, cur) }.apply()
        return cur
    }

    private fun registerFail(ctx: Context) {
        val next = LockPolicy.onFail(lockState(ctx), now(), boot(ctx))
        p(ctx).edit().also { put(it, next) }.apply()
    }

    /** Milissegundos restantes de bloqueio temporário após várias tentativas erradas (0 = liberado). */
    fun lockRemainingMs(ctx: Context): Long = LockPolicy.remaining(lockState(ctx), now())

    /** Remove a senha. Só é oferecido quando a senha não pode mais ser verificada (cofre ainda sem conteúdo). */
    fun reset(ctx: Context) {
        p(ctx).edit().clear().apply()
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS) }
    }
}
