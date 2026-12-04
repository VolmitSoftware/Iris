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

package art.arcane.iris.structure.authoring;

import java.util.List;

/** What a write will change: the next manifest, the resources it touches and any conflicts that block it. */
record StructureWritePlan(
        StructureResourceBundle bundle,
        StructureOwnershipManifest nextManifest,
        byte[] nextManifestContent,
        StructureWriteResult.Action action,
        List<StructureWriteResult.Conflict> conflicts,
        List<String> affectedResources
) {
    StructureWritePlan {
        nextManifestContent = nextManifestContent.clone();
    }

    @Override
    public byte[] nextManifestContent() {
        return nextManifestContent.clone();
    }

    /** The hash the target will have after the write, or empty when the write removes it. */
    String replacementHash(String relativePath) {
        StructureResourceBundle.Resource resource = bundle.resources().get(relativePath);
        if (resource != null) {
            return resource.contentHash();
        }
        if (nextManifest.relativePath().equals(relativePath)) {
            return StructureHash.sha256(nextManifestContent);
        }
        return "";
    }
}
