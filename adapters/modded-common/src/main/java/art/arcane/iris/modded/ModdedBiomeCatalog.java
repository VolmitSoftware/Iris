/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */


package art.arcane.iris.modded;

import art.arcane.volmlib.nativelib.terrain.NativeBiomeSourceAccess;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** The biome holders a pack's key sets select from the live registry, or from the serialized bootstrap biomes. */
final class ModdedBiomeCatalog<H> {
    static final String FALLBACK_BIOME_KEY = "minecraft:plains";

    private final NativeBiomeSourceAccess<H, ?> access;
    private final UnresolvedBiomeWarnings warnings;

    ModdedBiomeCatalog(NativeBiomeSourceAccess<H, ?> access, UnresolvedBiomeWarnings warnings) {
        this.access = access;
        this.warnings = warnings;
    }

    /**
     * Registry-ordered, never a hash-ordered walk: vanilla builds its feature-per-step table from this order and
     * FeatureSorter's cycle detection walks it.
     */
    List<H> possibleBiomes(ModdedBiomeKeySets keys) {
        LinkedHashSet<String> generatedBiomeKeys = new LinkedHashSet<>(
                ModdedBiomeKeySets.requireConfiguredStructureBiomeKeys(keys.structureRequired()));
        generatedBiomeKeys.addAll(keys.visibleRequired());
        LinkedHashSet<String> visibleBiomeKeys = new LinkedHashSet<>(keys.visibleOnly());
        NativeBiomeSourceAccess.RegistryView<H> registry = access.registry();
        List<H> possible = registry == null
                ? serializedBiomes(keys, generatedBiomeKeys, visibleBiomeKeys)
                : registeredBiomes(registry, keys, generatedBiomeKeys, visibleBiomeKeys);
        if (possible.isEmpty()) {
            String phase = registry == null ? "serialized biome bootstrap" : "biome registry";
            throw new IllegalStateException("Iris configured structure biomes are absent from the "
                    + phase + ": " + generatedBiomeKeys);
        }
        return List.copyOf(possible);
    }

    /** The possible biomes chunks can show, in possible-biome order, with plains when a visible key can fall back. */
    List<H> visibleBiomes(ModdedBiomeKeySets keys, List<H> orderedPossibleBiomes) {
        Set<String> visibleBiomeKeys = keys.visibleEmittable();
        NativeBiomeSourceAccess.RegistryView<H> registry = access.registry();
        boolean includeFallback = registry == null
                ? keys.visibleFallbackPossible()
                : keys.needsVisibleFallback(registry);
        ArrayList<H> visible = new ArrayList<>();
        for (H biome : orderedPossibleBiomes) {
            String key = access.holderKey(biome);
            if (ModdedBiomeKeySets.isGeneratedBiomeKey(key, visibleBiomeKeys)
                    || includeFallback && FALLBACK_BIOME_KEY.equals(key)) {
                visible.add(biome);
            }
        }
        return List.copyOf(visible);
    }

    Set<String> registeredKeys(NativeBiomeSourceAccess.RegistryView<H> registry) {
        Set<String> registered = new HashSet<>();
        registry.forEach(reference -> {
            String key = access.holderKey(reference);
            if (key != null) {
                registered.add(key);
            }
        });
        return registered;
    }

    private List<H> serializedBiomes(ModdedBiomeKeySets keys, Set<String> generatedBiomeKeys,
                                     Set<String> visibleBiomeKeys) {
        if (keys.visibleFallbackPossible()) {
            visibleBiomeKeys.add(FALLBACK_BIOME_KEY);
        }
        LinkedHashSet<H> possible = new LinkedHashSet<>();
        for (H biome : access.serializedBiomes()) {
            if (isSelected(access.holderKey(biome), generatedBiomeKeys, visibleBiomeKeys)) {
                possible.add(biome);
            }
        }
        return new ArrayList<>(possible);
    }

    private List<H> registeredBiomes(NativeBiomeSourceAccess.RegistryView<H> registry, ModdedBiomeKeySets keys,
                                     Set<String> generatedBiomeKeys, Set<String> visibleBiomeKeys) {
        Set<String> missingBiomeKeys = new LinkedHashSet<>(generatedBiomeKeys);
        missingBiomeKeys.removeAll(registeredKeys(registry));
        if (!missingBiomeKeys.isEmpty()) {
            throw new IllegalStateException("Iris structure biomes are not registered: " + missingBiomeKeys);
        }
        if (keys.needsVisibleFallback(registry)) {
            visibleBiomeKeys.add(FALLBACK_BIOME_KEY);
        }
        LinkedHashSet<H> possible = new LinkedHashSet<>();
        registry.forEach((H reference) -> {
            if (isSelected(access.holderKey(reference), generatedBiomeKeys, visibleBiomeKeys)) {
                possible.add(reference);
            }
        });
        warnUnregisteredVisibleBiomes(registry, keys.visibleOnly());
        return new ArrayList<>(possible);
    }

    private static boolean isSelected(String key, Set<String> generatedBiomeKeys, Set<String> visibleBiomeKeys) {
        return ModdedBiomeKeySets.isGeneratedBiomeKey(key, generatedBiomeKeys)
                || ModdedBiomeKeySets.isGeneratedBiomeKey(key, visibleBiomeKeys);
    }

    /**
     * Scatter and derivative keys are advisory: a typo there must not stop a world from loading the way a missing
     * structure biome does, so they are reported once and skipped.
     */
    private void warnUnregisteredVisibleBiomes(NativeBiomeSourceAccess.RegistryView<H> registry,
                                               Set<String> visibleBiomeKeys) {
        if (visibleBiomeKeys.isEmpty()) {
            return;
        }
        Set<String> missing = new LinkedHashSet<>(visibleBiomeKeys);
        missing.removeAll(registeredKeys(registry));
        for (String key : missing) {
            if (warnings.firstSighting(key)) {
                ModdedIrisLog.warn("Iris biome " + key + " is referenced by derivative or scatter but is not"
                        + " registered; it is dropped from this dimension's biome source");
            }
        }
    }
}
