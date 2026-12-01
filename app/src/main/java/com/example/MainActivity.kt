package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import android.annotation.SuppressLint
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import com.example.ui.SurveyApp
import com.example.ui.SurveyViewModel
import com.example.ui.theme.MyApplicationTheme
import com.example.util.AndroidNotificationHelper
import com.example.work.BackgroundSyncScheduler

@SuppressLint("InvalidFragmentVersionForActivityResult")
class MainActivity : ComponentActivity() {

    private val viewModel: SurveyViewModel by viewModels()

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Permission handled
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AndroidNotificationHelper.ensureChannels(applicationContext)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        BackgroundSyncScheduler.ensureScheduled(applicationContext)
        handleNotificationIntent(intent)

        try {
            // Edge-to-edge with transparent system bars and auto light/dark icons for clock, battery, network
            enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.auto(
                    Color.TRANSPARENT,
                    Color.TRANSPARENT
                ),
                navigationBarStyle = SystemBarStyle.auto(
                    Color.TRANSPARENT,
                    Color.TRANSPARENT
                )
            )
        } catch (e: Exception) {
            // Ignore edge-to-edge failure on unsupported devices/ROMs
        }
        setContent {
            val isDarkMode by viewModel.isDarkMode.collectAsState()
            MyApplicationTheme(darkTheme = isDarkMode) {
                SurveyApp(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        intent ?: return
        val targetTab = intent.getIntExtra(AndroidNotificationHelper.EXTRA_NAVIGATE_TAB, -1)
        val questionnaireId = intent.getLongExtra(AndroidNotificationHelper.EXTRA_QUESTIONNAIRE_ID, -1L)
        val annonceId = intent.getStringExtra(AndroidNotificationHelper.EXTRA_ANNONCE_ID)
        if (targetTab >= 0 || questionnaireId > 0L || !annonceId.isNullOrBlank()) {
            viewModel.handleNotificationTap(
                targetTab = targetTab,
                questionnaireId = questionnaireId,
                annonceId = annonceId
            )
            intent.removeExtra(AndroidNotificationHelper.EXTRA_NAVIGATE_TAB)
            intent.removeExtra(AndroidNotificationHelper.EXTRA_QUESTIONNAIRE_ID)
            intent.removeExtra(AndroidNotificationHelper.EXTRA_ANNONCE_ID)
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        viewModel.onUserActivity()
    }

    override fun onResume() {
        super.onResume()
        viewModel.onUserActivity()
        viewModel.checkInactivityTimeout()
    }
}
