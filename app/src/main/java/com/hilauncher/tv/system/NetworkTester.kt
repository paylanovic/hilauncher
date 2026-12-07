package com.hilauncher.tv.system

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class NetworkTestResult(
    val pingMs: Int?,
    val downloadMbps: Double?,
    val success: Boolean
)

/**
 * True-throughput internet speed & ping tester tuned for 32-bit ARM Android TVs:
 * - Ping: 4 TCP handshakes to 1.1.1.1:443 / 8.8.8.8:443 (drops cold first sample, takes median).
 * - Download: 4 parallel plain-HTTP streams pulling Cloudflare 25 MB chunks (avoids ARMv7 TLS CPU
 *   bottleneck & Cloudflare's 100 MB cap), starts 500ms warmup after first byte, then measures
 *   3.0s of sustained throughput.
 */
object NetworkTester {

    private const val STREAM_COUNT = 4
    private const val WARMUP_MS = 500L
    private const val MEASURE_MS = 3000L

    suspend fun runTest(): NetworkTestResult = withContext(Dispatchers.IO) {
        val ping = measureTcpPing("1.1.1.1", 443)
            ?: measureTcpPing("8.8.8.8", 443)

        val mbps = measureParallelDownload("http://speed.cloudflare.com/__down?bytes=25000000")
            ?: measureParallelDownload("https://speed.cloudflare.com/__down?bytes=25000000")
            ?: measureParallelDownload("http://proof.ovh.net/files/10Mb.dat")

        NetworkTestResult(
            pingMs = ping,
            downloadMbps = mbps,
            success = ping != null || mbps != null
        )
    }

    private fun measureTcpPing(host: String, port: Int): Int? {
        val samples = ArrayList<Int>(4)
        repeat(4) {
            val start = System.nanoTime()
            val ok = runCatching {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host, port), 1800)
                }
                true
            }.getOrDefault(false)
            if (ok) {
                val ms = ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)
                samples.add(ms)
            }
        }
        if (samples.isEmpty()) return null
        val trimmed = if (samples.size > 1) samples.drop(1) else samples
        return trimmed.sorted()[trimmed.size / 2]
    }

    private suspend fun measureParallelDownload(urlString: String): Double? = coroutineScope {
        val firstByteNs = AtomicLong(0L)
        val measuredBytes = AtomicLong(0L)
        val measureStartNs = AtomicLong(0L)
        val measureEndNs = AtomicLong(0L)
        val stopFlag = AtomicBoolean(false)

        val warmupNs = WARMUP_MS * 1_000_000L
        val measureDurationNs = MEASURE_MS * 1_000_000L
        val overallDeadlineNs = System.nanoTime() + 6_000_000_000L

        val jobs = (0 until STREAM_COUNT).map {
            async(Dispatchers.IO) {
                val buf = ByteArray(64 * 1024)
                while (!stopFlag.get() && System.nanoTime() < overallDeadlineNs) {
                    val ok = runCatching {
                        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 3000
                            readTimeout = 3500
                            useCaches = false
                            setRequestProperty("Cache-Control", "no-cache")
                            setRequestProperty("User-Agent", "HiLauncher/1.0")
                        }
                        if (conn.responseCode !in 200..299) {
                            conn.disconnect()
                            return@runCatching false
                        }

                        conn.inputStream.use { input ->
                            while (!stopFlag.get()) {
                                val read = input.read(buf)
                                if (read == -1) break
                                val now = System.nanoTime()
                                firstByteNs.compareAndSet(0L, now)
                                val warmupEnd = firstByteNs.get() + warmupNs
                                if (now >= warmupEnd) {
                                    measureStartNs.compareAndSet(0L, now)
                                    measuredBytes.addAndGet(read.toLong())
                                    measureEndNs.set(now)
                                    if (now - measureStartNs.get() >= measureDurationNs) {
                                        stopFlag.set(true)
                                        break
                                    }
                                }
                            }
                        }
                        conn.disconnect()
                        true
                    }.getOrDefault(false)
                    if (!ok) break
                }
            }
        }

        jobs.awaitAll()

        val bytes = measuredBytes.get()
        val start = measureStartNs.get()
        val end = measureEndNs.get()
        if (bytes < 64 * 1024 || start == 0L || end <= start) return@coroutineScope null

        val elapsedSec = (end - start) / 1_000_000_000.0
        if (elapsedSec < 0.3) return@coroutineScope null
        (bytes * 8.0) / (elapsedSec * 1_000_000.0)
    }
}
