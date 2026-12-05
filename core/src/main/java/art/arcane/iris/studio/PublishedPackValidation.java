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

package art.arcane.iris.studio;

import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.BrokenPackException;
import art.arcane.iris.pack.PackFingerprints;
import art.arcane.iris.pack.PackValidation;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.pack.loading.IrisData;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Validates packs as they are published into worlds, reusing a source's validation for an identical copy and
 * publishing the result for the pack's root so nothing loads a pack whose validation is stale.
 */
final class PublishedPackValidation {
    static final PublishedPackValidation LIVE = new PublishedPackValidation(PackValidation.LIVE);

    private final PackValidation validation;

    PublishedPackValidation(PackValidation validation) {
        this.validation = validation;
    }

    PackValidationResult validate(Path packRoot) {
        try (PackValidationRegistry.RootMutation mutation =
                     PackValidationRegistry.beginRootMutation(packRoot)) {
            return validateAndPublishSnapshot(packRoot,
                    PackFingerprints.computePackTreeFingerprint(packRoot.toFile()), mutation);
        }
    }

    PackValidationResult validateCandidate(Path packRoot, String contentFingerprint) {
        PackValidationResult published = PackValidationRegistry.getMatching(packRoot, contentFingerprint,
                validation.contextFingerprint());
        if (published == null) {
            return validate(packRoot, contentFingerprint);
        }
        if (!published.isLoadable()) {
            throw new BrokenPackException(packRoot.toString(), published.getBlockingErrors());
        }
        return published;
    }

    PackValidationResult validateCopy(Path packRoot, Path validatedSource, String copiedContentFingerprint) {
        try (PackValidationRegistry.RootMutation mutation =
                     PackValidationRegistry.beginRootMutation(packRoot)) {
            stageCopyValidation(packRoot, validatedSource, copiedContentFingerprint, mutation);
            mutation.commit();
            return PackValidationRegistry.requireLoadable(packRoot);
        }
    }

    PackValidationResult stageCopyValidation(
            Path packRoot,
            Path validatedSource,
            String copiedContentFingerprint,
            PackValidationRegistry.RootMutation mutation
    ) {
        PackValidationResult result = mutation.stageMatchingCopy(validatedSource, copiedContentFingerprint,
                validation.contextFingerprint());
        if (result == null) {
            result = validation.validate(packRoot.toFile());
            mutation.stage(result);
        }
        return result;
    }

    IrisDimension loadInstalledDimension(Path packRoot, Path validatedSource, String dimensionKey)
            throws IOException {
        String copiedFingerprint = PackFingerprints.computePackTreeFingerprint(packRoot.toFile());
        PackValidationResult copied = validateCopy(packRoot, validatedSource, copiedFingerprint);
        if (!copied.isLoadable()) {
            throw new BrokenPackException(packRoot.toString(), copied.getBlockingErrors());
        }
        IrisDimension installed = IrisData.get(packRoot.toFile()).getDimensionLoader().load(dimensionKey, false);
        if (installed == null) {
            throw new IOException("Immutable generation pack does not contain dimension '"
                    + dimensionKey + "'.");
        }
        return installed;
    }

    private PackValidationResult validate(Path packRoot, String contentFingerprint) {
        try (PackValidationRegistry.RootMutation mutation =
                     PackValidationRegistry.beginRootMutation(packRoot)) {
            return validateAndPublishSnapshot(packRoot, contentFingerprint, mutation);
        }
    }

    private PackValidationResult validateAndPublishSnapshot(
            Path packRoot,
            String contentFingerprint,
            PackValidationRegistry.RootMutation mutation
    ) {
        String contextFingerprint = validation.contextFingerprint();
        PackValidationResult result = validation.validate(packRoot.toFile());
        if (!contentFingerprint.equals(PackFingerprints.computePackTreeFingerprint(packRoot.toFile()))) {
            throw new IllegalStateException("Iris pack changed during semantic validation: " + packRoot);
        }
        if (!contextFingerprint.equals(validation.contextFingerprint())) {
            throw new IllegalStateException("Iris validation registry context changed during semantic validation: " + packRoot);
        }
        mutation.stageValidatedSnapshot(result, contentFingerprint, contextFingerprint);
        mutation.commit();
        return PackValidationRegistry.requireLoadable(packRoot);
    }
}
