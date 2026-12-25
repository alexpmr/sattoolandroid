package com.pt2vhf.sattool

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.UpdateAvailability
import androidx.activity.viewModels
import androidx.compose.runtime.mutableIntStateOf
import com.pt2vhf.sattool.ui.MainViewModel
import com.pt2vhf.sattool.ui.SatToolRoot
import com.pt2vhf.sattool.ui.theme.SatToolTheme

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private val trackRequest = mutableIntStateOf(0)

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.onLocationPermissionChanged()
    }

    // Google Play in-app updates: checked as soon as the app starts (only works when installed from the Play Store).
    private val updateManager: AppUpdateManager by lazy { AppUpdateManagerFactory.create(this) }
    private val updateLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) checkForUpdate(resumeOnly = false)
        handleIntent(intent)
        if (savedInstanceState == null) requestPermissions()
        setContent {
            SatToolTheme {
                SatToolRoot(vm, trackRequest.intValue) { trackRequest.intValue = 0 }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // No background receiving: the RTL-SDR stops (and frees the dongle) when the app leaves the screen.
        if (!isChangingConfigurations) container.sdr.stop()
    }

    override fun onResume() {
        super.onResume()
        checkForUpdate(resumeOnly = true)
    }

    /** Offers the newer Play version full screen; with [resumeOnly], only resumes an update already started. */
    private fun checkForUpdate(resumeOnly: Boolean) {
        runCatching {
            updateManager.appUpdateInfo.addOnSuccessListener { info ->
                val availability = info.updateAvailability()
                val start = when {
                    availability == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS -> true
                    resumeOnly -> false
                    else -> availability == UpdateAvailability.UPDATE_AVAILABLE && info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)
                }
                if (start) runCatching {
                    updateManager.startUpdateFlowForResult(info, updateLauncher, AppUpdateOptions.newBuilder(AppUpdateType.IMMEDIATE).build())
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val norad = intent?.getIntExtra(EXTRA_TRACK_NORAD, 0) ?: 0
        if (norad != 0) trackRequest.intValue = norad
    }

    private fun requestPermissions() {
        val perms = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
        permissionLauncher.launch(perms.toTypedArray())
    }

    companion object {
        const val EXTRA_TRACK_NORAD = "track_norad"
    }
}
