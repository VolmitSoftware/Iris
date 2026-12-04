/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.pack;

import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.PlatformStructureHooks;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The live structure, jigsaw and template pool registries native placements are checked against. Empty
 * registries mean no live platform is bound, so registry membership is not checked.
 */
record StructureRegistrySnapshot(Set<String> structures, Set<String> jigsaws, Set<String> pools,
                                 JigsawMetadataResolver jigsawMetadataResolver,
                                 PlatformStructureHooks hooks) {
    /** The live registries, an unchecked snapshot when validation skips them, or null after reporting a failure. */
    static StructureRegistrySnapshot capture(boolean validateLiveRegistries, List<String> blockingErrors) {
        if (!validateLiveRegistries || !IrisPlatforms.isBound()) {
            return new StructureRegistrySnapshot(Set.of(), Set.of(), Set.of(), null, null);
        }
        try {
            PlatformStructureHooks hooks = IrisPlatforms.get().structureHooks();
            if (hooks == null) {
                throw new IllegalStateException("The active platform did not provide structure registry hooks");
            }
            Set<String> structures = normalizeRegistryKeys(
                    hooks.structureKeys(), "structure");
            Set<String> jigsaws = normalizeRegistryKeys(
                    hooks.jigsawStructureKeys(), "jigsaw structure");
            Set<String> pools = normalizeRegistryKeys(
                    hooks.templatePoolKeys(), "template pool");
            requireNonEmpty(structures, "structure");
            requireNonEmpty(jigsaws, "jigsaw structure");
            requireNonEmpty(pools, "template pool");
            return new StructureRegistrySnapshot(
                    structures, jigsaws, pools, new JigsawMetadataResolver(hooks), hooks);
        } catch (RuntimeException | LinkageError e) {
            IrisLogging.reportError("Could not read the live structure registries during pack validation", e);
            blockingErrors.add("Could not validate native structure references against the live registries: "
                    + PackValidationIo.failureMessage(e) + ".");
            return null;
        }
    }

    private static void requireNonEmpty(Set<String> keys, String registryName) {
        if (keys.isEmpty()) {
            throw new IllegalStateException("The active " + registryName + " registry is empty");
        }
    }

    private static Set<String> normalizeRegistryKeys(List<String> registered, String registryName) {
        if (registered == null) {
            throw new IllegalStateException("The active " + registryName + " registry returned null");
        }
        Set<String> keys = new HashSet<>();
        for (String key : registered) {
            if (key != null && !key.isBlank()) {
                keys.add(key.toLowerCase(Locale.ROOT));
            }
        }
        return Set.copyOf(keys);
    }
}
