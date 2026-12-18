package io.github.carrisma1978.carpi.swc

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.util.Log

/**
 * Reads the RP2040's USB serial (CDC ACM) stream: lines like "V=1.973".
 * Matched by USB ID (1B4F:0026), never by tty number (the GPS is a serial device too).
 */
class SwcSerial(private val context: Context, private val onVolts: (Float) -> Unit,
                private val onState: (Boolean) -> Unit) {
    private var thread: Thread? = null
    @Volatile private var running = false

    fun findDevice(): UsbDevice? = context.getSystemService(UsbManager::class.java).deviceList.values
        .firstOrNull { it.vendorId == VID && it.productId == PID }

    /** Starts reading if the board is plugged in and permission is granted. */
    @Synchronized
    fun open(): Boolean {
        if (running) return true
        val usb = context.getSystemService(UsbManager::class.java)
        val dev = findDevice() ?: return false
        if (!usb.hasPermission(dev)) { Log.i(TAG, "no USB permission yet"); return false }

        var comm: UsbInterface? = null
        var data: UsbInterface? = null
        var inEp: UsbEndpoint? = null
        for (i in 0 until dev.interfaceCount) {
            val itf = dev.getInterface(i)
            when (itf.interfaceClass) {
                UsbConstants.USB_CLASS_COMM -> if (comm == null) comm = itf
                UsbConstants.USB_CLASS_CDC_DATA -> if (data == null) {
                    for (e in 0 until itf.endpointCount) {
                        val ep = itf.getEndpoint(e)
                        if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK && ep.direction == UsbConstants.USB_DIR_IN) {
                            data = itf; inEp = ep
                        }
                    }
                }
            }
        }
        if (data == null || inEp == null) { Log.w(TAG, "no serial interface on the board"); return false }
        val conn = usb.openDevice(dev) ?: return false
        if (!conn.claimInterface(data, true)) { conn.close(); return false }
        comm?.let {
            conn.claimInterface(it, true)
            // SET_CONTROL_LINE_STATE: DTR + RTS on, so the board knows someone is listening.
            conn.controlTransfer(0x21, 0x22, 0x03, it.id, null, 0, 500)
        }
        running = true
        onState(true)
        thread = Thread({ readLoop(conn, data, inEp) }, "CarPiSwc").apply { start() }
        Log.i(TAG, "reading the steering-wheel board")
        return true
    }

    @Synchronized
    fun close() { running = false }

    val isOpen get() = running

    private fun readLoop(conn: UsbDeviceConnection, itf: UsbInterface, ep: UsbEndpoint) {
        val buf = ByteArray(ep.maxPacketSize.coerceAtLeast(64))
        val line = StringBuilder()
        var errors = 0
        try {
            while (running) {
                val n = conn.bulkTransfer(ep, buf, buf.size, 300)
                if (n < 0) {
                    // Timeouts return -1 too; a missing device means it was unplugged.
                    if (findDevice() == null || ++errors > 50) break
                    continue
                }
                errors = 0
                for (i in 0 until n) {
                    val c = buf[i].toInt().toChar()
                    if (c == '\n') {
                        val s = line.toString().trim()
                        line.clear()
                        if (s.startsWith("V=")) s.substring(2).toFloatOrNull()?.let(onVolts)
                    } else if (c != '\r' && line.length < 64) line.append(c)
                }
            }
        } finally {
            try { conn.releaseInterface(itf) } catch (_: Exception) {}
            conn.close()
            running = false
            onState(false)
            Log.i(TAG, "steering-wheel board closed")
        }
    }

    companion object {
        private const val TAG = "CarPiSwc"
        const val VID = 0x1B4F
        const val PID = 0x0026
    }
}
