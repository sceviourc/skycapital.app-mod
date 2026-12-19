package com.terraformersmc.modmenu.api;

/**
 * Compile-time stand-in for Mod Menu's API (the real one ships with Mod Menu).
 * Left out of the built jar, see build.gradle.kts, so Mod Menu's own class is used.
 */
public interface ModMenuApi {
    default ConfigScreenFactory<?> getModConfigScreenFactory() {
        return null;
    }
}
