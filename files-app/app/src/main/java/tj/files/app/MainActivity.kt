package tj.files.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.hardware.biometrics.BiometricPrompt
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Environment
import android.os.FileObserver
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.MediaStore
import android.provider.Settings
import android.util.LruCache
import android.util.Size
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : Activity() {
    private lateinit var web: WebView
    private val vault by lazy { Vault(this) }
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newFixedThreadPool(4)
    private val cancels = ConcurrentHashMap<String, AtomicBoolean>()
    private val thumbs = object : LruCache<String, ByteArray>(24 shl 20) { override fun sizeOf(k: String, v: ByteArray) = v.size + 1 }
    @Volatile private var insTop = 24f
    @Volatile private var insBottom = 0f
    @Volatile private var pending: String? = null

    // ---------- Автообновление ----------
    private var watchers = emptyList<FileObserver>()
    private var watched = emptyList<String>()
    private val fsChanged = Runnable { js("window.onFsChange&&onFsChange()") }
    private val mediaChanged = Runnable { js("window.onMediaChange&&onMediaChange()") }
    private fun later(r: Runnable, ms: Long) { main.removeCallbacks(r); main.postDelayed(r, ms) }
    private val media = object : ContentObserver(main) { override fun onChange(self: Boolean) = later(mediaChanged, 1200) }

    /** Следить за открытыми папками, пока приложение на экране. */
    private fun watch(ps: List<String>) = main.post {
        if (ps == watched) return@post
        watchers.forEach { it.stopWatching() }
        watched = ps
        val mask = FileObserver.CREATE or FileObserver.DELETE or FileObserver.MOVED_FROM or FileObserver.MOVED_TO or FileObserver.CLOSE_WRITE
        watchers = ps.map { p -> object : FileObserver(File(p), mask) { override fun onEvent(e: Int, path: String?) { later(fsChanged, 350) } }.apply { startWatching() } }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Labels.init(this)
        Net.init(this)
        PlayerService.onState = { s -> js("window.onPlayer&&onPlayer(${s ?: "null"})") }
        web = WebView(this)
        val box = android.widget.FrameLayout(this).apply { addView(web, -1, -1) }
        setContentView(box)
        web.setBackgroundColor(getColor(R.color.bg))
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            textZoom = 100
        }
        web.addJavascriptInterface(Bridge(), "FM")
        web.webChromeClient = WebChromeClient()
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest) = serve(r.url)
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.url.host != "app.local"
        }
        box.setOnApplyWindowInsetsListener { v, ins ->
            val i = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val ime = ins.getInsets(WindowInsets.Type.ime()).bottom
            val d = resources.displayMetrics.density
            insTop = i.top / d
            insBottom = i.bottom / d
            js("document.documentElement.style.setProperty('--st','${insTop}px');document.documentElement.style.setProperty('--sb','${if (ime > 0) 0f else insBottom}px')")
            v.setPadding(0, 0, 0, ime)
            WindowInsets.CONSUMED // отступы уже учтены: рамкой для клавиатуры и стилями
        }
        window.setDecorFitsSystemWindows(false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        bars(resources.getBoolean(R.bool.light))
        if (b == null) { handleIntent(intent); Backup.kick(this) }
        web.loadUrl("https://app.local/index.html")
        contentResolver.registerContentObserver(MediaStore.Files.getContentUri("external"), true, media)
        io.execute { vault.clearTemp(); Net.cache(this).deleteRecursively(); if (Environment.isExternalStorageManager()) Trash.purgeOld() }
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); handleIntent(i) }

    override fun onResume() {
        super.onResume()
        main.removeCallbacks(lock)
        if (viewing) { viewing = false; io.execute { vault.clearTemp() } } // вернулись из просмотра: расшифрованная копия больше не нужна
        watchers.forEach { it.startWatching() }
        js("window.onResumeApp&&onResumeApp()")
    }

    override fun onPause() { super.onPause(); watchers.forEach { it.stopWatching() } }

    // ---------- Замок сейфа ----------
    /** Когда файл из сейфа открыли в другой программе, сейф запирается не сразу, а через 5 минут. */
    private var viewing = false
    private val lock = Runnable { lockVault() }
    internal fun lockVault() { viewing = false; main.removeCallbacks(lock); if (vault.open) { vault.open = false; js("window.onVaultLock&&onVaultLock()") } }
    private fun secure(on: Boolean) { val f = android.view.WindowManager.LayoutParams.FLAG_SECURE; if (on) window.addFlags(f) else window.clearFlags(f) }

    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations) return
        if (viewing) main.postDelayed(lock, 300000) else lockVault()
        old()
    }

    private fun old() { if (!isChangingConfigurations) io.execute { File(cacheDir, "incoming").listFiles()?.filter { it.path != pending && it.path != PlayerService.state?.optString("p") && System.currentTimeMillis() - it.lastModified() > 86400000L }?.forEach { it.delete() } } }

    override fun onDestroy() {
        contentResolver.unregisterContentObserver(media)
        PlayerService.onState = null
        watchers.forEach { it.stopWatching() }
        main.removeCallbacksAndMessages(null)
        cancels.values.forEach { it.set(true) }
        io.shutdown()
        vault.clearTemp()
        web.destroy()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { web.evaluateJavascript("window.goBack?goBack():false") { if (it != "true") moveTaskToBack(true) } }

    // ---------- Выбор картинки или темы ----------
    private var picking = ""
    private fun pick(what: String) {
        picking = what
        @Suppress("DEPRECATION")
        startActivityForResult(Intent.createChooser(Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType(if (what == "pack") "*/*" else "image/*"), null), 5)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(code: Int, res: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(code, res, data)
        val u = data?.data ?: return
        if (code != 5 || res != RESULT_OK) return
        val what = picking
        io.execute {
            val r = runCatching {
                if (what == "pack") {
                    val t = File.createTempFile("pack", ".zip", cacheDir)
                    try { contentResolver.openInputStream(u)!!.use { i -> t.outputStream().use { Fs.copyStream(i, it) } }; Icons.importPack(this, t) } finally { t.delete() }
                } else {
                    val b = contentResolver.openInputStream(u)!!.use { i -> val o = ByteArrayOutputStream(); Fs.copyStream(i, o, { check(o.size() < (40 shl 20)) { "big" } }); o.toByteArray() }
                    if (what == "shortcut") shortcut(Icons.decode(b)) else Icons.set(this, what, b)
                    1
                }
            }
            js("window.onIcons&&onIcons(${JSONObject.quote(what)},${r.getOrDefault(0)},${JSONObject.quote(r.exceptionOrNull()?.message ?: "")})")
        }
    }

    /** Ярлык программы на рабочем столе с картинкой пользователя. */
    private fun shortcut(b: Bitmap) {
        val sm = getSystemService(android.content.pm.ShortcutManager::class.java)
        check(sm.isRequestPinShortcutSupported) { "noShortcut" }
        val i = android.content.pm.ShortcutInfo.Builder(this, "own" + System.currentTimeMillis()).setShortLabel("Файлы").setIcon(android.graphics.drawable.Icon.createWithBitmap(b))
            .setIntent(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_MAIN)).build()
        main.post { runCatching { sm.requestPinShortcut(i, null) } }
    }

    private fun js(code: String) { main.post { web.evaluateJavascript(code, null) } }
    private fun cb(id: String, o: JSONObject) = js("FMcb(${JSONObject.quote(id)},$o)")

    private fun bars(light: Boolean) {
        (if (light) Color.rgb(0xF2, 0xF3, 0xF7) else Color.BLACK).let { web.setBackgroundColor(it); (web.parent as? android.view.View)?.setBackgroundColor(it) }
        val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (light) mask else 0, mask)
    }

    // ---------- Файл, открытый из другой программы ----------
    private fun handleIntent(i: Intent?) {
        val u = i?.data ?: return
        if (i.action != Intent.ACTION_VIEW) return
        if (Opener.isSample(u)) { js("window.onDefaultPicked&&onDefaultPicked()"); return }
        io.execute {
            pending = runCatching { localPath(u, i.type) }.getOrNull()
            js(if (pending != null) "window.openPending&&openPending()" else "window.openFailed&&openFailed()")
        }
    }

    private fun localPath(u: Uri, type: String?): String? {
        if (u.scheme == "file") return u.path
        if (u.scheme != "content") return null
        if (u.authority == FilesProvider.AUTH) return FilesProvider.file(u).path
        // Если это обычный файл в памяти, открываем его напрямую, без копии.
        runCatching { contentResolver.query(u, arrayOf("_data"), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull()
            ?.let { if (File(it).canRead()) return it }
        var name = runCatching { contentResolver.query(u, arrayOf("_display_name"), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() ?: "file"
        name = name.replace('/', '_').trimStart('.').ifEmpty { "file" }
        if ('.' !in name) android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(type ?: contentResolver.getType(u))?.let { name += ".$it" }
        val f = File(File(cacheDir, "incoming").apply { mkdirs() }, name)
        contentResolver.openInputStream(u)!!.use { s -> f.outputStream().use { Fs.copyStream(s, it) } }
        return f.path
    }

    // ---------- Содержимое для интерфейса ----------
    private fun none() = WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    private fun serve(u: Uri): WebResourceResponse? {
        if (u.host != "app.local") return null
        return try {
            when (val path = u.path ?: "/") {
                "/raw" -> File(u.getQueryParameter("p")!!).let { WebResourceResponse(Fs.mime(it.name), null, it.inputStream()) }
                "/zip" -> WebResourceResponse(Fs.mime(u.getQueryParameter("e")!!.substringAfterLast('/')), null, ByteArrayInputStream(Archives.entry(File(u.getQueryParameter("p")!!), u.getQueryParameter("e")!!) ?: return none()))
                "/icon" -> WebResourceResponse("image/png", null, Icons.file(this, u.getQueryParameter("k")!!).inputStream())
                "/thumb" -> image(u.getQueryParameter("p")!!, u.getQueryParameter("s")?.toIntOrNull()?.coerceIn(32, 1024) ?: 192)
                "/pdf" -> pdfPage(u.getQueryParameter("p")!!, u.getQueryParameter("i")!!.toInt(), u.getQueryParameter("w")!!.toInt().coerceIn(200, 2000))
                else -> {
                    val n = path.trimStart('/').ifEmpty { "index.html" }
                    val type = when (n.substringAfterLast('.')) { "js" -> "application/javascript"; "css" -> "text/css"; "html" -> "text/html"; "svg" -> "image/svg+xml"; else -> "application/octet-stream" }
                    WebResourceResponse(type, "utf-8", assets.open("www/$n"))
                }
            }
        } catch (e: Exception) { none() } catch (e: OutOfMemoryError) { none() }
    }

    private fun image(p: String, s: Int): WebResourceResponse {
        val f = File(p)
        val k = "$p|$s|${f.lastModified()}"
        val b = thumbs[k] ?: run {
            val size = Size(s, s)
            val m = Fs.mime(f.name)
            val apk = f.name.endsWith(".apk", true)
            val bmp: Bitmap? = runCatching {
                when {
                    apk -> packageManager.getPackageArchiveInfo(p, 0)?.applicationInfo?.let { a ->
                        a.sourceDir = p
                        a.publicSourceDir = p
                        Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888).also { o -> a.loadIcon(packageManager).apply { setBounds(0, 0, s, s) }.draw(android.graphics.Canvas(o)) }
                    }
                    m.startsWith("video") -> ThumbnailUtils.createVideoThumbnail(f, size, null)
                    m.startsWith("audio") -> ThumbnailUtils.createAudioThumbnail(f, size, null)
                    else -> ThumbnailUtils.createImageThumbnail(f, size, null)
                }
            }.getOrNull()
            val o = ByteArrayOutputStream()
            bmp?.compress(if (bmp.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 82, o)
            o.toByteArray().also { thumbs.put(k, it) }
        }
        if (b.isEmpty()) return none()
        return WebResourceResponse(if (b[0] == (-119).toByte()) "image/png" else "image/jpeg", null, 200, "OK", mapOf("Cache-Control" to "no-cache"), ByteArrayInputStream(b))
    }

    private fun <T> pdf(p: String, f: (PdfRenderer) -> T): T = synchronized(pdfLock) {
        ParcelFileDescriptor.open(File(p), ParcelFileDescriptor.MODE_READ_ONLY).use { d -> PdfRenderer(d).use(f) }
    }
    private val pdfLock = Any()

    private fun pdfPage(p: String, i: Int, w: Int): WebResourceResponse = pdf(p) { r ->
        r.openPage(i).use { g ->
            val h = (w.toLong() * g.height / g.width).toInt().coerceIn(1, 6000)
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            b.eraseColor(Color.WHITE)
            g.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            val o = ByteArrayOutputStream()
            b.compress(Bitmap.CompressFormat.JPEG, 88, o)
            b.recycle()
            WebResourceResponse("image/jpeg", null, ByteArrayInputStream(o.toByteArray()))
        }
    }

    private fun arr(a: JSONArray) = (0 until a.length()).map { a.getString(it) }
    private fun JSONObject.pwd() = optString("pwd").ifEmpty { null }

    private fun bio(id: String, title: String) {
        BiometricPrompt.Builder(this).setTitle(title)
            .setNegativeButton("PIN", mainExecutor) { _, _ -> cb(id, JSONObject().put("t", "err").put("err", "cancel")) }.build()
            .authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) { vault.open = true; cb(id, JSONObject().put("t", "done").put("r", true)) }
                override fun onAuthenticationError(c: Int, s: CharSequence) { cb(id, JSONObject().put("t", "err").put("err", s.toString())) }
            })
    }

    private fun search(root: File, q: String, stop: () -> Boolean): JSONArray {
        val out = JSONArray()
        fun walk(d: File, depth: Int) {
            if (stop() || out.length() >= 500 || depth > 20) return
            d.listFiles()?.forEach { f ->
                if (f.name.startsWith(".")) return@forEach
                if (out.length() < 500 && q in f.name.lowercase()) out.put(Fs.item(f))
                if (f.isDirectory && !(depth == 0 && f.name == "Android")) walk(f, depth + 1)
            }
        }
        walk(root, 0)
        return out
    }

    /** Мост для интерфейса: call отвечает сразу, task работает в фоне и присылает прогресс. */
    inner class Bridge {
        private fun ui(f: () -> Unit): Boolean {
            main.post { try { f() } catch (e: Exception) { js("toast(${JSONObject.quote(e.message ?: e.toString())})") } }
            return true
        }

        @JavascriptInterface
        fun call(m: String, a: String): String = try {
            JSONObject().put("ok", true).put("r", run(m, JSONObject(a.ifEmpty { "{}" })) ?: JSONObject.NULL).toString()
        } catch (e: Throwable) { JSONObject().put("ok", false).put("err", e.message ?: e.toString()).toString() }

        private fun run(m: String, o: JSONObject): Any? = when (m) {
            "perm" -> Environment.isExternalStorageManager()
            "askPerm" -> ui {
                try { startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))) }
                catch (e: Exception) { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
            }
            "root" -> Fs.ROOT.absolutePath
            "roots" -> Fs.roots(this@MainActivity)
            "list" -> Fs.list(o.getString("p"), o.optBoolean("hidden"))
            "watch" -> { watch(arr(o.getJSONArray("ps"))); true }
            "zipNames" -> JSONArray(Archives.names(File(o.getString("p"))))
            "labels" -> Labels.all()
            "labelCounts" -> Labels.counts()
            "labelSet" -> { Labels.set(arr(o.getJSONArray("ps")), o.getInt("c")); true }
            "exists" -> File(o.getString("p")).exists()
            "item" -> Fs.item(File(o.getString("p")))
            "mkdir" -> newItem(o) { it.mkdirs() }
            "newFile" -> newItem(o) { it.createNewFile() }
            "rename" -> {
                val l = o.getJSONArray("items").let { x -> (0 until x.length()).map { i -> x.getJSONObject(i).let { File(it.getString("p")) to it.getString("name") } } }
                val r = Fs.rename(l)
                Fs.scan(this@MainActivity, l.map { it.first.path } + r.flatMap { Fs.tree(it) })
                r.size
            }
            "readText" -> Texts.read(File(o.getString("p")))
            "writeText" -> { Texts.write(File(o.getString("p")), o.getString("t"), o.getString("cs"), o.getBoolean("bom"), o.getBoolean("crlf")); true }
            "open" -> ui { Opener.open(this@MainActivity, o.getString("p"), o.optBoolean("chooser")) }
            "music" -> ui {
                if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED && !getPreferences(0).getBoolean("asked", false)) {
                    getPreferences(0).edit().putBoolean("asked", true).apply()
                    requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
                }
                PlayerService.play(this@MainActivity, arr(o.getJSONArray("ps")), o.optInt("i"))
            }
            "player" -> PlayerService.state
            "playerDo" -> ui { PlayerService.send(this@MainActivity, o.getString("a"), o.optString("v")) }
            "icons" -> Icons.all(this@MainActivity)
            "iconPick" -> ui { pick(o.getString("k")) }
            "iconReset" -> { Icons.reset(this@MainActivity, o.optString("k").ifEmpty { null }); true }
            "backup" -> Backup.state(this@MainActivity)
            "backupSave" -> { Backup.save(this@MainActivity, o); true }
            "backupStop" -> { Backup.stop(); true }
            "backupNow" -> ui {
                if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
                startForegroundService(Intent(this@MainActivity, BackupService::class.java))
            }
            "netAll" -> Net.all()
            "netSave" -> Net.save(o)
            "netTrust" -> { Net.trust(o.getString("id"), o.getString("cert")); true }
            "netRemove" -> { Net.remove(o.getString("id")); true }
            "play" -> ui { startActivity(Intent(this@MainActivity, PlayerActivity::class.java).putExtra("p", o.getString("p"))) }
            "share" -> ui { Opener.share(this@MainActivity, arr(o.getJSONArray("ps"))) }
            "pdfInfo" -> pdf(o.getString("p")) { r -> JSONArray().apply { for (i in 0 until r.pageCount) r.openPage(i).use { put(it.height.toDouble() / it.width) } } }
            "defaults" -> Opener.defaults(this@MainActivity)
            "defaultEnable" -> { Opener.enable(this@MainActivity, o.getString("k"), o.getBoolean("on")); true }
            "defaultAsk" -> ui { Opener.ask(this@MainActivity, o.getString("k")) }
            "appDetails" -> ui { Opener.appDetails(this@MainActivity, o.getString("pkg")) }
            "copyText" -> { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("path", o.getString("t"))); true }
            "vibrate" -> { getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)); true }
            "version" -> BuildConfig.VERSION_NAME
            "insets" -> JSONObject().put("top", insTop.toDouble()).put("bottom", insBottom.toDouble())
            "bars" -> ui { bars(o.getBoolean("light")) }
            "cacheDir" -> File(cacheDir, "arch").apply { mkdirs() }.absolutePath
            "pending" -> pending.also { pending = null }
            "apkInfo" -> packageManager.getPackageArchiveInfo(o.getString("p"), 0)?.let { i ->
                i.applicationInfo?.apply { sourceDir = o.getString("p"); publicSourceDir = sourceDir }
                JSONObject().put("label", i.applicationInfo?.loadLabel(packageManager).toString()).put("pkg", i.packageName).put("ver", i.versionName)
                    .put("installed", runCatching { packageManager.getPackageInfo(i.packageName, 0).versionName }.getOrNull() ?: JSONObject.NULL)
            }
            "trashList" -> Trash.list()
            "trashRestore" -> arr(o.getJSONArray("ids")).map { Trash.restore(it) }.also { l -> Fs.scan(this@MainActivity, l.flatMap { Fs.tree(File(it)) }) }.let { JSONArray(it) }
            "trashRemove" -> { arr(o.getJSONArray("ids")).forEach(Trash::remove); true }
            "trashEmpty" -> { Trash.empty(); true }
            "vaultHasPin" -> vault.hasPin
            "vaultSetPin" -> { vault.setPin(o.getString("pin")); true }
            "vaultWait" -> vault.wait()
            "secure" -> ui { secure(o.getBoolean("on")) }
            "vaultCheck" -> vault.check(o.getString("pin"))
            "vaultList" -> vault.items()
            "vaultRemove" -> { vault.remove(o.getString("id")); true }
            "vaultLock" -> { ui { lockVault() }; vault.open = false; io.execute { vault.clearTemp() }; true }
            "vaultOpen" -> { io.execute { try { val f = vault.openTemp(o.getString("id")); ui { viewing = true; try { Opener.open(this@MainActivity, f.path, false, edit = false) } catch (e: Exception) { viewing = false; throw e } } } catch (e: Exception) { js("toast(errMsg({message:${JSONObject.quote(e.message ?: "")}}))") } }; true }
            "bio" -> ui { bio(o.getString("id"), o.optString("title", "Сейф")) }
            "wifiStart" -> ui {
                if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
                startForegroundService(Intent(this@MainActivity, WifiService::class.java))
            }
            "wifiStop" -> stopService(Intent(this@MainActivity, WifiService::class.java))
            "wifiState" -> JSONObject().put("url", WifiService.url ?: JSONObject.NULL).put("ip", WifiService.ip(this@MainActivity) ?: JSONObject.NULL)
            else -> error("unknown method $m")
        }

        private fun newItem(o: JSONObject, make: (File) -> Boolean): Boolean {
            val n = o.getString("name")
            check('/' !in n && n != "." && n != "..") { "Недопустимое имя: $n" }
            val f = File(o.getString("dir"), n)
            check(!f.exists()) { "exists" }
            check(make(f)) { "Не удалось создать «$n»" }
            return true
        }

        @JavascriptInterface
        fun task(id: String, m: String, a: String) {
            val flag = AtomicBoolean(false)
            cancels[id] = flag
            io.execute {
                try {
                    var last = 0L
                    val r = work(m, JSONObject(a.ifEmpty { "{}" }), { pct, label ->
                        val now = System.currentTimeMillis()
                        if (now - last > 120 || pct >= 100) { last = now; cb(id, JSONObject().put("t", "p").put("pct", pct).put("label", label)) }
                    }, flag::get)
                    cb(id, JSONObject().put("t", "done").put("r", r))
                } catch (e: Throwable) {
                    val msg = e.message ?: ""
                    val cls = e.javaClass.simpleName
                    cb(id, JSONObject().put("t", "err").put("err", when {
                        e is InterruptedException -> "cancelled"
                        cls.contains("Password", true) || msg.contains("password", true) || cls.contains("Crypt") -> "password"
                        else -> msg.ifEmpty { cls }
                    }))
                } finally { cancels.remove(id) }
            }
        }

        @JavascriptInterface
        fun cancel(id: String) { cancels[id]?.set(true) }

        private fun net(o: JSONObject) = o.getJSONArray("items").let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).let { Net.NetFile(it.getString("p"), it.optBoolean("d"), it.optLong("s")) } } }

        private fun work(m: String, o: JSONObject, progress: Progress, stop: () -> Boolean): Any {
            val c = this@MainActivity
            val ps = o.optJSONArray("ps")?.let(::arr) ?: emptyList()
            return when (m) {
                "stats" -> Fs.stats(c)
                "recent" -> Fs.recent(c)
                "smart" -> Fs.smart(c, o)
                "category" -> Fs.category(c, o.getString("cat"))
                "search" -> search(File(o.getString("root")), o.getString("q").lowercase(), stop)
                "size" -> File(o.getString("p")).let { JSONObject().put("s", Fs.totalSize(it)).put("files", Fs.countFiles(it)) }
                "paste" -> {
                    val move = o.optBoolean("move")
                    val old = if (move) ps.flatMap { Fs.tree(File(it)) } else emptyList()
                    val total = ps.sumOf { Fs.totalSize(File(it)) }.coerceAtLeast(1)
                    var done = 0L
                    val out = ArrayList<String>()
                    try { for (p in ps) out += Fs.copy(File(p), File(o.getString("dst")), move, { n -> done += n; progress((done * 100 / total).toInt().coerceAtMost(100), File(p).name) }, stop).path }
                    finally { Fs.scan(c, out.flatMap { Fs.tree(File(it)) } + old) }
                    out.size
                }
                "trash", "delete" -> {
                    val old = ps.flatMap { Fs.tree(File(it)) }
                    var n = 0
                    ps.forEachIndexed { i, p ->
                        if (stop()) throw InterruptedException("cancelled")
                        if (if (m == "trash") Trash.put(File(p)) else Fs.deleteRec(File(p))) n++
                        progress((i + 1) * 100 / ps.size, File(p).name)
                    }
                    Fs.scan(c, old)
                    check(n == ps.size) { "Удалено $n из ${ps.size}" }
                    n
                }
                "oldDoc" -> OldOffice.read(File(o.getString("p")))
                "labeled" -> Labels.items(o.getInt("c"))
                "organize" -> {
                    val g = o.getJSONArray("groups").let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).let { it.getString("name") to arr(it.getJSONArray("ps")) } } }
                    Fs.organize(File(o.getString("dir")), g, progress, stop).also { r -> r.getJSONArray("moves").let { m -> Fs.scan(c, (0 until m.length()).flatMap { arr(m.getJSONArray(it)) }) } }
                }
                "organizeUndo" -> {
                    val mv = o.getJSONArray("moves").let { a -> (0 until a.length()).map { i -> arr(a.getJSONArray(i)) } }
                    Fs.organizeUndo(mv.map { File(it[0]) to File(it[1]) }, arr(o.getJSONArray("made")).map(::File)).also { Fs.scan(c, mv.flatten()) }.size
                }
                "iconPack" -> Icons.importPack(c, File(o.getString("p")))
                "netList" -> Net.list(o.getString("id"), o.optString("p"))
                "netMkdir" -> { Net.mkdir(o.getString("id"), o.getString("p"), o.getString("name")); true }
                "netRename" -> { Net.rename(o.getString("id"), o.getString("p"), o.getString("name")); true }
                "netDelete" -> Net.delete(o.getString("id"), net(o), progress, stop)
                "netGet" -> Net.get(o.getString("id"), net(o), File(o.getString("dst")), progress, stop).also { l -> Fs.scan(c, l.flatMap { Fs.tree(it) }) }.size
                "netPut" -> Net.put(o.getString("id"), ps.map(::File), o.getString("dst"), progress, stop)
                "netOpen" -> Net.fetch(c, o.getString("id"), net(o).first(), progress, stop)
                "netFind" -> Net.find(WifiService.ip(c), progress, stop)
                "clean" -> Cleaner.scan(c, progress, stop)
                "archList" -> Archives.list(o.getString("p"), o.pwd())
                "extract" -> {
                    val dst = o.getString("dst")
                    val n = Archives.extract(o.getString("p"), dst, o.pwd(), o.optJSONArray("only")?.let { arr(it).toSet() }, progress, stop, replace = dst.startsWith(cacheDir.path))
                    if (!dst.startsWith(cacheDir.path)) Fs.scan(c, Fs.tree(File(dst)))
                    JSONObject().put("n", n).put("dst", dst)
                }
                "compress" -> Archives.create(ps, o.getString("target"), o.getString("fmt"), o.optInt("level", 5), o.pwd(), o.optInt("split", 0), progress, stop).path.also { Fs.scan(c, listOf(it)) }
                "test" -> Archives.test(o.getString("p"), o.pwd(), progress, stop)
                "vaultAdd" -> vault.add(ps, progress, stop).also { Fs.scan(c, ps) }
                "vaultExport" -> arr(o.getJSONArray("ids")).map { vault.export(it, o.optString("dst").ifEmpty { null }) }.also { Fs.scan(c, it) }.let { JSONArray(it) }
                else -> error("unknown task $m")
            }
        }
    }
}
