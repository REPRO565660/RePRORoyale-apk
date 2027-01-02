package tj.files.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/** Передача файлов на компьютер: маленький веб-сервер в домашней сети, адрес содержит случайный ключ. */
class WifiService : Service() {
    companion object {
        const val PORT = 8080
        private const val SAFE = "X-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\nCache-Control: no-store\r\n"
        private const val PAGE = "Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'\r\n"
        /** Такие файлы браузер исполняет как страницу, поэтому только скачивание. */
        private val ACTIVE = setOf("html", "htm", "xhtml", "xht", "shtml", "svg", "svgz", "xml", "xsl", "xslt", "mht", "mhtml", "swf", "js", "mjs")

        /** Заголовки для файла с телефона: чужая страница не должна получить доступ к остальным файлам. */
        fun head(name: String, size: Long, dl: Boolean): String {
            val m = Fs.mime(name)
            val down = dl || Fs.ext(name) in ACTIVE || "html" in m || "xml" in m && "officedocument" !in m || "script" in m
            return "HTTP/1.1 200 OK\r\nContent-Type: ${if (down && !dl) "application/octet-stream" else m}\r\nContent-Length: $size\r\nConnection: close\r\n$SAFE" +
                "Content-Security-Policy: sandbox; default-src 'none'; style-src 'unsafe-inline'; img-src 'self'; media-src 'self'\r\n" +
                (if (down) "Content-Disposition: attachment; filename*=UTF-8''${URLEncoder.encode(name, "UTF-8").replace("+", "%20")}\r\n" else "") + "\r\n"
        }
        @Volatile var url: String? = null
        fun ip(c: Context): String? {
            val cm = c.getSystemService(ConnectivityManager::class.java)
            return cm.getLinkProperties(cm.activeNetwork)?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress
        }
    }

    private var server: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()
    private var key = ""
    private val socks = java.util.concurrent.ConcurrentHashMap.newKeySet<Socket>()

    override fun onBind(i: Intent?) = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        if (server != null) return START_NOT_STICKY
        val rnd = SecureRandom()
        key = (1..8).map { "abcdefghjkmnpqrstuvwxyz23456789"[rnd.nextInt(31)] }.joinToString("")
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("wifi", "Wi-Fi", NotificationManager.IMPORTANCE_LOW))
        val u = "http://${ip(this) ?: "?"}:$PORT/$key/"
        startForeground(7, Notification.Builder(this, "wifi").setSmallIcon(android.R.drawable.stat_sys_upload).setContentTitle("Wi-Fi: $u")
            .setContentText("Откройте этот адрес в браузере компьютера").setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).build(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        val s = try { ServerSocket(PORT) } catch (e: Exception) { stopSelf(); return START_NOT_STICKY }
        server = s
        url = u
        thread {
            runCatching {
                while (!s.isClosed) { val k = s.accept(); socks.add(k); pool.execute { try { k.use { handle(it) } } catch (e: Throwable) { } finally { socks.remove(k) } } }
            }
        }
        return START_NOT_STICKY
    }

    /** Android 15 ограничивает такую службу шестью часами в сутки. */
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        runCatching { server?.close() }
        server = null
        url = null
        socks.forEach { runCatching { it.close() } } // «Стоп» обрывает и начатые передачи
        pool.shutdownNow()
        super.onDestroy()
    }

    private fun line(i: InputStream): String {
        val b = java.io.ByteArrayOutputStream()
        while (b.size() < 16384) { val c = i.read(); if (c < 0 || c == 10) break; if (c != 13) b.write(c) }
        return b.toString("UTF-8")
    }

    private fun send(o: OutputStream, code: String, type: String, body: String) {
        val b = body.toByteArray()
        o.write("HTTP/1.1 $code\r\nContent-Type: $type; charset=utf-8\r\nContent-Length: ${b.size}\r\nConnection: close\r\n$SAFE$PAGE\r\n".toByteArray())
        o.write(b)
        o.flush()
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    private fun dec(s: String) = URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
    private fun size(b: Long) = when { b < 1024 -> "$b B"; b < 1 shl 20 -> "%.1f KB".format(b / 1024.0); b < 1 shl 30 -> "%.1f MB".format(b / 1048576.0); else -> "%.2f GB".format(b / 1073741824.0) }

    private fun handle(sock: Socket) {
        sock.soTimeout = 60000
        val i = BufferedInputStream(sock.getInputStream())
        val o = sock.getOutputStream()
        val req = line(i).split(" ")
        if (req.size < 2) return
        val head = HashMap<String, String>()
        while (true) { val l = line(i); if (l.isEmpty()) break; head[l.substringBefore(':').trim().lowercase()] = l.substringAfter(':').trim() }
        val path = dec(req[1].substringBefore('?'))
        val q = req[1].substringAfter('?', "").split('&').filter { '=' in it }.associate { it.substringBefore('=') to dec(it.substringAfter('=')) }
        if (!path.startsWith("/$key/")) return send(o, "403 Forbidden", "text/plain", "Forbidden")
        val rel = path.removePrefix("/$key")
        val f = File(Fs.ROOT, rel).canonicalFile
        val root = Fs.ROOT.canonicalPath
        if (f.path != root && !f.path.startsWith("$root/")) return send(o, "403 Forbidden", "text/plain", "Forbidden")
        if (req[0] == "POST" || req[0] == "PUT") {
            val name = (q["name"] ?: "upload.bin").substringAfterLast('/').ifEmpty { "upload.bin" }
            var left = head["content-length"]?.toLongOrNull() ?: return send(o, "411 Length Required", "text/plain", "Length required")
            val t = Fs.uniqueTarget(f, name)
            try {
                t.outputStream().use { out ->
                    val b = ByteArray(131072)
                    while (left > 0) { val n = i.read(b, 0, minOf(b.size.toLong(), left).toInt()); check(n >= 0) { "Связь прервалась" }; out.write(b, 0, n); left -= n }
                }
            } catch (e: Throwable) { t.delete(); throw e }
            Fs.scan(this, listOf(t.path))
            return send(o, "200 OK", "text/plain", "OK")
        }
        if (f.isDirectory) return send(o, "200 OK", "text/html", page(f, rel))
        if (!f.isFile) return send(o, "404 Not Found", "text/plain", "Not found")
        o.write(head(f.name, f.length(), "dl" in q).toByteArray())
        f.inputStream().use { Fs.copyStream(it, o) }
        o.flush()
    }

    private fun page(dir: File, rel: String): String {
        val base = "/$key" + rel.trimEnd('/').split('/').joinToString("/") { enc(it) }
        val rows = dir.listFiles().orEmpty().filter { !it.isHidden }.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })).joinToString("") { f ->
            val h = "$base/${enc(f.name)}" + if (f.isDirectory) "/" else ""
            if (f.isDirectory) "<a class=r href=\"$h\"><span class=i>📁</span><span class=n>${esc(f.name)}</span></a>"
            else "<div class=r><span class=i>📄</span><a class=n href=\"$h\">${esc(f.name)}</a><span class=s>${size(f.length())}</span><a class=d href=\"$h?dl=1\">⬇️</a></div>"
        }
        val up = if (rel.trim('/').isEmpty()) "" else "<a class=r href=\"${base.substringBeforeLast('/')}/\"><span class=i>⬆️</span><span class=n>..</span></a>"
        return """<!doctype html><html><head><meta charset=utf-8><meta name=viewport content="width=device-width,initial-scale=1"><title>Файлы — ${esc(dir.name)}</title>
<style>body{font-family:system-ui,sans-serif;margin:0;background:#f5f6f8;color:#222}header{background:#fff;padding:18px 24px;box-shadow:0 1px 3px #0001;position:sticky;top:0}
h1{margin:0;font-size:22px}.p{color:#777;font-size:13px;margin-top:4px;word-break:break-all}main{max-width:900px;margin:16px auto;background:#fff;border-radius:16px;overflow:hidden}
.r{display:flex;align-items:center;gap:12px;padding:12px 18px;border-bottom:1px solid #f0f0f0;color:inherit;text-decoration:none}.r:hover{background:#f8f9fb}
.i{font-size:22px}.n{flex:1;color:inherit;text-decoration:none;word-break:break-all}.s{color:#777;font-size:13px}.d{text-decoration:none;font-size:18px;padding:0 6px}
#drop{margin:16px auto;max-width:900px;box-sizing:border-box;border:2px dashed #2f6fed;border-radius:16px;padding:22px;text-align:center;color:#2f6fed;background:#fff;cursor:pointer}
#drop.on{background:#eef4ff}#st{font-size:13px;color:#666;margin-top:6px}</style></head><body>
<header><h1>Файлы телефона</h1><div class=p>${esc(dir.absolutePath)}</div></header>
<div id=drop>Перетащите файлы сюда или нажмите, чтобы загрузить на телефон<div id=st></div><input id=f type=file multiple hidden></div>
<main>$up$rows</main>
<script>const d=document.getElementById('drop'),fi=document.getElementById('f'),st=document.getElementById('st');
d.onclick=()=>fi.click();fi.onclick=e=>e.stopPropagation();fi.onchange=()=>up(fi.files);d.ondragover=e=>{e.preventDefault();d.classList.add('on')};d.ondragleave=()=>d.classList.remove('on');
d.ondrop=e=>{e.preventDefault();d.classList.remove('on');up(e.dataTransfer.files)};
async function up(fs){let bad=0;for(let i=0;i<fs.length;i++){const f=fs[i];await new Promise(r=>{const x=new XMLHttpRequest();x.open('POST',location.pathname+'?name='+encodeURIComponent(f.name));
x.upload.onprogress=e=>st.textContent=f.name+': '+Math.round(e.loaded*100/e.total)+'% ('+(i+1)+'/'+fs.length+')';x.onloadend=()=>{if(x.status!=200)bad++;r()};x.send(f)})}
if(bad)st.textContent='Не загружено файлов: '+bad;else{st.textContent='Готово';setTimeout(()=>location.reload(),600)}}</script></body></html>"""
    }
}
