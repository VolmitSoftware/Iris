/*
 * Iris is a World Generator for Minecraft Bukkit Servers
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

package art.arcane.iris.pack.datapack;

import art.arcane.iris.pack.PackFingerprints;
import art.arcane.iris.pack.datapack.DatapackIngestService.ReapplyOutcome;

import java.io.File;
import java.util.Objects;

/**
 * The metadata digest and content fingerprint of a packs folder. The content is only re-hashed when the metadata
 * changed or nothing usable was cached.
 */
record PackFingerprint(String metadata, String content) {
    static PackFingerprint resolveAfterRecovery(
            File packsDir,
            String cachedMetadata,
            String cachedContent,
            ReapplyOutcome reapply
    ) {
        if (Objects.requireNonNull(reapply, "External datapack reapply outcome").changed()) {
            return resolve(packsDir, "", "");
        }
        return resolve(packsDir, cachedMetadata, cachedContent);
    }

    static PackFingerprint resolve(File packsDir, String cachedMetadata, String cachedContent) {
        String metadata = PackFingerprints.computePackMetadataDigest(packsDir);
        if (!metadata.isEmpty()
                && metadata.equals(cachedMetadata)
                && cachedContent != null
                && !cachedContent.isEmpty()) {
            return new PackFingerprint(metadata, cachedContent);
        }
        return new PackFingerprint(metadata, PackFingerprints.computePackFingerprint(packsDir));
    }
}
