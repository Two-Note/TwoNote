package org.twonote.shared

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import org.twonote.shared.intents.AppIntentBridge
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets

/**
 * Singleton loopback HTTP server (127.0.0.1:43123) used to receive OAuth/OIDC redirects on JVM.
 *
 * Emits every received request URI to [callbacks] for fresh one-shot waiting and also forwards
 * it to [AppIntentBridge] so the host app can route the intent through [org.twonote.kernel.PluginManager].
 *
 * Usage:
 * ```
 * JvmLoopbackIntentServer.retain()    // call before opening the browser
 * try {
 *     val url = JvmLoopbackIntentServer.callbacks.first()
 * } finally {
 *     JvmLoopbackIntentServer.release()  // stop the server when done
 * }
 * ```
 */
object JvmLoopbackIntentServer {
    const val port = 43123
    const val host = "127.0.0.1"
    val baseUrl = "http://$host:$port"

    private var server: HttpServer? = null
    private var refCount = 0

    /**
     * Fresh-only callback flow — no replay.
     *
     * Used by the JVM auth installer to await a single
     * loopback callback without risking delivery of a stale replayed value from a previous
     * OAuth session.  [AppIntentBridge] is notified separately for kernel-level routing.
     */
    private val _callbacks = MutableSharedFlow<String>(extraBufferCapacity = 10)
    val callbacks: SharedFlow<String> = _callbacks.asSharedFlow()

    /**
     * Start the server (if not already running) and increment the reference count.
     * Safe to call from any thread.
     */
    @Synchronized
    fun retain() {
        if (server == null) {
            server = HttpServer.create(InetSocketAddress(host, port), 0).apply {
                // Catch-all context – forward every request as a plugin intent.
                createContext("/") { exchange -> handleRequest(exchange) }
                start()
            }
        }
        refCount++
    }

    /**
     * Decrement the reference count and stop the server when it reaches zero.
     * Safe to call from any thread.
     */
    @Synchronized
    fun release() {
        refCount = maxOf(0, refCount - 1)
        if (refCount == 0) {
            server?.stop(0)
            server = null
        }
    }

    private fun handleRequest(exchange: HttpExchange) {
        val rawUri = "$baseUrl${exchange.requestURI}"

        // Send the HTML response FIRST so the browser gets the page before we notify
        // listeners. Notifying first can trigger server.stop(0) (via release()) while
        // the TCP write is still in progress, causing the browser to receive a
        // connection-reset and show a blank/error page.
        val html = renderCallbackHtml().toByteArray(StandardCharsets.UTF_8)

        exchange.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
        exchange.sendResponseHeaders(200, html.size.toLong())
        exchange.responseBody.use { it.write(html) }

        // Emit on callbacks FIRST (fresh, no replay) so the waiting capability handler
        // receives this specific callback and not a stale replayed one.
        _callbacks.tryEmit(rawUri)

        // Then route through AppIntentBridge for general kernel dispatch.
        AppIntentBridge.onIncomingIntent(rawUri)
    }

    private fun renderCallbackHtml(): String {
        return """
            <!doctype html>
            <html lang="en">
              <head>
                <meta charset="utf-8" />
                <meta name="viewport" content="width=device-width, initial-scale=1" />
                <title>TwoNote Login Complete</title>
                <style>
                  :root {
                    --bg: #FCFCFC;
                    --surface: #FFFFFF;
                    --text: #1A1E20;
                    --muted: #5C6971;
                    --accent: #E2001A;
                    --border: #E5E5E5;
                  }
                  @media (prefers-color-scheme: dark) {
                    :root {
                      --bg: #1E2428;
                      --surface: #262D33;
                      --text: #E8EDEF;
                      --muted: #D0D8DC;
                      --accent: #E2001A;
                      --border: #3A444B;
                    }
                  }
                  * { box-sizing: border-box; }
                  body {
                    margin: 0;
                    min-height: 100vh;
                    display: grid;
                    place-items: center;
                    padding: 24px;
                    background: var(--bg);
                    color: var(--text);
                    font: 16px/1.45 Inter, system-ui, -apple-system, Segoe UI, Roboto, sans-serif;
                  }
                  .card {
                    width: min(560px, 100%);
                    background: var(--surface);
                    border: 1px solid var(--border);
                    border-radius: 16px;
                    padding: 24px;
                    box-shadow: 0 10px 30px rgba(0, 0, 0, 0.15);
                  }
                  h1 {
                    margin: 0 0 10px;
                    font-size: 24px;
                    color: var(--accent);
                  }
                  p { margin: 8px 0; color: var(--muted); }
                </style>
              </head>
              <body>
                <main class="card">
                  <h1>Operation completed</h1>
                  <p>You can close this page.</p>
                </main>
              </body>
            </html>
        """.trimIndent()
    }
}
