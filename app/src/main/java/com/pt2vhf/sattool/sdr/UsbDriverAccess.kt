package com.pt2vhf.sattool.sdr

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.net.Uri
import com.pt2vhf.sattool.core.sdr.SdrError
import com.pt2vhf.sattool.core.sdr.UsbDriver
import com.pt2vhf.sattool.core.sdr.UsbSession

/**
 * The dongle is opened by a driver app (the free "SDR driver", Signalware) through the iqsrc:// intent,
 * the same way the PT2VHF SDR Tool does it. The driver asks for USB permission and serves rtl_tcp locally.
 */
object UsbDriverAccess {
    /** Driver activities that answer iqsrc://, with their labels. */
    fun drivers(context: Context): List<Pair<String, ComponentName>> {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        return pm.queryIntentActivities(Intent(Intent.ACTION_VIEW, Uri.parse("iqsrc://")), PackageManager.MATCH_DEFAULT_ONLY)
            .map { it.loadLabel(pm).toString() to ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
    }

    fun request(driver: ComponentName, port: Int, center: Long): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(UsbDriver.uri(port, center))).setComponent(driver)

    /** Session opened by the driver, or the reason it failed. */
    fun result(context: Context, port: Int, resultCode: Int, data: Intent?): Pair<UsbSession?, SdrError?> {
        if (resultCode == Activity.RESULT_OK && port != 0) {
            return UsbSession(port, data?.getIntArrayExtra("supportedTcpCommands")?.toSet(), dongleName(context, data?.getStringExtra("deviceName"))) to null
        }
        val code = data?.takeIf { it.hasExtra(ERROR_CODE) }?.getIntExtra(ERROR_CODE, 0)
        return null to SdrError.fromDriver(code)
    }

    fun openStore(context: Context) {
        for (address in listOf("market://details?id=", "https://play.google.com/store/apps/details?id=")) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address + UsbDriver.PACKAGE)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: ActivityNotFoundException) {
            }
        }
    }

    /** The name written in the dongle, such as "RTLSDRBlog Blog V4". */
    private fun dongleName(context: Context, driverName: String?): String? {
        val devices = context.getSystemService(UsbManager::class.java)?.deviceList?.values.orEmpty()
        val device = devices.firstOrNull { driverName != null && driverName.endsWith(it.deviceName) } ?: devices.firstOrNull { it.vendorId == 0x0bda }
            ?: return null
        return listOfNotNull(device.manufacturerName, device.productName).joinToString(" ").trim().takeIf { it.isNotEmpty() }
    }

    private const val ERROR_CODE = "detailed_exception_code"
}
