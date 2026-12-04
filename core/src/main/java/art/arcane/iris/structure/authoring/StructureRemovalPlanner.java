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

import art.arcane.iris.structure.authoring.StructureTransactionWriter.OwnedRemoval;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Plans which owned files a set of removals deletes, refusing ones whose files or ownership changed. */
final class StructureRemovalPlanner {
    private final StructureFileOperations files;
    private final StructurePackPaths paths;

    StructureRemovalPlanner(StructureFileOperations files, StructurePackPaths paths) {
        this.files = files;
        this.paths = paths;
    }

    private record OwnedManifest(StructureOwnershipManifest manifest, byte[] content) {
    }

    /** The targets to remove, ordered by path ignoring case so case-insensitive file systems cannot collide. */
    List<StructureTransactionJournal.Target> plan(
            List<OwnedRemoval> removals,
            boolean skipOwnershipMismatches
    ) throws IOException {
        TreeMap<String, StructureTransactionJournal.Target> targets = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (OwnedRemoval removal : removals) {
            OwnedManifest owned = readOwnedManifest(removal);
            if (owned == null || !isOwnedBy(removal, owned.manifest(), skipOwnershipMismatches)) {
                continue;
            }
            StructureOwnershipManifest manifest = owned.manifest();
            for (Map.Entry<String, String> resource : manifest.resourceHashes().entrySet()) {
                Path target = paths.resolveTarget(resource.getKey());
                verifyRemovalTarget(target, resource.getKey(), resource.getValue());
                addRemovalTarget(targets, resource.getKey(), resource.getValue());
            }
            addRemovalTarget(targets, manifest.relativePath(), StructureHash.sha256(owned.content()));
        }
        return List.copyOf(targets.values());
    }

    /** The removal's manifest, or null when the structure has none. */
    private OwnedManifest readOwnedManifest(OwnedRemoval removal) throws IOException {
        Path manifestPath = paths.resolveTarget(StructureOwnershipManifest.relativePath(removal.key()));
        if (!files.exists(manifestPath)) {
            return null;
        }
        if (!files.isRegularFile(manifestPath)) {
            throw new IOException("Structure ownership manifest is not a regular file: " + manifestPath);
        }
        byte[] manifestContent = StructurePackPaths.readState(manifestPath, "Structure ownership manifest");
        String manifestHash = StructureHash.sha256(manifestContent);
        if (removal.expectedManifestHash().isPresent()
                && !removal.expectedManifestHash().get().equals(manifestHash)) {
            throw new IOException("Structure ownership manifest changed after removal was planned: "
                    + removal.key());
        }
        StructureOwnershipManifest manifest;
        try {
            manifest = StructureOwnershipManifest.fromJson(manifestContent);
        } catch (RuntimeException e) {
            throw new IOException("Invalid structure ownership manifest at " + manifestPath, e);
        }
        if (!manifest.structure().equals(removal.key())) {
            throw new IOException("Structure ownership manifest belongs to " + manifest.structure());
        }
        return new OwnedManifest(manifest, manifestContent);
    }

    /** False when ownership differs and mismatches are skipped; throws when it differs otherwise. */
    private static boolean isOwnedBy(
            OwnedRemoval removal,
            StructureOwnershipManifest manifest,
            boolean skipOwnershipMismatches
    ) throws IOException {
        boolean sourceMismatch = manifest.source().kind() != removal.sourceKind()
                || !manifest.source().key().equals(removal.sourceKey());
        boolean originMismatch = removal.requiredOrigin().isPresent()
                && manifest.provenance().origin() != removal.requiredOrigin().get();
        if (!sourceMismatch && !originMismatch) {
            return true;
        }
        if (skipOwnershipMismatches) {
            return false;
        }
        if (originMismatch) {
            throw new IOException("Structure '" + removal.key()
                    + "' is not owned by managed datapack ingest");
        }
        throw new IOException("Structure '" + removal.key() + "' is owned by source "
                + manifest.source().key() + " (" + manifest.source().kind() + "), not "
                + removal.sourceKey() + " (" + removal.sourceKind() + ")");
    }

    private static void addRemovalTarget(
            Map<String, StructureTransactionJournal.Target> targets,
            String relativePath,
            String contentHash
    ) throws IOException {
        StructureTransactionJournal.Target target = new StructureTransactionJournal.Target(
                relativePath,
                true,
                contentHash,
                ""
        );
        StructureTransactionJournal.Target existing = targets.putIfAbsent(relativePath, target);
        if (existing != null && (!existing.relativePath().equals(relativePath)
                || !existing.originalHash().equals(contentHash))) {
            throw new IOException("Owned structure removals overlap at incompatible resource path " + relativePath);
        }
    }

    private void verifyRemovalTarget(Path target, String relativePath, String expectedHash) throws IOException {
        if (!files.isRegularFile(target)) {
            throw new IOException("Owned structure resource is missing or not a regular file: " + relativePath);
        }
        String actualHash = files.sha256(target);
        if (!expectedHash.equals(actualHash)) {
            throw new IOException("Owned structure resource was modified and will not be removed: " + relativePath);
        }
    }
}
