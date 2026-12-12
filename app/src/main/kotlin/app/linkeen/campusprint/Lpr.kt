package app.linkeen.campusprint

import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Send a PDF to the campus SafeQ pull-print queue over LPR (RFC 1179), no password.
 * Exact port of campusprint.py. Device options (copies/duplex/colour/paper/dpi) go
 * as a PJL header; the server renders the PDF. Must run on campus wifi.
 */
object Lpr {
    const val SERVER = "10.20.204.14"
    const val PORT = 515
    const val QUEUE = "secure"
    private val UEL = byteArrayOf(0x1b, '%'.code.toByte(), '-'.code.toByte(),
        '1'.code.toByte(), '2'.code.toByte(), '3'.code.toByte(), '4'.code.toByte(), '5'.code.toByte(),
        'X'.code.toByte())

    class PrintException(msg: String) : Exception(msg)

    data class Options(
        val copies: Int = 1,
        val duplex: Boolean? = null,   // null = decide at printer
        val color: Boolean? = null,
        val paper: String? = null,     // A4, A3, A5, LETTER, LEGAL
        val dpi: Int? = null
    )

    private fun pjlWrap(pdf: ByteArray, o: Options): ByteArray {
        if (o.copies <= 1 && o.duplex == null && o.color == null && o.paper == null && o.dpi == null)
            return pdf
        val lines = StringBuilder("@PJL\r\n")
        if (o.copies > 1) lines.append("@PJL SET COPIES=${o.copies}\r\n")
        if (o.duplex != null) {
            lines.append("@PJL SET DUPLEX=${if (o.duplex) "ON" else "OFF"}\r\n")
            if (o.duplex) lines.append("@PJL SET BINDING=LONGEDGE\r\n")
        }
        if (o.color != null) lines.append("@PJL SET RENDERMODE=${if (o.color) "COLOR" else "GRAYSCALE"}\r\n")
        if (o.paper != null) lines.append("@PJL SET PAPER=${o.paper.uppercase()}\r\n")
        if (o.dpi != null) lines.append("@PJL SET RESOLUTION=${o.dpi}\r\n")
        lines.append("@PJL ENTER LANGUAGE=PDF\r\n")
        val out = ByteArrayOutputStream()
        out.write(UEL); out.write(lines.toString().toByteArray(Charsets.US_ASCII))
        out.write(pdf); out.write(UEL)
        return out.toByteArray()
    }

    /** Sends the job. Returns the job name on success, throws PrintException otherwise. */
    fun send(user: String, jobName: String, pdf: ByteArray, opts: Options = Options(),
             server: String = SERVER, port: Int = PORT, queue: String = QUEUE): String {
        if (pdf.size < 4 || pdf[0] != '%'.code.toByte() || pdf[1] != 'P'.code.toByte())
            throw PrintException("Not a PDF. Campus printing takes PDFs only.")
        val data = pjlWrap(pdf, opts)
        val name = jobName.take(120)
        val host = "android"
        val cf = "cfA001$host"
        val df = "dfA001$host"
        val ctrl = ("H$host\nP$user\nJ$name\nl$df\nU$df\nN$name.pdf\n").toByteArray(Charsets.US_ASCII)

        val sock = Socket()
        try {
            sock.connect(InetSocketAddress(server, port), 15000)
            sock.soTimeout = 15000
        } catch (e: Exception) {
            throw PrintException("Can't reach the print server. Are you on campus wifi?")
        }
        sock.use { s ->
            val out = s.getOutputStream()
            val inp = s.getInputStream()
            fun ack(step: String) {
                val a = inp.read()
                if (a != 0) throw PrintException("Server rejected $step (code $a).")
            }
            out.write(("\u0002$queue\n").toByteArray(Charsets.US_ASCII)); out.flush(); ack("queue open")
            out.write(("\u0002${ctrl.size} $cf\n").toByteArray(Charsets.US_ASCII)); out.flush(); ack("control header")
            out.write(ctrl); out.write(0); out.flush(); ack("control body")
            out.write(("\u0003${data.size} $df\n").toByteArray(Charsets.US_ASCII)); out.flush(); ack("data header")
            out.write(data); out.write(0); out.flush(); ack("data body")
        }
        return name
    }
}
