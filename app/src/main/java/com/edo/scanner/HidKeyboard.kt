package com.edo.scanner

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import java.util.concurrent.Executors

/**
 * El teléfono se presenta ante el PC como un teclado Bluetooth (perfil HID, Android 9+).
 * Así el código escaneado se "teclea" en el campo donde esté el cursor, como una pistola lectora.
 */
@SuppressLint("MissingPermission")
object HidKeyboard {
    enum class State { UNSUPPORTED, OFF, READY, CONNECTING, CONNECTED }

    @Volatile var state = State.OFF; private set
    @Volatile var device: BluetoothDevice? = null; private set
    var lastError: String? = null; private set

    private var hid: BluetoothHidDevice? = null
    private var registered = false
    private val main = Handler(Looper.getMainLooper())
    private val typer = Executors.newSingleThreadExecutor()
    private val listeners = mutableListOf<() -> Unit>()
    private var wanted: BluetoothDevice? = null

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    private fun changed() = main.post { listeners.toList().forEach { it() } }

    val supported get() = Build.VERSION.SDK_INT >= 28

    fun adapter(ctx: Context): BluetoothAdapter? =
        (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager?)?.adapter

    fun deviceName() = runCatching { device?.name }.getOrNull() ?: "PC"

    /** Registra el teclado. Llamar con los permisos de Bluetooth ya concedidos. */
    fun start(ctx: Context) {
        if (!supported) { state = State.UNSUPPORTED; lastError = "Se necesita Android 9 o superior"; changed(); return }
        val ad = adapter(ctx) ?: run { state = State.UNSUPPORTED; lastError = "Este teléfono no tiene Bluetooth"; changed(); return }
        if (!ad.isEnabled) { state = State.OFF; lastError = "Enciende el Bluetooth"; changed(); return }
        if (hid != null) { if (!registered) register(); return }
        val ok = ad.getProfileProxy(ctx.applicationContext, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                hid = proxy as BluetoothHidDevice
                register()
            }
            override fun onServiceDisconnected(profile: Int) { hid = null; registered = false; state = State.OFF; changed() }
        }, BluetoothProfile.HID_DEVICE)
        if (!ok) { state = State.UNSUPPORTED; lastError = "Este teléfono no permite funcionar como teclado Bluetooth"; changed() }
    }

    @RequiresApi(28)
    private fun register() {
        val h = hid ?: return
        val sdp = BluetoothHidDeviceAppSdpSettings("Edo-Scanner", "Lector de códigos Edo-Scanner", "Edo",
            BluetoothHidDevice.SUBCLASS1_KEYBOARD, DESCRIPTOR)
        val ok = h.registerApp(sdp, null, null, Executors.newSingleThreadExecutor(), callback)
        if (!ok) { state = State.UNSUPPORTED; lastError = "Este teléfono no permite funcionar como teclado Bluetooth"; changed() }
    }

    private val callback = @RequiresApi(28) object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, reg: Boolean) {
            registered = reg
            if (reg) {
                state = State.READY
                (wanted ?: pluggedDevice)?.let { connect(it) }
            } else { state = State.OFF; device = null }
            changed()
        }

        override fun onConnectionStateChanged(d: BluetoothDevice, s: Int) {
            when (s) {
                BluetoothProfile.STATE_CONNECTED -> { device = d; state = State.CONNECTED; lastError = null }
                BluetoothProfile.STATE_CONNECTING -> state = State.CONNECTING
                BluetoothProfile.STATE_DISCONNECTED -> { if (device == d || device == null) { device = null; if (registered) state = State.READY } }
            }
            changed()
        }

        override fun onGetReport(d: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
            hid?.replyReport(d, type, id, ByteArray(8))
        }
    }

    fun connect(d: BluetoothDevice) {
        wanted = d
        if (Build.VERSION.SDK_INT < 28 || !registered) return
        state = State.CONNECTING; changed()
        hid?.connect(d)
    }

    fun disconnect() {
        if (Build.VERSION.SDK_INT < 28) return
        wanted = null
        device?.let { hid?.disconnect(it) }
    }

    fun stop(ctx: Context) {
        if (Build.VERSION.SDK_INT < 28) return
        runCatching { disconnect(); hid?.unregisterApp() }
        hid?.let { adapter(ctx)?.closeProfileProxy(BluetoothProfile.HID_DEVICE, it) }
        hid = null; registered = false; state = State.OFF; changed()
    }

    /** Escribe el texto en el PC conectado. Devuelve false si no hay PC conectado. */
    fun type(text: String, layout: String, suffix: Int?): Boolean {
        if (Build.VERSION.SDK_INT < 28) return false
        val d = device ?: return false
        val h = hid ?: return false
        val keys = Keymap.keysFor(text, layout).toMutableList()
        suffix?.let { keys.add(Keymap.Key(it)) }
        typer.execute {
            for (k in keys) {
                h.sendReport(d, 1, byteArrayOf(k.mod.toByte(), 0, k.code.toByte(), 0, 0, 0, 0, 0))
                Thread.sleep(8)
                h.sendReport(d, 1, ByteArray(8))
                Thread.sleep(8)
            }
        }
        return true
    }

    /** Descriptor HID estándar de teclado (report ID 1: modificadores, reservado, 6 teclas). */
    private val DESCRIPTOR = byteArrayOf(
        0x05, 0x01, 0x09, 0x06, 0xA1.toByte(), 0x01, 0x85.toByte(), 0x01,
        0x05, 0x07, 0x19, 0xE0.toByte(), 0x29, 0xE7.toByte(), 0x15, 0x00, 0x25, 0x01,
        0x75, 0x01, 0x95.toByte(), 0x08, 0x81.toByte(), 0x02,
        0x95.toByte(), 0x01, 0x75, 0x08, 0x81.toByte(), 0x01,
        0x95.toByte(), 0x06, 0x75, 0x08, 0x15, 0x00, 0x25, 0x65,
        0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x81.toByte(), 0x00,
        0xC0.toByte(),
    )
}
