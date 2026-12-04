package art.arcane.iris.structure.conversion;

import art.arcane.iris.structure.authoring.StructureBackend;
import art.arcane.iris.structure.authoring.StructureHash;
import art.arcane.iris.structure.authoring.StructureKey;
import art.arcane.iris.structure.authoring.StructureOwnershipManifest;
import art.arcane.iris.structure.authoring.StructureSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;

import static art.arcane.iris.structure.conversion.AdoptionFailures.describe;

/**
 * Checks whether a source graph already has an owner. Only a managed datapack import, whose manifest still
 * matches its resources, may be adopted while owned, and then only by cloning it.
 */
final class AdoptionSourceOwnership {
    private final AdoptionPackFiles files;
    private final IrisStructureAdoptionLimits limits;

    AdoptionSourceOwnership(AdoptionPackFiles files, IrisStructureAdoptionLimits limits) {
        this.files = files;
        this.limits = limits;
    }

    /** Reports an owner that blocks adoption and returns the hash of a verified managed manifest, if any. */
    Map<String, String> verify(
            IrisStructureAdoptionRequest request,
            Map<String, String> sourceHashes,
            AdoptionPlanDiagnostics diagnostics
    ) {
        StructureKey sourceKey = request.sourceOwnershipKey();
        String manifestPath = StructureOwnershipManifest.relativePath(sourceKey);
        Map<String, String> readHashes = new TreeMap<>();
        Path manifest = resolveManifest(manifestPath, diagnostics);
        if (manifest == null || !Files.exists(manifest, LinkOption.NOFOLLOW_LINKS)) {
            return readHashes;
        }
        if (request.inputKind() != IrisStructureAdoptionInputKind.MANAGED_DATAPACK) {
            diagnostics.error(
                    IrisStructureAdoptionDiagnostic.Code.SOURCE_ALREADY_OWNED,
                    manifestPath,
                    "The source graph already has an ownership manifest",
                    "Open the owned project or choose a different source.");
            return readHashes;
        }
        try {
            byte[] manifestContent = files.read(manifestPath, limits.maxJsonBytes());
            StructureOwnershipManifest ownership = StructureOwnershipManifest.fromJson(manifestContent);
            if (!rejectsManagedManifest(ownership, sourceKey, manifestPath, sourceHashes, diagnostics)) {
                readHashes.put(manifestPath, StructureHash.sha256(manifestContent));
            }
        } catch (IOException | RuntimeException exception) {
            diagnostics.error(
                    IrisStructureAdoptionDiagnostic.Code.SOURCE_ALREADY_OWNED,
                    manifestPath,
                    "Cannot verify managed source ownership: " + describe(exception),
                    "Repair the managed import before cloning it.");
        }
        return readHashes;
    }

    private Path resolveManifest(String manifestPath, AdoptionPlanDiagnostics diagnostics) {
        try {
            return files.resolveSafe(manifestPath);
        } catch (IllegalArgumentException exception) {
            diagnostics.error(
                    IrisStructureAdoptionDiagnostic.Code.SOURCE_RESOURCE_UNSAFE,
                    manifestPath,
                    describe(exception),
                    "Repair the structure authoring metadata path before adoption.");
            return null;
        }
    }

    private static boolean rejectsManagedManifest(
            StructureOwnershipManifest ownership,
            StructureKey sourceKey,
            String manifestPath,
            Map<String, String> sourceHashes,
            AdoptionPlanDiagnostics diagnostics
    ) {
        if (!ownership.structure().equals(sourceKey) || ownership.backend() != StructureBackend.IRIS_ASSEMBLY) {
            diagnostics.error(
                    IrisStructureAdoptionDiagnostic.Code.SOURCE_ALREADY_OWNED,
                    manifestPath,
                    "The managed source manifest does not identify this Iris assembly graph",
                    "Refresh or repair the managed import before cloning it.");
            return true;
        }
        if (!ownedByManagedIngest(ownership)) {
            diagnostics.error(
                    IrisStructureAdoptionDiagnostic.Code.SOURCE_ALREADY_OWNED,
                    manifestPath,
                    "The source manifest is not owned by managed datapack ingest",
                    "Clone from the correct managed source or open its existing owner.");
            return true;
        }
        if (!manifestMatchesSource(ownership, sourceHashes)) {
            diagnostics.error(
                    IrisStructureAdoptionDiagnostic.Code.SOURCE_RESOURCE_CHANGED,
                    manifestPath,
                    "Managed source ownership resources do not match their manifest",
                    "Refresh or repair the managed import before cloning it.");
            return true;
        }
        return false;
    }

    private static boolean ownedByManagedIngest(StructureOwnershipManifest ownership) {
        StructureSource.Kind kind = ownership.source().kind();
        return (kind == StructureSource.Kind.DATAPACK || kind == StructureSource.Kind.VANILLA)
                && ownership.provenance().origin() == StructureOwnershipManifest.Origin.MANAGED_DATAPACK;
    }

    private static boolean manifestMatchesSource(StructureOwnershipManifest manifest, Map<String, String> sourceHashes) {
        String rootStructurePath = AdoptionResourceLayout.path(
                AdoptionResourceLayout.STRUCTURES, manifest.structure().path(), AdoptionResourceLayout.JSON_EXTENSION);
        if (!manifest.resourceHashes().containsKey(rootStructurePath)) {
            return false;
        }
        for (Map.Entry<String, String> owned : manifest.resourceHashes().entrySet()) {
            if (!owned.getValue().equals(sourceHashes.get(owned.getKey()))) {
                return false;
            }
        }
        return true;
    }
}
