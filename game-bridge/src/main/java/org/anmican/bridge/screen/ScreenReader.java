/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.bridge.screen;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;

/** Minecraft 26.3 public API. Never read chat, menu titles, inventory contents or world names. */
final class ScreenReader {
    private final MenuReader menus;
    private final MethodHandle gui;
    private final MethodHandle level;
    private final MethodHandle screen;
    private final MethodHandle overlay;
    private final MethodHandle window;
    private final MethodHandle guiScale;

    ScreenReader(Class<?> client) throws ReflectiveOperationException {
        menus = new MenuReader(client.getClassLoader());
        var lookup = MethodHandles.publicLookup();
        var guiField = client.getField("gui");
        var getWindow = client.getMethod("getWindow");
        gui = lookup.unreflectGetter(guiField);
        level = lookup.unreflectGetter(client.getField("level"));
        screen = lookup.unreflect(guiField.getType().getMethod("screen"));
        overlay = lookup.unreflect(guiField.getType().getMethod("overlay"));
        window = lookup.unreflect(getWindow);
        guiScale = lookup.unreflect(getWindow.getReturnType().getMethod("getGuiScale"));
    }

    String read(Object client) throws Exception {
        try {
            return sample(client);
        } catch (Exception | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException("Cannot read Minecraft screen state", failure);
        }
    }

    private String sample(Object client) throws Throwable {
        Object ui = gui.invoke(client);
        Object display = window.invoke(client);
        if (ui == null || display == null) return null;
        Object current = screen.invoke(ui);
        Object above = overlay.invoke(ui);
        String screenInfo = hierarchy(current);
        String menu = menus.id(current);
        if (menu != null) screenInfo += ";" + menu;
        return (level.invoke(client) != null) + "|" + guiScale.invoke(display)
                + "|" + screenInfo + "|" + hierarchy(above);
    }

    private static final ClassValue<String> TYPES = new ClassValue<>() {
        @Override protected String computeValue(Class<?> type) {
            var names = new java.util.StringJoiner(",");
            do {
                names.add(type.getName());
                type = type.getSuperclass();
            } while (type != null && type != Object.class);
            return names.toString();
        }
    };

    private static String hierarchy(Object value) {
        return value == null ? "" : TYPES.get(value.getClass());
    }
}
