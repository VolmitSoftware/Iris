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
import art.arcane.iris.spi.PlatformStructureHooks;
import art.arcane.volmlib.nativelib.terrain.JigsawSourceMetadata;

import java.util.HashMap;
import java.util.Map;

/** Live jigsaw source metadata per registered structure, resolved once per validation run. */
final class JigsawMetadataResolver {
    private final PlatformStructureHooks hooks;
    private final Map<String, Resolution> resolutions = new HashMap<>();

    JigsawMetadataResolver(PlatformStructureHooks hooks) {
        this.hooks = hooks;
    }

    Resolution resolve(String structureKey) {
        Resolution cached = resolutions.get(structureKey);
        if (cached != null) {
            return cached;
        }
        Resolution resolved;
        try {
            JigsawSourceMetadata metadata = hooks.jigsawSourceMetadata(structureKey);
            if (metadata == null) {
                throw new IllegalStateException(
                        "The active structure registry returned null jigsaw metadata for '"
                                + structureKey + "'");
            }
            resolved = new Resolution(metadata, null);
        } catch (RuntimeException | LinkageError error) {
            IrisLogging.reportError(
                    "Could not resolve live jigsaw metadata for registered structure '"
                            + structureKey + "' during pack validation", error);
            resolved = new Resolution(null, PackValidationIo.failureMessage(error));
        }
        resolutions.put(structureKey, resolved);
        return resolved;
    }

    record Resolution(JigsawSourceMetadata metadata, String failure) {
    }
}
