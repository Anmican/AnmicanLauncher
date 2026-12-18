/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.FrameLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.core.view.OneShotPreDrawListener
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import java.lang.ref.WeakReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.anmican.launcher.R
import org.anmican.launcher.game.launch.GameCurtainAppearance
import org.anmican.launcher.settings.LandscapeImage
import org.anmican.launcher.settings.LandscapeImages
import org.anmican.launcher.ui.GameCurtainContent
import org.anmican.launcher.ui.LAUNCH_TRANSITION_MS
import org.anmican.launcher.ui.LaunchEasing
import org.anmican.launcher.ui.theme.AnmicanLauncherTheme
import org.libsdl.app.AnmicanSurface
import androidx.core.graphics.createBitmap

internal class GameCurtainHost(
    private val context: Context,
    private val sessionId: String,
    private val instanceId: String,
    private val appearance: GameCurtainAppearance,
    private val renderSurface: () -> AnmicanSurface?,
    private val onExit: () -> Unit,
    private val onHidden: () -> Unit,
) : LifecycleOwner, SavedStateRegistryOwner {
    private enum class Phase { Covered, Revealing, Hidden }

    private val registry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    override val lifecycle get() = registry
    override val savedStateRegistry get() = savedState.savedStateRegistry
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private val frameGate = CurtainFrameGate(sessionId)
    private var phase by mutableStateOf(Phase.Covered)
    private var image by mutableStateOf<LandscapeImage>(
        appearance.imageId?.let { LandscapeImage.Decoding(it) } ?: LandscapeImage.Generated
    )
    private var insets by mutableStateOf<WindowInsets?>(null)
    private var actionBounds: Rect? = null
    private var waitingLong by mutableStateOf(false)
    private var firstUiFrame = false
    private var requestedSurface = false
    private var firstReadable = false
    private var readyGeneration: Long? = null
    private var windowContentRoot: FrameLayout? = null
    private var view: ComposeView? = null
    private var firstPreDraw: OneShotPreDrawListener? = null
    private var frameObserver: ViewTreeObserver? = null
    private var sampleBitmap: Bitmap? = null
    private val pixels = IntArray(SAMPLE_WIDTH * SAMPLE_HEIGHT)
    private val sample = Runnable { copyFrame() }
    private val waiting = Runnable { waitingLong = true }
    private val revealComplete = Runnable { finishReveal() }
    private val frameSubmitted = Runnable { markFirstUiFrame() }
    private val frameCommitted = Runnable { handler.post(frameSubmitted) }
    val blocksInput get() = phase != Phase.Hidden

    init {
        savedState.performAttach()
        // The GameActivity only creates a curtain for a fresh session.
        savedState.performRestore(null)
        registry.currentState = Lifecycle.State.CREATED
        appearance.imageId?.let { id ->
            scope.launch {
                image = LandscapeImages.loadCurtainImage(context, id)
                startupTrace(sessionId, "curtain landscape resolved custom=${image is LandscapeImage.Custom}")
                revealIfReady()
                scheduleCopy()
            }
        }
    }

    fun attach(host: FrameLayout) {
        check(windowContentRoot == null && !host.isAttachedToWindow && blocksInput)
        // Compose creates the window Recomposer from the content root, before composing the child.
        host.setViewTreeLifecycleOwner(this)
        host.setViewTreeSavedStateRegistryOwner(this)
        // Observe insets at the content root, as MainActivity does.
        host.setOnApplyWindowInsetsListener { _, applied ->
            insets = applied
            applied
        }
        windowContentRoot = host
        val curtain = ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                AnmicanLauncherTheme(darkTheme = appearance.darkTheme) {
                    val slide = remember { Animatable(0f) }
                    LaunchedEffect(phase) {
                        if (phase == Phase.Revealing) {
                            slide.animateTo(1f, tween(LAUNCH_TRANSITION_MS, easing = LaunchEasing))
                            handler.post(revealComplete)
                        } else {
                            slide.snapTo(0f)
                        }
                    }
                    GameCurtainContent(
                        instanceId = instanceId, minecraftVersion = appearance.minecraftVersion,
                        loaderName = appearance.loaderName, loaderVersion = appearance.loaderVersion,
                        hasVersion = true, image = image, windowInsets = insets,
                        status = stringResource(if (waitingLong) R.string.game_curtain_waiting else R.string.opening_game),
                        showProgress = true, actionLabel = stringResource(R.string.cancel),
                        actionEnabled = phase == Phase.Covered, onAction = onExit,
                        modifier = Modifier.fillMaxSize().graphicsLayer { translationY = size.height * slide.value },
                        onActionBounds = { actionBounds = it },
                    )
                }
            }
            firstPreDraw = doOnPreDraw {
                firstPreDraw = null
                if (isHardwareAccelerated) {
                    frameObserver = viewTreeObserver.also { it.registerFrameCommitCallback(frameCommitted) }
                } else {
                    handler.post(frameSubmitted)
                }
            }
        }
        view = curtain
        host.addView(curtain, FrameLayout.LayoutParams(-1, -1))
    }

    fun onStart() { registry.currentState = Lifecycle.State.STARTED }

    fun onResume() {
        registry.currentState = Lifecycle.State.RESUMED
        frameGate.resume()
        if (!waitingLong) handler.postDelayed(waiting, WAIT_HINT_MS)
        scheduleCopy()
    }

    fun onPause() {
        frameGate.pause()
        handler.removeCallbacks(sample)
        handler.removeCallbacks(waiting)
        handler.removeCallbacks(revealComplete)
        readyGeneration = null
        if (phase == Phase.Revealing) phase = Phase.Covered
        registry.currentState = Lifecycle.State.STARTED
    }

    fun onStop() { registry.currentState = Lifecycle.State.CREATED }

    fun onRenderSurfaceRequested(requestedAt: Long) {
        if (!blocksInput || requestedSurface) return
        requestedSurface = true
        startupTrace(sessionId, "renderSurface first requested", elapsedMs = requestedAt)
        scheduleCopy()
    }

    private fun markFirstUiFrame() {
        frameObserver = null
        if (!blocksInput || firstUiFrame) return
        firstUiFrame = true
        startupTrace(sessionId, "curtain UI first frame submitted size=${view?.width}x${view?.height} " +
            "cutout=${insets?.displayCutout?.boundingRects} landscapeLoading=${image.loading} " +
            "actionBoundsPx=$actionBounds")
        revealIfReady()
    }

    private fun scheduleCopy() {
        if (phase != Phase.Covered || lifecycle.currentState != Lifecycle.State.RESUMED ||
            !requestedSurface || frameGate.hasPending || handler.hasCallbacks(sample)
        ) return
        handler.postDelayed(sample, SAMPLE_INTERVAL_MS)
    }

    private fun copyFrame() {
        if (phase != Phase.Covered || lifecycle.currentState != Lifecycle.State.RESUMED) return
        val source = renderSurface()?.renderBuffer()
        if (source == null) {
            scheduleCopy()
            return
        }
        val copy = frameGate.begin(source.generation) ?: return
        val bitmap = sampleBitmap ?: createBitmap(SAMPLE_WIDTH, SAMPLE_HEIGHT).also { sampleBitmap = it }
        try {
            val owner = WeakReference(this)
            PixelCopy.request(source.surface, bitmap, { result ->
                owner.get()?.completeCopy(copy, bitmap, result) ?: bitmap.recycle()
            }, handler)
        } catch (_: IllegalArgumentException) {
            completeCopy(copy, bitmap, PixelCopy.ERROR_SOURCE_INVALID)
        }
    }

    private fun completeCopy(copy: CurtainFrameGate.Copy, bitmap: Bitmap, result: Int) {
        val current = if (blocksInput) renderSurface()?.renderBuffer()?.generation else null
        val readable = frameGate.complete(copy, sessionId, current, readable = result == PixelCopy.SUCCESS)
        if (phase == Phase.Hidden) {
            releaseSample()
            return
        }
        if (readable) {
            if (!firstReadable) {
                firstReadable = true
                startupTrace(sessionId, "first readable game buffer")
            }
            bitmap.getPixels(pixels, 0, SAMPLE_WIDTH, 0, 0, SAMPLE_WIDTH, SAMPLE_HEIGHT)
            readyGeneration = current.takeIf { isGameFrameContent(pixels) }
            revealIfReady()
        } else {
            readyGeneration = null
        }
        scheduleCopy()
    }

    private fun revealIfReady() {
        if (phase != Phase.Covered || !firstUiFrame || image.loading ||
            lifecycle.currentState != Lifecycle.State.RESUMED
        ) return
        val generation = readyGeneration ?: return
        if (renderSurface()?.renderBuffer()?.generation != generation) return
        phase = Phase.Revealing
        handler.removeCallbacks(sample)
        startupTrace(sessionId, "curtain reveal started")
    }

    private fun finishReveal() {
        if (phase != Phase.Revealing) return
        val generation = readyGeneration
        if (generation == null || generation != renderSurface()?.renderBuffer()?.generation) {
            readyGeneration = null
            phase = Phase.Covered
            scheduleCopy()
            return
        }
        startupTrace(sessionId, "curtain removed")
        dispose()
        onHidden()
    }

    private fun releaseSample() {
        if (frameGate.hasPending) return
        sampleBitmap?.recycle()
        sampleBitmap = null
    }

    fun dispose() {
        if (phase == Phase.Hidden) return
        phase = Phase.Hidden
        frameGate.stop()
        // Keep an already posted PixelCopy completion so it can release its bitmap.
        handler.removeCallbacks(sample)
        handler.removeCallbacks(waiting)
        handler.removeCallbacks(revealComplete)
        firstPreDraw?.removeListener()
        firstPreDraw = null
        frameObserver?.takeIf { it.isAlive }?.unregisterFrameCommitCallback(frameCommitted)
        frameObserver = null
        handler.removeCallbacks(frameSubmitted)
        view?.let {
            it.disposeComposition()
            (it.parent as? FrameLayout)?.removeView(it)
        }
        view = null
        scope.cancel()
        // Dropping the painter and decoded image references lets in-flight rendering finish safely.
        image = LandscapeImage.Generated
        insets = null
        releaseSample()
        registry.currentState = Lifecycle.State.DESTROYED
        windowContentRoot?.let {
            it.setOnApplyWindowInsetsListener(null)
            it.setViewTreeLifecycleOwner(null)
            it.setViewTreeSavedStateRegistryOwner(null)
        }
        windowContentRoot = null
    }

    private companion object {
        const val WAIT_HINT_MS = 12_000L
        const val SAMPLE_INTERVAL_MS = 200L
        const val SAMPLE_WIDTH = 24
        const val SAMPLE_HEIGHT = 16
    }
}
