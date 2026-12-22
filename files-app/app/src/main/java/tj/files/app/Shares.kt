package tj.files.app

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ImpersonationLevel
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.PipeShare
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.EnumSet

/**
 * Список общих папок компьютера: запрос NetrShareEnum (MS-SRVS) через канал srvsvc.
 * Готовая библиотека dcerpc не подходит: ей нужны классы java.rmi, которых в Android нет.
 */
internal object Shares {
    private fun buf(n: Int) = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN)
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    // srvsvc 4b324fc8-1670-01d3-1278-5a47bf6ee188 v3.0 и способ записи данных NDR v2
    private val SRVSVC = hex("c84f324b7016d30112785a47bf6ee18803000000")
    private val NDR = hex("045d888aeb1cc9119fe808002b10486002000000")

    private fun head(type: Int, size: Int, call: Int) = buf(size).put(5).put(0).put(type.toByte()).put(3).putInt(0x10).putShort(size.toShort()).putShort(0).putInt(call)

    fun list(s: Session, host: String): List<Pair<String, Int>> {
        val ipc = s.connectShare("IPC$") as PipeShare
        ipc.use {
            it.open("srvsvc", SMB2ImpersonationLevel.Impersonation, EnumSet.of(AccessMask.GENERIC_READ, AccessMask.GENERIC_WRITE), null, EnumSet.allOf(SMB2ShareAccess::class.java), SMB2CreateDisposition.FILE_OPEN, null).use { p ->
                val bind = head(11, 72, 1).putShort(4280).putShort(4280).putInt(0).putInt(1).putShort(0).putShort(1).put(SRVSVC).put(NDR).array()
                if (p.transact(bind).getOrNull(2)?.toInt() != 12) throw NetException("netDenied")
                val name = "\\\\$host\u0000"
                val pad = (4 - name.length * 2 % 4) % 4
                val size = 24 + 16 + name.length * 2 + pad + 32
                val req = head(0, size, 2).putInt(size - 24).putShort(0).putShort(15)
                    .putInt(0x20000).putInt(name.length).putInt(0).putInt(name.length).put(name.toByteArray(Charsets.UTF_16LE)).put(ByteArray(pad))
                    .putInt(1).putInt(1).putInt(0x20004).putInt(0).putInt(0).putInt(-1).putInt(0x20008).putInt(0).array()
                return parse(answer(p.transact(req)) { val b = ByteArray(65536); val n = p.read(b); b.copyOf(n.coerceAtLeast(0)) })
            }
        }
    }

    /** Длинный ответ приходит кусками; собираем тело без заголовков. */
    internal fun answer(first: ByteArray, more: () -> ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var b = first
        while (true) {
            fun need(n: Int) { while (b.size < n) { val x = more(); if (x.isEmpty()) throw NetException("netBroken"); b += x } }
            need(24)
            val h = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
            val len = h.getShort(8).toInt() and 0xFFFF
            if (b[2].toInt() != 2 || len < 24) throw NetException("netDenied")
            need(len)
            out.write(b, 24, len - 24)
            check(out.size() < (8 shl 20)) { "netBroken" }
            if (b[3].toInt() and 2 != 0) return out.toByteArray()
            b = b.copyOfRange(len, b.size)
        }
    }

    internal fun parse(d: ByteArray): List<Pair<String, Int>> = try {
        val r = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN)
        // Код ошибки стоит последним.
        when (r.getInt(d.size - 4)) { 0 -> Unit; 5 -> throw NetException("netDenied"); else -> throw NetException("netBroken") }
        r.position(12)
        val n = r.getInt()
        if (r.getInt() == 0 || n == 0) emptyList() else {
            require(n in 1..d.size / 12)
            r.getInt()
            val rows = List(n) { Triple(r.getInt(), r.getInt(), r.getInt()) }
            fun str(): String {
                r.getInt(); r.getInt()
                val c = r.getInt()
                require(c in 0..r.remaining() / 2)
                val b = ByteArray(c * 2).also { r.get(it) }
                r.position((r.position() + 3) / 4 * 4)
                return String(b, Charsets.UTF_16LE).trimEnd('\u0000')
            }
            rows.map { (name, type, note) -> val s = if (name != 0) str() else ""; if (note != 0) str(); s to type }
        }
    } catch (e: NetException) { throw e } catch (e: RuntimeException) { throw NetException("netBroken", e) }
}
