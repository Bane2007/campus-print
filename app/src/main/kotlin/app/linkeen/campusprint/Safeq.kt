package app.linkeen.campusprint

import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * Talks to the SafeQ End User Interface (port 9443) to list and delete the user's
 * own jobs. Unlike printing, this needs a login (username + password), because it
 * is account data. The password is used only to log in to the campus server and is
 * never stored by this class.
 *
 * The server uses a self-signed certificate on a fixed campus IP, so TLS trust is
 * accepted for that one host only.
 */
class Safeq(private val user: String) {
    companion object {
        const val BASE = "https://10.20.204.14:9443/end-user/ui"
    }

    class AuthException(msg: String) : Exception(msg)

    data class Job(val id: String, val title: String, val when_: String)

    private val cookies = HashMap<String, String>()
    private var deleteCsrf: String? = null

    // TLS that trusts the campus server's self-signed cert (this host only).
    private val sslFactory = SSLContext.getInstance("TLS").apply {
        init(null, arrayOf(object : X509TrustManager {
            override fun checkClientTrusted(c: Array<out java.security.cert.X509Certificate>?, a: String?) {}
            override fun checkServerTrusted(c: Array<out java.security.cert.X509Certificate>?, a: String?) {}
            override fun getAcceptedIssuers() = arrayOf<java.security.cert.X509Certificate>()
        }), java.security.SecureRandom())
    }.socketFactory
    private val allowHost = HostnameVerifier { host, _ -> host == "10.20.204.14" }

    private fun open(path: String, method: String): HttpURLConnection {
        val c = URL(if (path.startsWith("http")) path else "$BASE$path").openConnection() as HttpURLConnection
        if (c is HttpsURLConnection) { c.sslSocketFactory = sslFactory; c.hostnameVerifier = allowHost }
        c.requestMethod = method
        c.instanceFollowRedirects = false
        c.connectTimeout = 15000; c.readTimeout = 15000
        if (cookies.isNotEmpty())
            c.setRequestProperty("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
        return c
    }

    private fun grabCookies(c: HttpURLConnection) {
        c.headerFields["Set-Cookie"]?.forEach { sc ->
            val kv = sc.substringBefore(";")
            val k = kv.substringBefore("=").trim()
            val v = kv.substringAfter("=", "").trim()
            if (k.isNotEmpty()) cookies[k] = v
        }
    }

    private fun body(c: HttpURLConnection): String {
        val s = (if (c.responseCode in 200..399) c.inputStream else c.errorStream) ?: return ""
        return s.bufferedReader().use { it.readText() }
    }

    /** Logs in with the password (used here only). Throws AuthException on failure. */
    fun login(password: String) {
        cookies.clear()
        // 1) GET login page -> cookie + _csrf
        var c = open("/login", "GET"); c.connect(); grabCookies(c)
        val page = body(c)
        val csrf = Regex("""name="_csrf"\s+value="([^"]+)"""").find(page)?.groupValues?.get(1)
            ?: throw AuthException("Could not read the login form.")
        // 2) POST credentials to Spring Security
        c = open("/j_spring_security_check", "POST")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        val form = "username=${enc(user)}&password=${enc(password)}&_csrf=${enc(csrf)}"
        c.outputStream.use { it.write(form.toByteArray()) }
        grabCookies(c)
        val loc = c.getHeaderField("Location") ?: ""
        if (loc.contains("login", true) && loc.contains("error", true))
            throw AuthException("Wrong entry number or password.")
        if (c.responseCode == 200 && body(c).contains("j_spring_security_check"))
            throw AuthException("Wrong entry number or password.")
        // 3) GET dashboard -> delete CSRF token
        c = open("/dashboard", "GET"); c.connect(); grabCookies(c)
        val dash = body(c)
        if (dash.contains("j_spring_security_check")) throw AuthException("Login did not take. Try again.")
        deleteCsrf = Regex("""id="last-jobs-delete"[^>]*data-csrf-token="([^"]+)"""").find(dash)?.groupValues?.get(1)
            ?: Regex("""data-csrf-token="([^"]+)"""").find(dash)?.groupValues?.get(1)
    }

    /** folder = "WAITING" or "PRINTED". Returns jobs newest-first. */
    fun jobs(folder: String): List<Job> {
        val c = open("/dashboard/job-list?folder=$folder", "GET"); c.connect(); grabCookies(c)
        val html = body(c)
        if (c.responseCode == 302 || html.contains("login-form") || html.contains("j_spring_security_check"))
            throw AuthException("Session expired. Log in again.")
        val out = ArrayList<Job>()
        val re = Regex("""data-job-id="(\d+)"[\s\S]*?job-title">([^<]+)<[\s\S]*?job-basic-overview">([^<]*)<""")
        for (m in re.findAll(html)) {
            val g = m.groupValues
            out.add(Job(g[1], g[2].trim(), g[3].trim()))
        }
        return out.distinctBy { it.id }
    }

    /** Delete one job by id. */
    fun delete(id: String) {
        val token = deleteCsrf ?: throw AuthException("Session expired. Log in again.")
        val c = open("/dashboard/delete-job", "POST")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        c.setRequestProperty("X-CSRF-TOKEN", token)
        // server expects an array param: ids[]=<id>
        c.outputStream.use { it.write("ids%5B%5D=${enc(id)}".toByteArray()) }
        val code = c.responseCode
        if (code !in 200..299) throw AuthException("Delete failed (code $code).")
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}
