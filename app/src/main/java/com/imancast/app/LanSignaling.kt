
package com.imancast.app

import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Inet4Address
import java.net.InetAddress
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
    private val onError: (String) -> Unit
) {

    companion object {
        const val DEFAULT_PORT = 8988
        private const val SOCKET_TIMEOUT = 0
    }

    private val running = AtomicBoolean(false)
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
        if (!running.compareAndSet(false, true)) {
            onError("ارتباط شبکه از قبل فعال است")
            return
        }

        executor.execute {
            try {
                val server = ServerSocket(port)
                serverSocket = server

                val client = server.accept()

                if (!running.get()) {
                    client.close()
                    return@execute
                }

                server.close()
                serverSocket = null

                attachSocket(client)

            } catch (error: Exception) {
                if (running.get()) {
                    reportError(
                        "خطا در ساخت سرور محلی: ${error.message}"
                    )
                }
                stop()
            }
        }
    }

    fun connect(
        host: String,
        port: Int = DEFAULT_PORT
    ) {
        if (!running.compareAndSet(false, true)) {
            onError("ارتباط شبکه از قبل فعال است")
            return
        }

        executor.execute {
            try {
                val client = Socket()
                client.tcpNoDelay = true
                client.keepAlive = true
                client.soTimeout = SOCKET_TIMEOUT

                client.connect(
                    java.net.InetSocketAddress(host, port),
                    10000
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
            client.tcpNoDelay = true
            client.keepAlive = true

            socket = client

            reader = BufferedReader(
                InputStreamReader(
                    client.getInputStream(),
                    StandardCharsets.UTF_8
                )
            )

            writer = BufferedWriter(
                OutputStreamWriter(
                    client.getOutputStream(),
                    StandardCharsets.UTF_8
                )
            )

            onConnected()

            executor.execute {
                readMessages()
            }

        } catch (error: Exception) {
            reportError(
                "راه‌اندازی ارتباط ناموفق بود: ${error.message}"
            )
            stop()
        }
    }

    private fun readMessages() {
        try {
            while (running.get()) {
                val line = reader?.readLine() ?: break

                if (line.isBlank()) {
                    continue
                }

                try {
                    val message = JSONObject(line)
                    onMessage(message)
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
            return try {
                val activeWriter = writer ?: return false

                if (!running.get()) {
                    return false
                }

                activeWriter.write(message.toString())
                activeWriter.newLine()
                activeWriter.flush()

                true
            } catch (error: Exception) {
                reportError(
                    "ارسال پیام ناموفق بود: ${error.message}"
                )
                false
            }
        }
    }

    fun isConnected(): Boolean {
        return running.get() &&
            socket?.isConnected == true &&
            socket?.isClosed == false
    }

    fun stop() {
        running.set(false)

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

        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }

        serverSocket = null
    }

    fun release() {
        stop()
        executor.shutdownNow()
    }

    private fun reportError(message: String) {
        onError(message)
    }

    fun localIpv4Addresses(): List<String> {
        val addresses = mutableListOf<String>()

        try {
            val interfaces =
                Collections.list(
                    NetworkInterface.getNetworkInterfaces()
                )

            for (networkInterface in interfaces) {
                if (
                    !networkInterface.isUp ||
                    networkInterface.isLoopback
                ) {
                    continue
                }

                val interfaceAddresses =
                    Collections.list(
                        networkInterface.inetAddresses
                    )

                for (address in interfaceAddresses) {
                    if (
                        address is Inet4Address &&
                        !address.isLoopbackAddress &&
                        !address.isLinkLocalAddress
                    ) {
                        addresses.add(address.hostAddress ?: continue)
                    }
                }
            }
        } catch (error: Exception) {
            reportError(
                "دریافت IP گوشی ناموفق بود: ${error.message}"
            )
        }

        return addresses.distinct()
    }
}
