/*
 * The two connections to a bike's board, ported to Kotlin from AfferFree v0.3.0
 * (https://github.com/doudar/AfferFree: SensorDataLink, UsbPort, Exchange).
 * Copyright (c) 2026 Anthony Doud, MIT License; the full text is in app/src/main/assets/licenses/AfferFree-LICENSE.txt.
 */
// Adapted for PeloDeck; read-only service fallback, December 2026.
package dev.digitalducktape.openride.core.sensor

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.os.SystemClock
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * One read-only session with the bike's board. All calls block, come from one worker thread at a
 * time, and fail with [IOException]; a failed link is closed and a new one opened.
 */
internal interface BikeBoardLink {
    /** For the log: which way the board is being read. */
    val name: String

    fun open()

    /** Reads the board once. */
    fun read(): BikeMetrics

    /** Safe to call at any time, also when [open] failed or never ran. */
    fun close()
}

/**
 * The original Bike (RB1V), through `com.peloton.service.SensorData`: the small system service
 * that owns the tablet's serial port to the sensor board. It answers one request at a time, and
 * only while nothing else (Affernet) has the port open.
 */
internal class SensorDataLink(private val context: Context) : BikeBoardLink, ServiceConnection {
    override val name = "SensorData"

    private val connected = CompletableFuture<Messenger>()
    private val pending = ConcurrentHashMap<String, CompletableFuture<String?>>()
    private val inbox = Messenger(Handler(Looper.getMainLooper()) { runCatching { receive(it) }; true })
    private var remote: Messenger? = null
    private var bound = false
    private var requests = 0L

    /** Set once this board has answered value by value, so a whole round can be sent at once. */
    private var separateReplies = false

    @Volatile
    private var lost: IOException? = null

    override fun open() {
        try {
            bound = true
            if (!context.bindService(intent(), this, Context.BIND_AUTO_CREATE)) throw IOException("SensorData bind refused")
        } catch (e: SecurityException) {
            throw IOException("SensorData bind denied", e)
        }
        remote = connected.await(BIND_TIMEOUT_MS, "SensorData bind")
    }

    /** One lost reply is not a lost board: a few rounds may fail before the link is given up. */
    override fun read(): BikeMetrics {
        var failure: IOException? = null
        repeat(ROUND_ATTEMPTS) {
            lost?.let { throw it }
            try {
                return readRound()
            } catch (e: IOException) {
                failure = e
            }
        }
        throw checkNotNull(failure)
    }

    private fun readRound(): BikeMetrics {
        val deadline = SystemClock.elapsedRealtime() + ROUND_TIMEOUT_MS
        fun reply(sent: CompletableFuture<String?>) =
            OriginalBikeProtocol.parseHex(sent.await(deadline - SystemClock.elapsedRealtime(), "sensor reply"))
        try {
            val rpm = send(OriginalBikeProtocol.Query.RPM)
            // Until the board's reply format is known, don't ask for values it may already send.
            if (!separateReplies) {
                val first = reply(rpm)
                if (OriginalBikeProtocol.isCombined(first)) return OriginalBikeProtocol.decodeCombined(first)
            }
            val power = send(OriginalBikeProtocol.Query.POWER)
            val resistance = send(OriginalBikeProtocol.Query.RESISTANCE)
            val metrics = OriginalBikeProtocol.decodeSeparate(reply(rpm), reply(power), reply(resistance))
            separateReplies = true
            return metrics
        } finally {
            // A reply that comes after its round is over is dropped: its id is no longer known.
            pending.clear()
        }
    }

    private fun send(query: OriginalBikeProtocol.Query): CompletableFuture<String?> {
        val id = "openride-${System.identityHashCode(this)}-${requests++}"
        val reply = CompletableFuture<String?>()
        pending[id] = reply
        lost?.let { throw it }
        val message = Message.obtain(null, MSG_READ_ONCE).apply {
            data.putString("requestId", id)
            data.putString("command", query.command)
            replyTo = inbox
        }
        try {
            (remote ?: throw IOException("SensorData not connected")).send(message)
        } catch (e: RemoteException) {
            throw IOException("SensorData disconnected", e)
        }
        return reply
    }

    private fun receive(message: Message) {
        if (message.what != MSG_RESPONSE) return
        val id = message.data.getString("requestId") ?: return
        pending[id]?.complete(message.data.getString("responseHexString"))
    }

    override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
        try {
            if (binder == null) fail("SensorData returned no binder") else connected.complete(Messenger(binder))
        } catch (e: RuntimeException) { fail("SensorData invalid binder: ${e.javaClass.simpleName}") }
    }

    override fun onServiceDisconnected(name: ComponentName?) = fail("SensorData disconnected")
    override fun onBindingDied(name: ComponentName?) = fail("SensorData binding died")
    override fun onNullBinding(name: ComponentName?) = fail("SensorData refused the binding")

    private fun fail(reason: String) {
        val error = IOException(reason)
        lost = error
        connected.completeExceptionally(error)
        pending.values.forEach { it.completeExceptionally(error) }
    }

    override fun close() {
        if (!bound) return
        bound = false
        try {
            context.unbindService(this)
        } catch (_: IllegalArgumentException) {
            // A refused binding may already be gone.
        }
    }

    /** Waits, interruptibly (so a cancelled reader stops at once), and fails as [IOException]. */
    private fun <T> CompletableFuture<T>.await(timeoutMs: Long, what: String): T = try {
        get(timeoutMs.coerceAtLeast(0), TimeUnit.MILLISECONDS)
    } catch (e: TimeoutException) {
        throw IOException("$what timed out (serial port busy?)", e)
    } catch (e: ExecutionException) {
        throw IOException(e.cause?.message, e.cause)
    }

    companion object {
        private const val SERVICE_PACKAGE = "com.peloton.service.SensorData"
        private const val MSG_READ_ONCE = 12
        private const val MSG_RESPONSE = 14
        private const val BIND_TIMEOUT_MS = 3_000L
        private const val ROUND_TIMEOUT_MS = 1_000L
        private const val ROUND_ATTEMPTS = 3

        /** The service also ships on equipment with other boards, so the model has to match too. */
        private val ORIGINAL_BIKE = Regex("(?:PLTN-)?RB1V[OQ](?:-[0-9]+)?", RegexOption.IGNORE_CASE)

        fun isOriginalBike(model: String?): Boolean = model != null && ORIGINAL_BIKE.matches(model)

        /**
         * Whether this is one of the newer tablets (G700, PLTN-ATR) on a regular Bike. Peloton puts
         * the same tablets on the Bike+ and other machines, so [platform], Peloton's own setting,
         * has to say "v1", or say nothing while the tablet's `SensorData` offers to read a bike.
         */
        fun isOriginalBikeOnNewTablet(
            model: String?,
            device: String?,
            platform: () -> String?,
            readsBikes: () -> Boolean,
        ): Boolean {
            val newTablet = listOfNotNull(model, device).any {
                it.contains("G700", ignoreCase = true) || it.startsWith("PLTN-ATR", ignoreCase = true)
            }
            if (!newTablet) return false
            val name = platform()?.trim().orEmpty()
            return if (name.isEmpty()) readsBikes() else name.equals("v1", ignoreCase = true)
        }

        /** Whether the stock service on this tablet says it reads a bike's board. */
        fun readsBikes(context: Context): Boolean =
            context.packageManager.resolveService(intent().setComponent(null).setPackage(SERVICE_PACKAGE), 0) != null

        fun intent(): Intent = Intent("android.intent.action.peloton.SensorData")
            .addCategory("com.peloton.sensor.category.BIKE")
            .setComponent(ComponentName(SERVICE_PACKAGE, "com.peloton.sensor.SensorService"))
    }
}

