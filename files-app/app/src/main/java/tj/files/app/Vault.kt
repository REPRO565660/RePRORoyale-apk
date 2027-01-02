package tj.files.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Сейф: файлы шифруются AES-256, ключ защищён Android Keystore. Формат тот же, что в 1.0. */
class Vault(private val c: Context) {
    private val dir = File(c.filesDir, "vault").apply { mkdirs() }
    private val prefs = c.getSharedPreferences("vault", 0)
    private val meta = File(dir, "index.json")
    private val rnd = SecureRandom()

    val hasPin get() = prefs.contains("pin")

    private fun hash(pin: String): String {
        val salt = prefs.getString("salt", null) ?: Base64.encodeToString(ByteArray(16).also { rnd.nextBytes(it) }, 2).also { prefs.edit().putString("salt", it).apply() }
        var b = (salt + pin).toByteArray()
        repeat(20000) { b = MessageDigest.getInstance("SHA-256").digest(b) }
        return Base64.encodeToString(b, 2)
    }

    /** Сейф отперт. Проверяется здесь, а не только в интерфейсе. */
    @Volatile var open = false
    private fun need() = check(open) { "vaultLocked" }

    fun setPin(pin: String) {
        check(open || !hasPin) { "vaultLocked" }
        check(Regex("\\d{4}").matches(pin)) { "vaultPin" }
        prefs.edit().putString("pin", hash(pin)).remove("fails").remove("last").commit()
        open = true
    }

    /** Сколько секунд ждать после ошибок: пятая подряд — 30 с, дальше каждый раз вдвое дольше, но не больше часа. */
    fun wait(now: Long = System.currentTimeMillis()): Int {
        val n = prefs.getInt("fails", 0)
        if (n < 5) return 0
        val all = (30L shl (n - 5).coerceAtMost(7)).coerceAtMost(3600) * 1000
        // Если часы перевели назад, ждём весь срок заново.
        val gone = (now - prefs.getLong("last", 0)).let { if (it < 0) { prefs.edit().putLong("last", now).commit(); 0 } else it }
        return ((all - gone + 999) / 1000).toInt().coerceAtLeast(0)
    }

    @Synchronized fun check(pin: String, now: Long = System.currentTimeMillis()): Boolean {
        wait(now).let { check(it == 0) { "pinWait:$it" } }
        if (!hasPin) return false
        // Попытку записываем до проверки: закрыть программу, чтобы сбросить счёт, не получится.
        prefs.edit().putInt("fails", prefs.getInt("fails", 0) + 1).putLong("last", now).commit()
        if (prefs.getString("pin", "") != hash(pin)) return false
        prefs.edit().remove("fails").remove("last").commit()
        open = true
        return true
    }

    private val key: SecretKey by lazy {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!ks.containsAlias("fm_vault")) KeyGenerator.getInstance("AES", "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("fm_vault", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes("GCM").setEncryptionPaddings("NoPadding").setKeySize(256).build())
        }.generateKey()
        val master = ks.getKey("fm_vault", null) as SecretKey
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val saved = prefs.getString("dk", null)
        if (saved == null) {
            val dk = ByteArray(32).also { rnd.nextBytes(it) }
            cipher.init(Cipher.ENCRYPT_MODE, master)
            check(prefs.edit().putString("dk", Base64.encodeToString(cipher.iv + cipher.doFinal(dk), 2)).commit()) { "Не удалось сохранить ключ" }
            SecretKeySpec(dk, "AES")
        } else {
            val b = Base64.decode(saved, 2)
            cipher.init(Cipher.DECRYPT_MODE, master, GCMParameterSpec(128, b, 0, 12))
            SecretKeySpec(cipher.doFinal(b, 12, b.size - 12), "AES")
        }
    }

    fun items(): JSONArray { need(); return list() }

    @Synchronized private fun list(): JSONArray = if (meta.exists()) JSONArray(meta.readText()) else JSONArray()

    private fun save(a: JSONArray) {
        val tmp = File(dir, "index.tmp")
        java.io.FileOutputStream(tmp).use { it.write(a.toString().toByteArray()); it.fd.sync() }
        check(tmp.renameTo(meta)) { "Не удалось сохранить список сейфа" }
    }

    @Synchronized fun add(paths: List<String>, progress: Progress, cancelled: () -> Boolean): Int {
        val index = list()
        val files = paths.flatMap { p -> File(p).walkTopDown().filter { it.isFile }.toList() }
        var n = 0
        for ((i, f) in files.withIndex()) {
            if (cancelled()) break
            val id = System.nanoTime().toString(36) + rnd.nextInt(1296).toString(36)
            val size = f.length()
            val bin = File(dir, "$id.bin")
            val iv = ByteArray(16).also { rnd.nextBytes(it) }
            try {
                java.io.FileOutputStream(bin).use { o ->
                    o.write(iv)
                    val cipher = Cipher.getInstance("AES/CTR/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key, IvParameterSpec(iv)) }
                    val keep = object : java.io.FilterOutputStream(o) { override fun write(b: ByteArray, off: Int, len: Int) = o.write(b, off, len); override fun close() = flush() }
                    CipherOutputStream(keep, cipher).use { co -> f.inputStream().use { Fs.copyStream(it, co, cancelled = cancelled) } }
                    o.fd.sync()
                }
                check(bin.length() == size + 16 && f.length() == size) { "Файл изменился во время копирования" }
            } catch (e: Throwable) { bin.delete(); throw e }
            // Оригинал удаляем только после записи шифрованной копии и списка.
            index.put(JSONObject().put("id", id).put("n", f.name).put("from", f.absolutePath).put("s", size).put("m", System.currentTimeMillis()))
            save(index)
            if (f.delete()) Labels.removed(f)
            n++
            progress((i + 1) * 100 / files.size, f.name)
        }
        // Папки убираем, только если в них ничего не осталось.
        paths.map(::File).filter { it.isDirectory }.forEach { d -> d.walkBottomUp().filter { it.isDirectory }.forEach { if (it.delete()) Labels.removed(it) } }
        return n
    }

    private fun decrypt(id: String, target: File) {
        FileInputStream(File(dir, "$id.bin")).use { i ->
            val iv = ByteArray(16)
            DataInputStream(i).readFully(iv)
            val cipher = Cipher.getInstance("AES/CTR/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, IvParameterSpec(iv)) }
            CipherInputStream(i, cipher).use { ci -> java.io.FileOutputStream(target).use { Fs.copyStream(ci, it); it.fd.sync() } }
        }
    }

    private fun entry(id: String): JSONObject = list().let { l -> (0 until l.length()).map { l.getJSONObject(it) } }.firstOrNull { it.getString("id") == id } ?: error("Нет файла")

    fun openTemp(id: String): File {
        need()
        val d = File(c.cacheDir, "vault_view").apply { mkdirs() }
        return File(d, entry(id).getString("n")).also { decrypt(id, it) }
    }

    fun clearTemp() { Fs.deleteRec(File(c.cacheDir, "vault_view")) }

    fun export(id: String, dst: String?): String {
        need()
        val e = entry(id)
        val d = dst?.let(::File) ?: File(e.getString("from")).parentFile ?: File(Fs.ROOT, "Download")
        d.mkdirs()
        val t = Fs.uniqueTarget(d, e.getString("n"))
        try {
            decrypt(id, t)
            check(t.length() == e.getLong("s")) { "Файл расшифрован не полностью" }
        } catch (x: Throwable) { t.delete(); throw x }
        drop(id)
        return t.absolutePath
    }

    fun remove(id: String) { need(); drop(id) }

    @Synchronized private fun drop(id: String) {
        val out = JSONArray()
        list().let { l -> for (i in 0 until l.length()) if (l.getJSONObject(i).getString("id") != id) out.put(l.get(i)) }
        save(out)
        File(dir, "$id.bin").delete()
    }
}
