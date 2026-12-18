/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.app.Dialog
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.anmican.launcher.game.launch.GameCurtainAppearance
import org.anmican.launcher.ui.MainActivity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class GameCurtainHostTest {
    @Test
    fun curtainComposesInAnOwnerlessWindowAndClearsRootOwnersOnDisposal() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var root: FrameLayout
            lateinit var host: GameCurtainHost
            lateinit var curtain: ComposeView
            var cleanup = {}
            try {
                scenario.onActivity { activity ->
                    // A platform Dialog gives us a real window without the Activity's ViewTree owners.
                    val window = Dialog(activity)
                    root = FrameLayout(activity)
                    host = GameCurtainHost(
                        context = activity,
                        sessionId = "curtain-owner-test",
                        instanceId = "Test instance",
                        appearance = GameCurtainAppearance("26.3", null, null, null, false),
                        renderSurface = { null }, onExit = {}, onHidden = {},
                    )
                    cleanup = { host.dispose(); window.dismiss() }
                    host.attach(root)
                    curtain = root.getChildAt(0) as ComposeView
                    window.setContentView(root)
                    window.show()
                    host.onStart()
                    host.onResume()
                }
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                scenario.onActivity {
                    assertTrue(curtain.isAttachedToWindow)
                    assertSame(host, root.findViewTreeLifecycleOwner())
                    assertSame(host, root.findViewTreeSavedStateRegistryOwner())
                    assertSame(host, curtain.findViewTreeLifecycleOwner())
                    assertSame(host, curtain.findViewTreeSavedStateRegistryOwner())
                    assertTrue(curtain.hasComposition)

                    host.onPause()
                    host.onStop()
                    assertSame(Lifecycle.State.CREATED, host.lifecycle.currentState)
                    assertTrue(curtain.hasComposition)
                    host.onStart()
                    host.onResume()
                    assertSame(Lifecycle.State.RESUMED, host.lifecycle.currentState)

                    host.dispose()
                    assertSame(Lifecycle.State.DESTROYED, host.lifecycle.currentState)
                    assertFalse(curtain.hasComposition)
                    assertNull(curtain.parent)
                    assertNull(root.findViewTreeLifecycleOwner())
                    assertNull(root.findViewTreeSavedStateRegistryOwner())
                }
            } finally {
                scenario.onActivity { cleanup() }
            }
        }
    }
}
