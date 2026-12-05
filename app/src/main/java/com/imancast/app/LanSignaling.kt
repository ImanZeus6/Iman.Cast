
package com.imancast.app

import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class LanSignaling(
    private val onConnected: () -> Unit,
    private val onMessage: (JSONObject) -> Unit,
    private val onDisconnected: () -> Unit,
    private val onError: (String) -> Unit,
    private val onListening: () -> Unit = {}
) {

    companion object {
        const val DEFAULT_PORT = 8988
        private const val CONNECT_TIMEOUT_MS = 10000
    }

    private val running = AtomicBoolean(false)
    private val released = AtomicBoolean(false)

    private val executor: ExecutorService =
        Executors.newCachedThreadPool()

    private val writeLock = Any()

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var socket: Socket? = null

    @Volatile
    private var writer: BufferedWriter? = null

    @Volatile
    private var reader: BufferedReader? = null

    fun startServer(port: Int = DEFAULT_PORT) {
        if (released.get()) {
            reportError("نشست شبکه قبلاً آزاد شده است")
            return
        }

        if (!running.compareAndSet(false, true)) {
            reportError("ارتباط شبکه از قبل فعال است")
            return
        }

        executor.execute {
            var server: ServerSocket? = null

            try {
                server = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(port))
                }

                if (!running.get()) {
                    server.close()
                    return@execute
                }

                serverSocket = server

                // سرور اکنون واقعاً روی پورت موردنظر گوش می‌دهد.
                onListening()

                val client = server.accept()

                if (!running.get()) {
                    client.close()
                    return@execute
                }

                server.close()
                serverSocket = null
                server = null

                attachSocket(client)

            } catch (error: Exception) {
                if (running.get()) {
                    reportError(
                        "راه‌اندازی سرور محلی ناموفق بود: ${error.message}"
                    )
                }

                stop()
            } finally {
                try {
                    server?.close()
                } catch (_: Exception) {
                }
            }
        }
    }

    fun connect(
        host: String,
        port: Int = DEFAULT_PORT
    ) {
        if (released.get()) {
            reportError("نشست شبکه قبلاً آزاد شده است")
            return
        }

        if (host.isBlank()) {
            reportError("آدرس IP معتبر نیست")
            return
        }

        if (!running.compareAndSet(false, true)) {
            reportError("ارتباط شبکه از قبل فعال است")
            return
        }

        executor.execute {
            try {
                val client = Socket().apply {
                    tcpNoDelay = true
                    keepAlive = true
                }

                client.connect(
                    InetSocketAddress(host.trim(), port),
                    CONNECT_TIMEOUT_MS
                )

                if (!running.get()) {
                    client.close()
                    return@execute
                }

                attachSocket(client)

            } catch (error: Exception) {
                if (running.get()) {
                    reportError(
                        "اتصال به گوشی فرستنده ناموفق بود: ${error.message}"
                    )
                }

                stop()
            }
        }
    }

    private fun attachSocket(client: Socket) {
        try {
            if (!running.get()) {
                client.close()
                return
            }

            client.tcpNoDelay = true
            client.keepAlive = true

            socket = client

            val input = BufferedReader(
                InputStreamReader(
                    client.getInputStream(),
                    StandardCharsets.UTF_8
                )
            )

            val output = BufferedWriter(
                OutputStreamWriter(
                    client.getOutputStream(),
                    StandardCharsets.UTF_8
                )
            )

            reader = input
            writer = output

            onConnected()

            executor.execute {
                readMessages(input)
            }

        } catch (error: Exception) {
            reportError(
                "راه‌اندازی ارتباط شبکه ناموفق بود: ${error.message}"
            )
            stop()
        }
    }

    private fun readMessages(input: BufferedReader) {
        try {
            while (running.get()) {
                val line = input.readLine() ?: break

                if (line.isBlank()) {
                    continue
                }

                try {
                    onMessage(JSONObject(line))
                } catch (error: Exception) {
                    reportError(
                        "پیام دریافتی معتبر نیست: ${error.message}"
                    )
                }
            }

        } catch (error: IOException) {
            if (running.get()) {
                reportError(
                    "ارتباط شبکه قطع شد: ${error.message}"
                )
            }

        } finally {
            if (running.get()) {
                stop()
                onDisconnected()
            }
        }
    }

    fun sendMessage(message: JSONObject): Boolean {
        synchronized(writeLock) {
            if (!running.get()) {
                return false
            }

            val activeWriter = writer ?: return false

            return try {
                activeWriter.write(message.toString())
                activeWriter.newLine()
                activeWriter.flush()
                true

            } catch (error: Exception) {
                reportError(
                    "ارسال پیام شبکه ناموفق بود: ${error.message}"
                )
                false
            }
        }
    }

    fun isConnected(): Boolean {
        val activeSocket = socket ?: return false

        return running.get() &&
            activeSocket.isConnected &&
            !activeSocket.isClosed
    }

    fun isListening(): Boolean {
        val activeServer = serverSocket ?: return false

        return running.get() &&
            activeServer.isBound &&
            !activeServer.isClosed
    }

    fun stop() {
        running.set(false)

        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null

        synchronized(writeLock) {
            try {
                writer?.close()
            } catch (_: Exception) {
            }
            writer = null
        }

        try {
            reader?.close()
        } catch (_: Exception) {
        }
        reader = null

        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
    }

    fun release() {
        if (!released.compareAndSet(false, true)) {
            return
        }

        stop()
        executor.shutdownNow()
    }

    private fun reportError(message: String) {
        try {
            onError(message)
        } catch (_: Exception) {
        }
    }

    fun localIpv4Addresses(): List<String> {
        val addresses = mutableListOf<String>()

        try {
            val interfaces = Collections.list(
                NetworkInterface.getNetworkInterfaces()
            )

            for (networkInterface in interfaces) {
                if (
                    !networkInterface.isUp ||
                    networkInterface.isLoopback
                ) {
                    continue
                }

                val interfaceAddresses = Collections.list(
                    networkInterface.inetAddresses
                )

                for (address in interfaceAddresses) {
                    if (
                        address is Inet4Address &&
                        !address.isLoopbackAddress &&
                        !address.isLinkLocalAddress
                    ) {
                        addresses.add(
                            address.hostAddress ?: continue
                        )
                    }
                }
            }

        } catch (error: Exception) {
            reportError(
                "دریافت IP شبکه ناموفق بود: ${error.message}"
            )
        }

        return addresses.distinct()
    }
}
