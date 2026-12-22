/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.bridge;

import java.lang.instrument.Instrumentation;
import org.anmican.bridge.screen.ScreenObserver;

/** Entry point for launcher features running in the game JVM. */
public final class GameBridge {
    private static native boolean isBound();

    public static void premain(String options, Instrumentation instrumentation) {
        try {
            System.load(options);
            if (!isBound()) {
                System.err.println("[GameBridge] JVM loaded a separate copy of the native bridge");
                return;
            }
            ScreenObserver.start(instrumentation);
        } catch (RuntimeException | LinkageError error) {
            System.err.println("[GameBridge] Native bridge unavailable: " + error);
        }
    }
}
