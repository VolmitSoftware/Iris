package art.arcane.iris.pack;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.PlatformRegistries;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static art.arcane.iris.pack.PackValidationIo.failureMessage;

final class PackImageMapValidator {
    private PackImageMapValidator() {
    }

    static Validation validate(File packFolder, File[] dimensionFiles, boolean validateLiveRegistries) {
        Set<String> blockingErrors = new LinkedHashSet<>();
        Set<String> warnings = new LinkedHashSet<>();
        try {
            if (!ImageMapUsageDetector.usesImageMaps(packFolder)) {
                return new Validation(List.of(), List.of());
            }
        } catch (IOException error) {
            IrisLogging.reportError("Image-map feature detection failed for '" + packFolder.getName() + "'.", error);
            blockingErrors.add("Image-map validation could not inspect pack '" + packFolder.getName()
                    + "': " + failureMessage(error) + ".");
            return new Validation(List.copyOf(blockingErrors), List.of());
        }
        IrisData data = null;
        try {
            data = IrisData.openDatapackCompiler(packFolder);
            validateDimensions(packFolder, dimensionFiles, data, validateLiveRegistries, blockingErrors, warnings);
        } catch (Exception error) {
            IrisLogging.reportError("Image-map pack validation failed for '" + packFolder.getName() + "'.", error);
            blockingErrors.add("Image-map validation could not inspect pack '" + packFolder.getName()
                    + "': " + failureMessage(error) + ".");
        } finally {
            closeData(packFolder, data, blockingErrors);
        }
        return new Validation(List.copyOf(blockingErrors), List.copyOf(warnings));
    }

    private static void validateDimensions(
            File packFolder,
            File[] dimensionFiles,
            IrisData data,
            boolean validateLiveRegistries,
            Set<String> blockingErrors,
            Set<String> warnings
    ) {
        Map<String, ImageMapResource> resources = ImageMapResourceCompiler.compileAll(data, blockingErrors);
        PlatformRegistries registries = liveRegistries(validateLiveRegistries);
        ImageMapBindingValidator bindings = new ImageMapBindingValidator(
                packFolder, data, resources, registries, blockingErrors, warnings);
        ImageMapGeneratorStyleScan generatorStyles = new ImageMapGeneratorStyleScan(data, resources, blockingErrors);
        new ImageMapDimensionValidator(packFolder, data, bindings, generatorStyles, blockingErrors)
                .validate(dimensionFiles);
    }

    private static void closeData(File packFolder, IrisData data, Set<String> blockingErrors) {
        if (data == null) {
            return;
        }
        try {
            data.close();
        } catch (Exception error) {
            IrisLogging.reportError("Failed to close detached image-map validation data for '"
                    + packFolder.getName() + "'.", error);
            blockingErrors.add("Image-map validation could not release detached pack data: "
                    + failureMessage(error) + ".");
        }
    }

    private static PlatformRegistries liveRegistries(boolean validateLiveRegistries) {
        if (!validateLiveRegistries || !IrisPlatforms.isBound()) {
            return null;
        }
        try {
            PlatformRegistries registries = IrisPlatforms.get().registries();
            if (registries == null || registries.blockKeys() == null || registries.blockKeys().isEmpty()) {
                return null;
            }
            return registries;
        } catch (Exception error) {
            IrisLogging.reportError("Could not read live block registries for image-map validation.", error);
            return null;
        }
    }

    record Validation(List<String> errors, List<String> warnings) {
    }
}
