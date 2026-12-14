package com.amp.kiosk.core.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import com.amp.kiosk.R

/**
 * Reports the currently active audio output route using supported platform
 * APIs. Android exposes connected output devices but no public "active
 * device" query, so the route is picked by a stable priority (BLE hearing /
 * headset > Bluetooth A2DP > USB > wired > built-in speaker). Device product
 * names are used when the platform returns them; on Android 12+ Bluetooth
 * names require the BLUETOOTH_CONNECT permission, so generic labels are the
 * fallback there.
 */
object AudioRoutes {

    // AudioDeviceInfo type constants as raw ints; some only exist on newer
    // APIs, and referencing the fields directly would break older devices.
    private const val TYPE_WIRED_HEADSET = 3
    private const val TYPE_WIRED_HEADPHONES = 4
    private const val TYPE_BLUETOOTH_A2DP = 8
    private const val TYPE_USB_DEVICE = 11
    private const val TYPE_USB_HEADSET = 12
    private const val TYPE_HEARING_AID = 23
    private const val TYPE_BLE_HEADSET = 26
    private const val TYPE_BLE_SPEAKER = 27
    private const val TYPE_SPEAKER = 2

    private val PRIORITY = intArrayOf(
        TYPE_BLE_HEADSET,
        TYPE_BLE_SPEAKER,
        TYPE_HEARING_AID,
        TYPE_BLUETOOTH_A2DP,
        TYPE_USB_HEADSET,
        TYPE_USB_DEVICE,
        TYPE_WIRED_HEADSET,
        TYPE_WIRED_HEADPHONES,
        TYPE_SPEAKER
    )

    fun routeLabel(context: Context): String {
        val manager = context.getSystemService(AudioManager::class.java) ?: return fallback(context)
        val device = activeDevice(manager)
        return labelFor(context, device)
    }

    fun activeDevice(manager: AudioManager): AudioDeviceInfo? {
        val devices = runCatching {
            manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        }.getOrNull() ?: return null
        for (type in PRIORITY) {
            devices.firstOrNull { it.type == type }?.let { return it }
        }
        return devices.firstOrNull()
    }

    // Raw device-type ints are deliberate: several constants exist only on
    // newer APIs and referencing them would crash older devices.
    @SuppressLint("SwitchIntDef")
    fun labelFor(context: Context, device: AudioDeviceInfo?): String {
        if (device == null) return fallback(context)
        val productName = runCatching { device.productName?.toString()?.trim() }
            .getOrNull()?.takeIf { it.isNotBlank() }
        return when (device.type) {
            TYPE_SPEAKER -> context.getString(R.string.volume_route_speakers)
            TYPE_WIRED_HEADSET, TYPE_WIRED_HEADPHONES ->
                productName ?: context.getString(R.string.volume_route_wired)
            TYPE_BLUETOOTH_A2DP, TYPE_BLE_HEADSET, TYPE_BLE_SPEAKER ->
                productName ?: context.getString(R.string.volume_route_bluetooth)
            TYPE_USB_DEVICE, TYPE_USB_HEADSET ->
                productName ?: context.getString(R.string.volume_route_usb)
            TYPE_HEARING_AID -> productName ?: context.getString(R.string.volume_route_bluetooth)
            else -> productName ?: fallback(context)
        }
    }

    private fun fallback(context: Context): String =
        context.getString(R.string.volume_route_unknown)

    /**
     * Registers [callback] for route changes and returns a handle whose
     * [AutoCloseable.close] unregisters it. The callback fires with the new
     * label on any output-device add/remove.
     */
    fun observe(context: Context, callback: (String) -> Unit): AutoCloseable {
        val manager = context.getSystemService(AudioManager::class.java)
            ?: return AutoCloseable {}
        val deviceCallback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                callback(routeLabel(context))
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                callback(routeLabel(context))
            }
        }
        runCatching { manager.registerAudioDeviceCallback(deviceCallback, null) }
        return AutoCloseable {
            runCatching { manager.unregisterAudioDeviceCallback(deviceCallback) }
        }
    }
}
