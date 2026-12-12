package com.pt2vhf.sattool

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        if (savedInstanceState == null) requestPermissions()
        setContent {
            SatToolTheme {
                SatToolRoot(vm, trackRequest.intValue) { trackRequest.intValue = 0 }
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
