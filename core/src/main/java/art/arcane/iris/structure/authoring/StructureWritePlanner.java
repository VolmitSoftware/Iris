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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Plans a structure write against what is on disk: whether it adds or overwrites, which resources it touches,
 * and which conflicts (existing files, unowned or modified resources, a stale or foreign manifest) block it.
 */
final class StructureWritePlanner {
    private final StructureFileOperations files;
    private final StructurePackPaths paths;

    StructureWritePlanner(StructureFileOperations files, StructurePackPaths paths) {
        this.files = files;
        this.paths = paths;
    }

    /** The plan accumulated so far; finishing it orders the conflicts and lists every affected resource. */
    private static final class Draft {
        private final StructureResourceBundle bundle;
        private final String manifestRelativePath;
        private final List<StructureWriteResult.Conflict> conflicts = new ArrayList<>();
        private final TreeMap<String, String> previousResourceHashes = new TreeMap<>();
        private StructureOwnershipManifest nextManifest;

        private Draft(StructureResourceBundle bundle, StructureOwnershipManifest nextManifest) {
            this.bundle = bundle;
            this.nextManifest = nextManifest;
            manifestRelativePath = nextManifest.relativePath();
        }

        private StructureWritePlan rejectOverwrite(StructureWriteResult.Conflict conflict) {
            conflicts.add(conflict);
            return finish(StructureWriteResult.Action.OVERWRITE);
        }

        private StructureWritePlan finish(StructureWriteResult.Action action) {
            TreeSet<String> affectedResources = new TreeSet<>(previousResourceHashes.keySet());
            affectedResources.addAll(bundle.resources().keySet());
            affectedResources.add(nextManifest.relativePath());
            ArrayList<StructureWriteResult.Conflict> orderedConflicts = new ArrayList<>(conflicts);
            orderedConflicts.sort((left, right) -> left.relativePath().compareTo(right.relativePath()));
            return new StructureWritePlan(
                    bundle,
                    nextManifest,
                    nextManifest.toJson(),
                    action,
                    List.copyOf(orderedConflicts),
                    List.copyOf(affectedResources)
            );
        }
    }

    static StructureOwnershipManifest.Provenance managedDatapackProvenance(StructureResourceBundle bundle) {
        TreeMap<String, String> hashes = new TreeMap<>();
        TreeMap<String, String> mappings = new TreeMap<>();
        StringBuilder closure = new StringBuilder();
        for (StructureResourceBundle.Resource resource : bundle.resources().values()) {
            hashes.put(resource.relativePath(), resource.contentHash());
            mappings.put(resource.relativePath(), resource.relativePath());
            closure.append(resource.relativePath())
                    .append('=')
                    .append(resource.contentHash())
                    .append('\n');
        }
        String closureHash = StructureHash.sha256(closure.toString().getBytes(StandardCharsets.UTF_8));
        StructureSource source = bundle.source();
        String planInput = "managed-datapack\n"
                + source.kind() + '\n'
                + source.key().value() + '\n'
                + source.version() + '\n'
                + source.contentHash() + '\n'
                + closureHash;
        return new StructureOwnershipManifest.Provenance(
                StructureOwnershipManifest.Origin.MANAGED_DATAPACK,
                UUID.randomUUID().toString(),
                StructureHash.sha256(planInput.getBytes(StandardCharsets.UTF_8)),
                closureHash,
                Math.max(1L, System.currentTimeMillis()),
                hashes,
                mappings,
                StructureOwnershipManifest.RollbackDisposition.NONE
        );
    }

    StructureWritePlan plan(
            StructureResourceBundle bundle,
            StructureWriteOptions options,
            StructureOwnershipManifest.Provenance provenance,
            ExistingProvenancePolicy provenancePolicy
    ) throws IOException {
        Draft draft = new Draft(bundle, StructureOwnershipManifest.from(bundle, provenance));
        Path manifestPath = paths.resolveTarget(draft.manifestRelativePath);
        if (options.mode() == StructureWriteMode.ADD_ONLY) {
            return planAddOnly(draft, manifestPath);
        }
        if (!files.exists(manifestPath)) {
            return planFirstOwnedWrite(draft, options);
        }
        return planOverwrite(draft, manifestPath, options, provenancePolicy);
    }

    private StructureWritePlan planAddOnly(Draft draft, Path manifestPath) {
        if (files.exists(manifestPath)) {
            draft.conflicts.add(StructureWriteResult.Conflict.at(
                    draft.manifestRelativePath,
                    StructureWriteResult.ConflictReason.MANIFEST_EXISTS
            ));
        }
        findAddOnlyConflicts(draft.bundle, draft.conflicts);
        return draft.finish(StructureWriteResult.Action.ADD);
    }

    private StructureWritePlan planFirstOwnedWrite(Draft draft, StructureWriteOptions options) {
        if (!options.expectedManifestHash().isEmpty()) {
            draft.conflicts.add(StructureWriteResult.Conflict.staleManifest(
                    draft.manifestRelativePath,
                    options.expectedManifestHash(),
                    ""));
        }
        findUnownedResources(draft.bundle, draft.previousResourceHashes, draft.conflicts);
        return draft.finish(StructureWriteResult.Action.ADD);
    }

    private StructureWritePlan planOverwrite(
            Draft draft,
            Path manifestPath,
            StructureWriteOptions options,
            ExistingProvenancePolicy provenancePolicy
    ) throws IOException {
        if (!files.isRegularFile(manifestPath)) {
            return draft.rejectOverwrite(StructureWriteResult.Conflict.invalidManifest(
                    draft.manifestRelativePath,
                    "Ownership manifest is not a regular file"
            ));
        }
        byte[] manifestContent;
        try {
            manifestContent = StructurePackPaths.readState(manifestPath, "Structure ownership manifest");
        } catch (IOException exception) {
            return draft.rejectOverwrite(StructureWriteResult.Conflict.invalidManifest(
                    draft.manifestRelativePath,
                    exception.toString()));
        }
        Optional<StructureWriteResult.Conflict> staleManifest = staleManifest(draft, options, manifestContent);
        if (staleManifest.isPresent()) {
            return draft.rejectOverwrite(staleManifest.get());
        }
        StructureOwnershipManifest previousManifest;
        try {
            previousManifest = StructureOwnershipManifest.fromJson(manifestContent);
        } catch (RuntimeException e) {
            return draft.rejectOverwrite(StructureWriteResult.Conflict.invalidManifest(
                    draft.manifestRelativePath, e.toString()));
        }
        return planOwnedOverwrite(draft, previousManifest, provenancePolicy);
    }

    private StructureWritePlan planOwnedOverwrite(
            Draft draft,
            StructureOwnershipManifest previousManifest,
            ExistingProvenancePolicy provenancePolicy
    ) throws IOException {
        if (!previousManifest.structure().equals(draft.bundle.key())) {
            return draft.rejectOverwrite(StructureWriteResult.Conflict.invalidManifest(
                    draft.manifestRelativePath,
                    "Ownership manifest belongs to " + previousManifest.structure()
            ));
        }
        if (provenancePolicy == ExistingProvenancePolicy.PRESERVE) {
            draft.nextManifest = StructureOwnershipManifest.from(draft.bundle, previousManifest.provenance());
        } else if (!managedDatapackUpgradeAllowed(previousManifest, draft.bundle.source())) {
            return draft.rejectOverwrite(new StructureWriteResult.Conflict(
                    draft.manifestRelativePath,
                    StructureWriteResult.ConflictReason.PROVENANCE_MISMATCH,
                    "",
                    "",
                    "Managed datapack import cannot replace non-managed structure provenance"
            ));
        }
        draft.previousResourceHashes.putAll(previousManifest.resourceHashes());
        verifyOwnedResources(draft.previousResourceHashes, draft.conflicts);
        findUnownedResources(draft.bundle, draft.previousResourceHashes, draft.conflicts);
        StructureWriteResult.Action action = draft.nextManifest.equals(previousManifest) && draft.conflicts.isEmpty()
                ? StructureWriteResult.Action.NONE
                : StructureWriteResult.Action.OVERWRITE;
        return draft.finish(action);
    }

    private static Optional<StructureWriteResult.Conflict> staleManifest(
            Draft draft,
            StructureWriteOptions options,
            byte[] manifestContent
    ) {
        if (options.expectedManifestHash().isEmpty()) {
            return Optional.empty();
        }
        String actualManifestHash = StructureHash.sha256(manifestContent);
        if (options.expectedManifestHash().equals(actualManifestHash)) {
            return Optional.empty();
        }
        return Optional.of(StructureWriteResult.Conflict.staleManifest(
                draft.manifestRelativePath,
                options.expectedManifestHash(),
                actualManifestHash));
    }

    private static boolean managedDatapackUpgradeAllowed(
            StructureOwnershipManifest previousManifest,
            StructureSource nextSource
    ) {
        StructureOwnershipManifest.Origin origin = previousManifest.provenance().origin();
        if (origin != StructureOwnershipManifest.Origin.CREATED
                && origin != StructureOwnershipManifest.Origin.MANAGED_DATAPACK) {
            return false;
        }
        return previousManifest.source().kind() == nextSource.kind()
                && previousManifest.source().key().equals(nextSource.key());
    }

    private void findAddOnlyConflicts(
            StructureResourceBundle bundle,
            List<StructureWriteResult.Conflict> conflicts
    ) {
        for (String relativePath : bundle.resources().keySet()) {
            if (files.exists(paths.resolveTarget(relativePath))) {
                conflicts.add(StructureWriteResult.Conflict.at(
                        relativePath,
                        StructureWriteResult.ConflictReason.RESOURCE_EXISTS
                ));
            }
        }
    }

    private void findUnownedResources(
            StructureResourceBundle bundle,
            Map<String, String> previousResourceHashes,
            List<StructureWriteResult.Conflict> conflicts
    ) {
        for (String relativePath : bundle.resources().keySet()) {
            if (!previousResourceHashes.containsKey(relativePath) && files.exists(paths.resolveTarget(relativePath))) {
                conflicts.add(StructureWriteResult.Conflict.at(
                        relativePath,
                        StructureWriteResult.ConflictReason.UNOWNED_RESOURCE
                ));
            }
        }
    }

    private void verifyOwnedResources(
            Map<String, String> previousResourceHashes,
            List<StructureWriteResult.Conflict> conflicts
    ) throws IOException {
        for (Map.Entry<String, String> entry : previousResourceHashes.entrySet()) {
            String relativePath = entry.getKey();
            Path target = paths.resolveTarget(relativePath);
            if (!files.exists(target)) {
                conflicts.add(StructureWriteResult.Conflict.at(
                        relativePath,
                        StructureWriteResult.ConflictReason.MISSING_OWNED_RESOURCE
                ));
                continue;
            }
            if (!files.isRegularFile(target)) {
                conflicts.add(StructureWriteResult.Conflict.at(
                        relativePath,
                        StructureWriteResult.ConflictReason.NON_FILE_RESOURCE
                ));
                continue;
            }
            String actualHash = files.sha256(target);
            if (!entry.getValue().equals(actualHash)) {
                conflicts.add(StructureWriteResult.Conflict.modified(relativePath, entry.getValue(), actualHash));
            }
        }
    }
}
