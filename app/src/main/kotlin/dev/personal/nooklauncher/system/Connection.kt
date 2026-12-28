package dev.personal.nooklauncher.system

import android.content.Context
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import java.io.IOException
import java.net.Inet4Address
import java.net.InterfaceAddress
import java.net.NetworkInterface

/** Whether the Nook is connected to a network. */
@Suppress("DEPRECATION")
fun online(context: Context) =
    (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).activeNetworkInfo?.isConnected == true

private fun wifi(context: Context) = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager

/** Whether Wi-Fi is switched on, connected or not. */
fun wifiIsOn(context: Context) = wifi(context).wifiState.let { it == WifiManager.WIFI_STATE_ENABLED || it == WifiManager.WIFI_STATE_ENABLING }

@Suppress("DEPRECATION")
fun turnOnWifi(context: Context) {
    wifi(context).isWifiEnabled = true
}

/** Where this Nook is on the local network, with the address that reaches everyone there; null without one. */
fun ownPlace(): InterfaceAddress? = try {
    NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
        .flatMap { it.interfaceAddresses }.firstOrNull { it.address is Inet4Address && !it.address.isLinkLocalAddress }
} catch (e: IOException) {
    null
}

fun ownAddress(): String? = ownPlace()?.address?.hostAddress
