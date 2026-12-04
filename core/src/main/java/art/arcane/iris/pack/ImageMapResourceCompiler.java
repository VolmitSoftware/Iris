package art.arcane.iris.pack;

import art.arcane.iris.generation.image.CompiledIrisImageMap;
import art.arcane.iris.generation.image.IrisImage;
import art.arcane.iris.generation.image.IrisImageMap;
import art.arcane.iris.generation.image.IrisImageMapCompiler;
import art.arcane.iris.generation.image.IrisImageMapValidationException;
import art.arcane.iris.pack.loading.IrisData;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import static art.arcane.iris.pack.PackValidationIo.failureMessage;
import static art.arcane.iris.pack.ImageMapKeys.normalized;

/** Loads and compiles every image-map resource of a pack against its PNG source, reporting each that fails. */
final class ImageMapResourceCompiler {
    private static final byte[] PNG_SIGNATURE = {
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    };

    private ImageMapResourceCompiler() {
    }

    /** Every resource by key in sorted order; a resource that failed keeps whatever parsed. */
    static Map<String, ImageMapResource> compileAll(IrisData data, Set<String> blockingErrors) {
        String[] possibleKeys = data.getImageMapLoader().getPossibleKeys();
        Arrays.sort(possibleKeys);
        Set<String> imageKeys = new LinkedHashSet<>(Arrays.asList(data.getImageLoader().getPossibleKeys()));
        Map<String, ImageMapResource> resources = new LinkedHashMap<>();
        for (String mapKey : possibleKeys) {
            resources.put(mapKey, compile(data, mapKey, imageKeys, blockingErrors));
        }
        return resources;
    }

    private static ImageMapResource compile(IrisData data, String mapKey, Set<String> imageKeys,
                                            Set<String> blockingErrors) {
        IrisImageMap definition = data.getImageMapLoader().load(mapKey, false);
        if (definition == null) {
            blockingErrors.add("Image-map resource '" + mapKey + "' is invalid and could not be parsed.");
            return new ImageMapResource(null, null);
        }
        String source = normalized(definition.getSource());
        if (source == null) {
            blockingErrors.add("Image-map resource '" + mapKey + "' source must not be blank.");
            return new ImageMapResource(definition, null);
        }
        File sourceFile = imageKeys.contains(source) ? data.getImageLoader().findFile(source) : null;
        if (sourceFile == null || !sourceFile.isFile()) {
            blockingErrors.add("Image-map resource '" + mapKey + "' references missing PNG source '"
                    + source + "'.");
            return new ImageMapResource(definition, null);
        }
        reportNonPngSource(mapKey, source, sourceFile, blockingErrors);
        IrisImage image = data.getImageLoader().load(source, false);
        if (image == null) {
            blockingErrors.add("Image-map resource '" + mapKey + "' source '" + source
                    + "' is corrupt or unsupported.");
            return new ImageMapResource(definition, null);
        }
        CompiledIrisImageMap compiled = null;
        try {
            compiled = IrisImageMapCompiler.compile(definition, image).withoutDecodedValues();
        } catch (IrisImageMapValidationException validation) {
            for (String diagnostic : validation.getDiagnostics()) {
                blockingErrors.add("Image-map resource '" + mapKey + "': " + diagnostic + ".");
            }
        } finally {
            data.getImageLoader().unload(source);
        }
        return new ImageMapResource(definition, compiled);
    }

    private static void reportNonPngSource(String mapKey, String source, File sourceFile, Set<String> blockingErrors) {
        try {
            if (!hasPngSignature(sourceFile)) {
                blockingErrors.add("Image-map resource '" + mapKey + "' source '" + source
                        + "' is not a PNG file.");
            }
        } catch (IOException error) {
            blockingErrors.add("Image-map resource '" + mapKey + "' source '" + source
                    + "' could not be read: " + failureMessage(error) + ".");
        }
    }

    private static boolean hasPngSignature(File file) throws IOException {
        byte[] actual;
        try (InputStream input = Files.newInputStream(file.toPath())) {
            actual = input.readNBytes(PNG_SIGNATURE.length);
        }
        return Arrays.equals(PNG_SIGNATURE, actual);
    }
}
