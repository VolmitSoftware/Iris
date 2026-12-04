package art.arcane.iris.structure.conversion;

import art.arcane.iris.structure.authoring.StructureKey;
import art.arcane.iris.structure.authoring.StructureOwnershipManifest;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import static art.arcane.iris.structure.conversion.AdoptionFailures.describe;

/** Picks where a clone goes and checks that none of its paths are taken. */
final class AdoptionCloneTargets {
    private static final int MAX_AUTOMATIC_CANDIDATES = 100;
    private static final String AUTOMATIC_SUFFIX = "-studio";

    private final AdoptionPackFiles files;

    AdoptionCloneTargets(AdoptionPackFiles files) {
        this.files = files;
    }

    /** The first of source-studio, source-studio-2, ... whose manifest and resource paths are all free. */
    StructureKey firstAvailable(String sourceStructure, Set<String> sourcePaths) {
        for (int suffix = 0; suffix < MAX_AUTOMATIC_CANDIDATES; suffix++) {
            String path = sourceStructure + AUTOMATIC_SUFFIX + (suffix == 0 ? "" : "-" + (suffix + 1));
            StructureKey candidate = new StructureKey(AdoptionResourceLayout.OWNED_NAMESPACE, path);
            if (!isOccupied(candidate, AdoptionResourceLayout.cloneMappings(sourceStructure, path, sourcePaths))) {
                return candidate;
            }
        }
        throw new IllegalStateException("No available automatic clone target was found after "
                + MAX_AUTOMATIC_CANDIDATES + " candidates");
    }

    void reportUnavailablePaths(Set<String> targetPaths, AdoptionPlanDiagnostics diagnostics) {
        for (String targetPath : targetPaths) {
            Path resolvedTarget;
            try {
                resolvedTarget = files.resolveSafe(targetPath);
            } catch (IllegalArgumentException exception) {
                diagnostics.error(
                        IrisStructureAdoptionDiagnostic.Code.TARGET_RESOURCE_UNSAFE,
                        targetPath,
                        describe(exception),
                        "Choose a target whose resource paths stay inside the pack.");
                continue;
            }
            if (Files.exists(resolvedTarget, LinkOption.NOFOLLOW_LINKS)) {
                diagnostics.error(
                        IrisStructureAdoptionDiagnostic.Code.TARGET_RESOURCE_EXISTS,
                        targetPath,
                        "Clone target path already exists",
                        "Choose a different target key.");
            }
        }
    }

    private boolean isOccupied(StructureKey candidate, Map<String, String> mappings) {
        if (files.exists(StructureOwnershipManifest.relativePath(candidate))) {
            return true;
        }
        return mappings.values().stream().anyMatch(files::exists);
    }
}
