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

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;

/** Builds the {@link StructureWriteResult} reported for each way a write or claim can end. */
final class StructureWriteResults {
    private StructureWriteResults() {
    }

    static StructureWriteResult of(
            StructureWriteResult.Status status,
            StructureWritePlan plan,
            Optional<Throwable> failure
    ) {
        return new StructureWriteResult(
                status,
                plan.action(),
                plan.conflicts(),
                plan.affectedResources(),
                plan.nextManifest().relativePath(),
                failure
        );
    }

    static StructureWriteResult failed(StructureResourceBundle bundle, Throwable failure) {
        StructureOwnershipManifest manifest = StructureOwnershipManifest.from(bundle);
        TreeSet<String> affectedResources = new TreeSet<>(bundle.resources().keySet());
        affectedResources.add(manifest.relativePath());
        return new StructureWriteResult(
                StructureWriteResult.Status.FAILED,
                StructureWriteResult.Action.NONE,
                List.of(),
                List.copyOf(affectedResources),
                manifest.relativePath(),
                Optional.of(failure)
        );
    }

    static StructureWriteResult readSetConflict(
            StructureResourceBundle bundle,
            List<StructureWriteResult.Conflict> conflicts
    ) {
        StructureOwnershipManifest manifest = StructureOwnershipManifest.from(bundle);
        TreeSet<String> affectedResources = new TreeSet<>(bundle.resources().keySet());
        affectedResources.addAll(conflicts.stream().map(StructureWriteResult.Conflict::relativePath).toList());
        affectedResources.add(manifest.relativePath());
        return new StructureWriteResult(
                StructureWriteResult.Status.OWNERSHIP_CONFLICT,
                StructureWriteResult.Action.NONE,
                orderedConflicts(conflicts),
                List.copyOf(affectedResources),
                manifest.relativePath(),
                Optional.empty()
        );
    }

    static StructureWriteResult claim(
            StructureWriteResult.Status status,
            StructureOwnershipManifest manifest,
            List<StructureWriteResult.Conflict> conflicts,
            Optional<Throwable> failure
    ) {
        TreeSet<String> affectedResources = new TreeSet<>(manifest.resourceHashes().keySet());
        affectedResources.add(manifest.relativePath());
        return new StructureWriteResult(
                status,
                StructureWriteResult.Action.ADD,
                orderedConflicts(conflicts),
                List.copyOf(affectedResources),
                manifest.relativePath(),
                failure
        );
    }

    static List<StructureWriteResult.Conflict> orderedConflicts(
            List<StructureWriteResult.Conflict> conflicts
    ) {
        ArrayList<StructureWriteResult.Conflict> ordered = new ArrayList<>(conflicts);
        ordered.sort((left, right) -> left.relativePath().compareTo(right.relativePath()));
        return List.copyOf(ordered);
    }
}
