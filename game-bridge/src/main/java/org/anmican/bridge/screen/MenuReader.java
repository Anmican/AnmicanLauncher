/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.bridge.screen;

/** Optional registry lookup. A missing menu type must not stop screen sampling. */
final class MenuReader {
    private final ClassLoader loader;
    private Object lastScreen;
    private String lastId;

    MenuReader(ClassLoader loader) {
        this.loader = loader;
    }

    String id(Object screen) {
        if (screen != lastScreen) {
            lastScreen = screen;
            lastId = findId(screen);
        }
        return lastId;
    }

    private String findId(Object screen) {
        if (screen == null) return null;
        try {
            Class<?> container = loader.loadClass("net.minecraft.client.gui.screens.inventory.AbstractContainerScreen");
            if (!container.isInstance(screen)) return null;
            Object menu = container.getMethod("getMenu").invoke(screen);
            if (menu == null) return null;
            Class<?> base = loader.loadClass("net.minecraft.world.inventory.AbstractContainerMenu");
            Object type = base.getMethod("getType").invoke(menu);
            Class<?> registries = loader.loadClass("net.minecraft.core.registries.BuiltInRegistries");
            var field = registries.getField("MENU");
            Object key = field.getType().getMethod("getKey", Object.class).invoke(field.get(null), type);
            return key == null ? null : key.toString();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }
}
