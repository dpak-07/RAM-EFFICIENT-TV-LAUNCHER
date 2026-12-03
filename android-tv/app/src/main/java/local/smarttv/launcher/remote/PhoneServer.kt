package local.smarttv.launcher.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import fi.iki.elonen.NanoHTTPD
import java.net.Inet4Address
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.FutureTask
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

class PhoneServer(private val app: LauncherApplication, val endpoint: Endpoint, private val onPaired: () -> Unit) : NanoHTTPD(endpoint.address, PORT) {
    data class Endpoint(val address: String, val transport: String)
    val url = "http://${endpoint.address}:$PORT"
    private val page = app.assets.open("phone-remote.html").bufferedReader().use { it.readText() }
    private val random = SecureRandom()
    val pin = "%06d".format(java.util.Locale.ROOT, random.nextInt(1_000_000))
    private val pairUntil = SystemClock.elapsedRealtime() + 120_000
    private val sessionUntil = SystemClock.elapsedRealtime() + 4 * 60 * 60 * 1000
    private val main = Handler(Looper.getMainLooper())
    private val pool = ThreadPoolExecutor(4, 4, 0, TimeUnit.SECONDS, ArrayBlockingQueue(4))
    @Volatile private var token: String? = null
    fun isPaired() = token != null
    @Synchronized fun canPair() = !closed && token == null && attempts < 5 && SystemClock.elapsedRealtime() < pairUntil
    private var attempts = 0
    private var lastCommand = 0L
    @Volatile private var closed = false

    init {
        setAsyncRunner(object : AsyncRunner {
            private val running = mutableSetOf<ClientHandler>()
            override fun exec(handler: ClientHandler) {
                synchronized(this) { running.add(handler) }
                try {
                    pool.execute(handler)
                } catch (_: RejectedExecutionException) {
                    synchronized(this) { running.remove(handler) }
                    handler.close()
                }
            }

            override fun closed(handler: ClientHandler) {
                synchronized(this) { running.remove(handler) }
            }

            override fun closeAll() {
                synchronized(this) { running.toList() }.forEach { it.close() }
            }
        })
    }

    fun close() {
        closed = true
        stop()
        pool.shutdownNow()
    }

    override fun serve(request: IHTTPSession): Response {
        val authority = url.removePrefix("http://")
        if (closed || request.headers["host"] != authority) {
            return response(Response.Status.FORBIDDEN, "Invalid remote address")
        }
        if (request.method == Method.GET && request.uri == "/") {
            return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", page).apply {
                closeConnection(true)
                addHeader("Cache-Control", "no-store")
                addHeader("Content-Security-Policy", "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'")
                addHeader("X-Content-Type-Options", "nosniff")
            }
        }
        val origin = request.headers["origin"]
        val crossSite = request.headers["sec-fetch-site"]?.let { it != "same-origin" && it != "none" } == true
        // Same-origin browser requests may omit Origin. Custom authentication headers
        // still require a CORS preflight from another site, which this server rejects.
        if (request.method != Method.POST || (origin != null && origin != url) || crossSite ||
            request.headers["transfer-encoding"] != null ||
            request.headers["content-length"]?.let { it != "0" } == true) {
            return response(Response.Status.FORBIDDEN, "Open the remote directly in your phone browser")
        }
        val now = SystemClock.elapsedRealtime()
        if (now >= sessionUntil) return response(Response.Status.FORBIDDEN, "Restart Phone remote on the TV")
        if (request.uri == "/pair") return pair(request.headers["x-pair-pin"], now)
        if (request.uri !in setOf("/command", "/status")) {
            return response(Response.Status.NOT_FOUND, "Unknown action")
        }
        val command = request.headers["x-remote-command"]
        if (request.uri == "/command" && (command == null || command !in LauncherApplication.commands)) {
            return response(Response.Status.BAD_REQUEST, "Unknown action")
        }
        synchronized(this) {
            val supplied = request.headers["x-remote-token"]
            val expected = token
            if (supplied == null || expected == null || !MessageDigest.isEqual(supplied.toByteArray(), expected.toByteArray())) {
                return response(Response.Status.UNAUTHORIZED, "Pair with the TV first")
            }
            if (request.uri == "/status") return response(Response.Status.OK, "Connected")
            if (now - lastCommand < 65) return response(Response.Status.TOO_MANY_REQUESTS, "Slow down")
            lastCommand = now
        }
        val result = FutureTask { !closed && app.command(requireNotNull(command)) }
        main.post(result)
        return try {
            if (result.get(1, TimeUnit.SECONDS)) response(Response.Status.OK, "OK")
            else response(Response.Status.CONFLICT, "Open the launcher or close the TV dialog, then try again.")
        } catch (_: Exception) {
            result.cancel(false)
            response(Response.Status.SERVICE_UNAVAILABLE, "TV is busy")
        }
    }

    @Synchronized
    private fun pair(candidate: String?, now: Long): Response {
        if (token != null || now >= pairUntil || attempts >= 5) {
            return response(Response.Status.FORBIDDEN, "Restart Phone remote on the TV to get a new PIN")
        }
        attempts++
        if (candidate != pin) return response(Response.Status.UNAUTHORIZED, "Incorrect PIN")
        val issued = ByteArray(32).also(random::nextBytes)
        token = Base64.encodeToString(issued, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        main.post { if (!closed) onPaired() }
        return response(Response.Status.OK, requireNotNull(token))
    }

    private fun response(status: Response.Status, text: String): Response =
        newFixedLengthResponse(status, "text/plain; charset=utf-8", text).apply { closeConnection(true); addHeader("Cache-Control", "no-store") }

    companion object {
        private const val PORT = 8765

        fun localEndpoint(context: Context): Endpoint? {
            val manager = context.getSystemService(ConnectivityManager::class.java)
            val networks = (listOfNotNull(manager.activeNetwork) + manager.allNetworks).distinct()
            return networks.firstNotNullOfOrNull { network ->
                val caps = manager.getNetworkCapabilities(network) ?: return@firstNotNullOfOrNull null
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return@firstNotNullOfOrNull null
                manager.getLinkProperties(network)?.linkAddresses
                    ?.map { it.address }
                    ?.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
                    ?.hostAddress?.let { Endpoint(it, "Wi-Fi") }
            }
        }
    }
}
