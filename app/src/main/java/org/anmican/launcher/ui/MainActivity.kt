/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

/*
 * AnmicanLauncher :app
 */

package org.anmican.launcher.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.R
import org.anmican.launcher.settings.Settings
import org.anmican.launcher.ui.settings.GamePaddingCalibration
import org.anmican.launcher.ui.theme.AnmicanLauncherTheme
import org.anmican.launcher.utils.SidePadding
import org.anmican.launcher.utils.pixelsFor

class MainActivity : ComponentActivity() {
    private val launcherVm: LauncherViewModel by viewModels()
    private var storageAccess by mutableStateOf(false)
    private var launcherInsets by mutableStateOf<android.view.WindowInsets?>(null)

    override fun onResume() {
        super.onResume()
        applyImmersiveWindow()
        storageAccess = android.os.Environment.isExternalStorageManager()
        launcherVm.setStorageAccess(storageAccess)
        launcherVm.refreshInstalledVersions()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Some launchers create a new launcher entry above the running game
        // (also possible when the task was originally opened via an explicit
        // intent). Drop only that duplicate; keep the current task's top screen.
        if (!isTaskRoot && intent.action == Intent.ACTION_MAIN &&
            intent.hasCategory(Intent.CATEGORY_LAUNCHER)
        ) {
            finish()
            return
        }
        storageAccess = android.os.Environment.isExternalStorageManager()
        launcherVm.setStorageAccess(storageAccess)
        enableEdgeToEdge()
        applyImmersiveWindow()
        if (savedInstanceState == null) launcherVm.sharedComponentImport.receive(intent)
        setContent {
            AnmicanLauncherTheme {
                val launcherState by launcherVm.state.collectAsState()
                val launcherRisk by launcherVm.driverRisk.request.collectAsState()
                val focusManager = LocalFocusManager.current
                val keyboard = LocalSoftwareKeyboardController.current
                var calibratingPadding by rememberSaveable { mutableStateOf(false) }
                Surface(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize()) {
                        LauncherApp(
                            taskRegistry = (application as AnmicanApplication).tasks,
                            modifier = Modifier
                                .fillMaxSize()
                                .imePadding(),
                            windowInsets = launcherInsets,
                            vm = launcherVm,
                            storageAccess = storageAccess,
                            onStoragePermission = ::requestStorageAccess,


                            onCalibrateGamePadding = {
                                focusManager.clearFocus(force = true)
                                keyboard?.hide()
                                applyImmersiveWindow()
                                calibratingPadding = true
                            })
                        // Calibration fills the original window, outside the launcher's safe-area padding.
                        if (calibratingPadding && launcherState.settingsReady) {
                            GamePaddingCalibration(
                                value = launcherState.gameSidePaddingPx,
                                defaultPadding = launcherState.defaultGameSidePaddingPx,
                                onSave = {
                                    val padding = it
                                    lifecycleScope.launch {
                                        Settings.updateData {
                                            it.copy(
                                                game = it.game.copy(
                                                    sidePaddingPx = padding
                                                )
                                            )
                                        }
                                    }
                                    calibratingPadding = false
                                },
                                onClose = { calibratingPadding = false })
                        }
                    }
                }
                val risk = launcherRisk
                if (risk == null) {
                    SharedComponentImportDialog(launcherVm.sharedComponentImport)
                } else {
                    val prompt = launcherVm.driverRisk
                    AlertDialog(
                        onDismissRequest = { prompt.respond(risk, false) },
                        title = { Text(stringResource(R.string.unknown_vulkan_driver)) },
                        text = {
                            Text(
                                "${risk.identity.name}\nSHA-256: ${risk.identity.sha256}\n\n" +
                                        stringResource(R.string.unknown_driver_warning),
                                modifier = Modifier.verticalScroll(rememberScrollState()),
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                prompt.respond(
                                    risk,
                                    true
                                )
                            }) { Text(stringResource(R.string.accept_risk_and_import)) }
                        },
                        dismissButton = {
                            TextButton(onClick = { prompt.respond(risk, false) }) { Text(stringResource(R.string.cancel)) }
                        },
                    )
                }
            }
        }
        val content = findViewById<View>(android.R.id.content)
        ViewCompat.setOnApplyWindowInsetsListener(content) { _, insets ->
            val windowInsets = insets.toWindowInsets()
            if (launcherInsets == null) {
                launcherVm.setDefaultGameSidePadding(
                    SidePadding.Auto.pixelsFor(
                        windowInsets
                    )
                )
            }
            launcherInsets = windowInsets
            insets
        }
        ViewCompat.requestApplyInsets(content)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        launcherVm.sharedComponentImport.receive(intent)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveWindow()
    }

    private fun applyImmersiveWindow() {
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun requestStorageAccess() {
        try {
            GameAccessSettings.open(this)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(
                this,
                getString(R.string.grant_launcher_file_access),
                Toast.LENGTH_LONG
            ).show()
        }
    }
}


