package com.hilauncher.tv.system

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.File
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher

/**
 * Zero-dependency, ultra-lightweight Local ADB (127.0.0.1:5555) client.
 * Connects on-demand only when running a privileged TV action (am force-stop / KEYCODE_SLEEP)
 * and immediately closes the socket — zero background RAM or CPU overhead.
 */
class LocalAdbClient(private val context: Context) {

    private val keyPair: KeyPair by lazy { loadOrCreateKeyPair() }

    suspend fun runShell(command: String, timeoutMs: Int = 5000): String? = withContext(Dispatchers.IO) {
        var socket: Socket? = null
        try {
            socket = Socket().apply {
                connect(InetSocketAddress("127.0.0.1", 5555), 1500)
                soTimeout = timeoutMs
            }
            val input = DataInputStream(socket.getInputStream())
            val output = socket.getOutputStream()

            // 1. Handshake: CNXN
            sendPacket(output, A_CNXN, A_VERSION, MAX_DATA, "host::hilauncher\u0000".toByteArray())

            var connected = false
            var sentSignature = false
            var sentPubKey = false

            while (!connected) {
                val pkt = readPacket(input) ?: return@withContext null
                when (pkt.command) {
                    A_CNXN -> connected = true
                    A_AUTH -> {
                        if (pkt.arg0 == AUTH_TOKEN) {
                            if (!sentSignature) {
                                sentSignature = true
                                val sig = signToken(pkt.data, keyPair.private)
                                sendPacket(output, A_AUTH, AUTH_SIGNATURE, 0, sig)
                            } else if (!sentPubKey) {
                                sentPubKey = true
                                // Give user time to click "Always allow" on TV prompt on first run
                                socket.soTimeout = 15000
                                val pubKeyBytes = encodeAdbPublicKey(keyPair.public as RSAPublicKey)
                                sendPacket(output, A_AUTH, AUTH_RSAPUBLICKEY, 0, pubKeyBytes)
                            } else {
                                return@withContext null
                            }
                        }
                    }
                    else -> return@withContext null
                }
            }

            // 2. OPEN shell stream
            socket.soTimeout = timeoutMs
            val localId = 1
            sendPacket(output, A_OPEN, localId, 0, "shell:$command\u0000".toByteArray())

            val result = StringBuilder()
            var remoteId = 0

            while (true) {
                val pkt = readPacket(input) ?: break
                when (pkt.command) {
                    A_OKAY -> {
                        if (remoteId == 0) remoteId = pkt.arg0
                    }
                    A_WRTE -> {
                        remoteId = pkt.arg0
                        if (pkt.data.isNotEmpty()) {
                            result.append(String(pkt.data, Charsets.UTF_8))
                        }
                        sendPacket(output, A_OKAY, localId, remoteId, ByteArray(0))
                    }
                    A_CLSE -> {
                        if (remoteId != 0) {
                            sendPacket(output, A_CLSE, localId, remoteId, ByteArray(0))
                        }
                        break
                    }
                }
            }
            result.toString()
        } catch (_: Exception) {
            null
        } finally {
            runCatching { socket?.close() }
        }
    }

    private data class AdbPacket(
        val command: Int,
        val arg0: Int,
        val arg1: Int,
        val data: ByteArray
    )

    private fun sendPacket(out: OutputStream, cmd: Int, arg0: Int, arg1: Int, data: ByteArray) {
        var checksum = 0
        for (b in data) {
            checksum += (b.toInt() and 0xFF)
        }
        val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(cmd)
            putInt(arg0)
            putInt(arg1)
            putInt(data.size)
            putInt(checksum)
            putInt(cmd xor -0x1)
        }.array()
        out.write(header)
        if (data.isNotEmpty()) {
            out.write(data)
        }
        out.flush()
    }

    private fun readPacket(input: DataInputStream): AdbPacket? {
        val headerBytes = ByteArray(24)
        input.readFully(headerBytes)
        val buf = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN)
        val cmd = buf.int
        val arg0 = buf.int
        val arg1 = buf.int
        val len = buf.int
        buf.int // checksum
        buf.int // magic

        val data = if (len > 0) {
            ByteArray(len).also { input.readFully(it) }
        } else {
            ByteArray(0)
        }
        return AdbPacket(cmd, arg0, arg1, data)
    }

    private fun signToken(token: ByteArray, privateKey: PrivateKey): ByteArray {
        val cipher = Cipher.getInstance("RSA/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, privateKey)
        // PKCS#1 v1.5 SHA-1 DigestInfo prefix + 20-byte token, padded to 256 bytes
        val padded = ByteArray(256)
        val payload = SHA1_PADDING_PREFIX + token
        val padLen = 256 - 3 - payload.size
        padded[0] = 0x00
        padded[1] = 0x01
        for (i in 0 until padLen) {
            padded[2 + i] = 0xFF.toByte()
        }
        padded[2 + padLen] = 0x00
        System.arraycopy(payload, 0, padded, 3 + padLen, payload.size)
        return cipher.doFinal(padded)
    }

    private fun encodeAdbPublicKey(pubKey: RSAPublicKey): ByteArray {
        val r32 = BigInteger.ZERO.setBit(32)
        val n = pubKey.modulus
        val r = BigInteger.ZERO.setBit(KEY_LENGTH_WORDS * 32)
        val rr = r.modPow(BigInteger.valueOf(2), n)
        val n0inv = r32.subtract(n.modInverse(r32)).toInt()

        val buf = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(KEY_LENGTH_WORDS)
        buf.putInt(n0inv)

        var remN = n
        for (i in 0 until KEY_LENGTH_WORDS) {
            val dr = remN.divideAndRemainder(r32)
            remN = dr[0]
            buf.putInt(dr[1].toInt())
        }

        var remRR = rr
        for (i in 0 until KEY_LENGTH_WORDS) {
            val dr = remRR.divideAndRemainder(r32)
            remRR = dr[0]
            buf.putInt(dr[1].toInt())
        }

        buf.putInt(pubKey.publicExponent.toInt())

        val b64 = Base64.encodeToString(buf.array(), Base64.NO_WRAP)
        return "$b64 hilauncher@tv\u0000".toByteArray(Charsets.UTF_8)
    }

    private fun loadOrCreateKeyPair(): KeyPair {
        val privFile = File(context.filesDir, "adb_priv.key")
        val pubFile = File(context.filesDir, "adb_pub.key")

        if (privFile.exists() && pubFile.exists()) {
            val loaded = runCatching {
                val kf = KeyFactory.getInstance("RSA")
                val priv = kf.generatePrivate(PKCS8EncodedKeySpec(privFile.readBytes()))
                val pub = kf.generatePublic(X509EncodedKeySpec(pubFile.readBytes()))
                KeyPair(pub, priv)
            }.getOrNull()
            if (loaded != null) return loaded
        }

        val gen = KeyPairGenerator.getInstance("RSA")
        gen.initialize(2048)
        val pair = gen.generateKeyPair()
        runCatching {
            privFile.writeBytes(pair.private.encoded)
            pubFile.writeBytes(pair.public.encoded)
        }
        return pair
    }

    companion object {
        private const val A_CNXN = 0x4e584e43
        private const val A_AUTH = 0x48545541
        private const val A_OPEN = 0x4e45504f
        private const val A_OKAY = 0x59414b4f
        private const val A_CLSE = 0x45534c43
        private const val A_WRTE = 0x45545257

        private const val A_VERSION = 0x01000000
        private const val MAX_DATA = 4096

        private const val AUTH_TOKEN = 1
        private const val AUTH_SIGNATURE = 2
        private const val AUTH_RSAPUBLICKEY = 3

        private const val KEY_LENGTH_WORDS = 64 // 2048 bits / 32

        private val SHA1_PADDING_PREFIX = byteArrayOf(
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
            0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
        )
    }
}
