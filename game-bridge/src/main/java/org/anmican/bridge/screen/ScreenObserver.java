/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.bridge.screen;

import java.lang.instrument.Instrumentation;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;

/** No transformations. Discover the actual client class, including in a mod loader. */
public final class ScreenObserver {
    private ScreenObserver() {}

    private static final String CLIENT = "net.minecraft.client.Minecraft";

    private static native void publish(String state);

    public static void start(Instrumentation instrumentation) {
        Thread worker = new Thread(() -> {
            try {
                watch(instrumentation);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (Exception | LinkageError error) {
                System.err.println("[AnmicanScreen] Probe stopped: " + error);
            }
        }, "Anmican screen observer");
        worker.setDaemon(true);
        worker.start();
    }

    private static void watch(Instrumentation instrumentation) throws Exception {
        // Avoid loading Minecraft from the bridge class path or initializing it during bootstrap.
        for (int attempt = 0; attempt < 300; attempt++) {
            Thread.sleep(1000);
            Class<?> client = null;
            Class<?> gui = null;
            for (Class<?> type : instrumentation.getAllLoadedClasses()) {
                if (CLIENT.equals(type.getName())) client = type;
                if ("net.minecraft.client.gui.Gui".equals(type.getName())) gui = type;
            }
            if (client == null || gui == null || gui.getClassLoader() != client.getClassLoader()) continue;
            Object instance = client.getMethod("getInstance").invoke(null);
            if (instance == null) continue;
            ScreenReader reader = new ScreenReader(client);
            String last = null;
            while (true) {
                // At most one sample can be pending, including during slow world loads.
                FutureTask<String> sample = new FutureTask<>(() -> reader.read(instance));
                ((Executor) instance).execute(sample);
                String state = sample.get();
                if (state != null && !state.equals(last)) {
                    publish(state);
                    last = state;
                }
                Thread.sleep(100);
            }
        }
        System.err.println("[AnmicanScreen] No compatible Minecraft client found");
    }
}
