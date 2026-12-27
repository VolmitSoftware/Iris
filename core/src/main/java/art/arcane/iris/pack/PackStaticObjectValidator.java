package art.arcane.iris.pack;

import art.arcane.iris.pack.loading.SnippetFolder;
import art.arcane.iris.structure.object.IrisDragonCrystal;
import art.arcane.iris.structure.object.IrisDragonGateway;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacementScaleInterpolator;
import art.arcane.iris.structure.object.IrisObjectReplace;
import art.arcane.iris.structure.object.IrisStaticObject;
import art.arcane.iris.structure.object.IrisStaticObjectRotation;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;

final class PackStaticObjectValidator {
    private PackStaticObjectValidator() {
    }

    static void validate(File packFolder, String dimensionKey, JSONObject dimension,
                         int minY, int maxY, List<String> errors) {
        if (!dimension.has("staticObjects")) {
            return;
        }
        String path = "Dimension '" + dimensionKey + "'.staticObjects";
        double usualScale = PackDimensionValidator.numberOr(dimension, "allObjectScaleFactor", 1D);
        JSONArray entries = dimension.optJSONArray("staticObjects");
        validateEntries(packFolder, path, entries, minY, maxY, errors);
        for (int index = 0; entries != null && index < entries.length(); index++) {
            JSONObject entry = entries.optJSONObject(index);
            if (entry != null) {
                validateRegions(packFolder, path + "[" + index + "]", entry, errors);
                validateHeight(packFolder, path + "[" + index + "]", entry, usualScale, minY, maxY, errors);
            }
        }
    }

    /** Only worlds that get the region place the object, so one that is too tall would fail in some worlds only. */
    private static void validateHeight(File packFolder, String path, JSONObject entry, double usualScale, int minY, int maxY, List<String> errors) {
        JSONObject position = entry.optJSONObject("position");
        JSONObject rotation = entry.optJSONObject("rotation");
        boolean tilted = rotation != null && (PackDimensionValidator.numberOr(rotation, "x", 0D) != 0D
                || PackDimensionValidator.numberOr(rotation, "z", 0D) != 0D);
        Path objects = packFolder.toPath().toAbsolutePath().normalize().resolve("objects");
        Path object = resolveContained(objects, entry.optString("object") + ".iob");
        if (position == null || tilted || PackDimensionValidator.numberOr(entry, "scale", usualScale) != 1D
                || object == null || !Files.isRegularFile(object)) {
            return;
        }
        int height;
        try {
            height = IrisObject.sampleSize(object.toFile()).getBlockY();
        } catch (IOException unreadable) {
            return;
        }
        int bottom = position.optInt("y") - height / 2;
        int top = bottom + height - 1;
        if (bottom < minY || top >= maxY) {
            errors.add(path + " reaches from Y=" + bottom + " to Y=" + top + ", outside the dimension height of "
                    + minY + " to " + (maxY - 1) + ".");
        }
    }

    static void validateDragonCrystals(File packFolder, String dimensionKey, JSONObject dimension,
                                       int minY, int maxY, List<String> errors) {
        if (!dimension.has("dragonCrystals")) {
            return;
        }
        String path = "Dimension '" + dimensionKey + "'.dragonCrystals";
        JSONArray entries = dimension.optJSONArray("dragonCrystals");
        if (entries == null) {
            errors.add(path + " must be an array.");
            return;
        }
        for (int index = 0; index < entries.length(); index++) {
            String entryPath = path + "[" + index + "]";
            JSONObject entry = entries.optJSONObject(index);
            if (entry == null) {
                errors.add(entryPath + " must be an object.");
                continue;
            }
            validateBoolean(entryPath, entry, "fight", errors);
            boolean fight = entry.optBoolean("fight", true);
            validatePosition(packFolder, entryPath, entry, "position", minY, maxY,
                    fight ? IrisDragonCrystal.MINIMUM_FIGHT_POSITION : -IrisStaticObject.MAXIMUM_HORIZONTAL_POSITION,
                    fight ? IrisDragonCrystal.MAXIMUM_FIGHT_POSITION : IrisStaticObject.MAXIMUM_HORIZONTAL_POSITION, errors);
            validateRegions(packFolder, entryPath, entry, errors);
        }
    }

    static void validateDragonGateways(File packFolder, String dimensionKey, JSONObject dimension,
                                       int minY, int maxY, List<String> errors) {
        if (!dimension.has("dragonGateways")) {
            return;
        }
        String path = "Dimension '" + dimensionKey + "'.dragonGateways";
        JSONArray entries = dimension.optJSONArray("dragonGateways");
        if (entries == null) {
            errors.add(path + " must be an array.");
            return;
        }
        for (int index = 0; index < entries.length(); index++) {
            String entryPath = path + "[" + index + "]";
            JSONObject entry = entries.optJSONObject(index);
            if (entry == null) {
                errors.add(entryPath + " must be an object.");
                continue;
            }
            JSONObject position = validatePosition(packFolder, entryPath, entry, "position",
                    minY + IrisDragonGateway.FRAME_REACH, maxY - IrisDragonGateway.FRAME_REACH,
                    IrisDragonGateway.MINIMUM_POSITION, IrisDragonGateway.MAXIMUM_POSITION, errors);
            JSONObject back = validatePosition(packFolder, entryPath, entry, "returnPosition", minY, maxY,
                    -IrisStaticObject.MAXIMUM_HORIZONTAL_POSITION, IrisStaticObject.MAXIMUM_HORIZONTAL_POSITION, errors);
            if (position != null && back != null && IrisDragonGateway.isInFrame(difference(back, position, "x"),
                    difference(back, position, "y"), difference(back, position, "z"))) {
                errors.add(entryPath + ".returnPosition must be outside the box of the gateway, which is 3 blocks wide and reaches from 2 below to 2 above it.");
            }
            validateRegions(packFolder, entryPath, entry, errors);
        }
    }

    private static int difference(JSONObject position, JSONObject from, String axis) {
        return (int) (PackDimensionValidator.numberOr(position, axis, 0D) - PackDimensionValidator.numberOr(from, axis, 0D));
    }

    static void validateLandmarkEntries(File packFolder, String path, JSONArray entries, int minY, int maxY, List<String> errors) {
        validateEntries(packFolder, path, entries, minY, maxY, errors);
        for (int index = 0; entries != null && index < entries.length(); index++) {
            JSONObject entry = entries.optJSONObject(index);
            if (entry != null && entry.has("regions")) {
                errors.add(path + "[" + index + "].regions belongs to a dimension's staticObjects, a landmark chooses with its variants.");
            }
        }
    }

    private static void validateRegions(File packFolder, String owner, JSONObject entry, List<String> errors) {
        if (!entry.has("regions")) {
            return;
        }
        String path = owner + ".regions";
        JSONArray regions = entry.optJSONArray("regions");
        if (regions == null) {
            errors.add(path + " must be an array of region load keys.");
            return;
        }
        Path root = packFolder.toPath().toAbsolutePath().normalize().resolve("regions");
        for (int index = 0; index < regions.length(); index++) {
            Path file = regions.opt(index) instanceof String key ? resolveContained(root, key + ".json") : null;
            if (file == null || !Files.isRegularFile(file)) {
                errors.add(path + "[" + index + "] references missing region '" + regions.opt(index) + "'.");
            }
        }
    }

    private static void validateEntries(File packFolder, String path, JSONArray entries, int minY, int maxY, List<String> errors) {
        if (entries == null) {
            errors.add(path + " must be an array.");
            return;
        }
        Path objectsRoot = packFolder.toPath().toAbsolutePath().normalize().resolve("objects");
        for (int index = 0; index < entries.length(); index++) {
            String entryPath = path + "[" + index + "]";
            JSONObject entry = entries.optJSONObject(index);
            if (entry == null) {
                errors.add(entryPath + " must be an object.");
                continue;
            }
            validateObjectKey(entryPath, entry, objectsRoot, errors);
            validatePosition(packFolder, entryPath, entry, "position", minY, maxY,
                    -IrisStaticObject.MAXIMUM_HORIZONTAL_POSITION, IrisStaticObject.MAXIMUM_HORIZONTAL_POSITION, errors);
            validateRotation(entryPath, entry, errors);
            validateNumber(entryPath, entry, "scale", IrisStaticObject.MINIMUM_SCALE,
                    IrisStaticObject.MAXIMUM_SCALE, errors);
            validateInterpolation(entryPath, entry, errors);
            validateBoolean(entryPath, entry, "bore", errors);
            validateBoolean(entryPath, entry, "smartBore", errors);
            validateSeed(entryPath, entry, errors);
            validateEdits(packFolder, entryPath, entry, errors);
        }
    }

    private static void validateObjectKey(String path, JSONObject entry, Path objectsRoot,
                                          List<String> errors) {
        Object raw = entry.opt("object");
        if (!(raw instanceof String key) || key.isBlank()) {
            errors.add(path + ".object must be a nonblank object load key.");
        } else {
            Path objectFile = resolveContained(objectsRoot, key + ".iob");
            if (objectFile == null || !Files.isRegularFile(objectFile)) {
                errors.add(path + ".object references missing object '" + key + "'.");
            }
        }
    }

    private static JSONObject validatePosition(File packFolder, String path, JSONObject entry, String field,
                                               int minY, int maxY, int minimum, int maximum, List<String> errors) {
        JSONObject position = resolveObject(packFolder, entry.opt(field), "position-3d",
                path + "." + field, errors);
        if (position != null) {
            validateInteger(path + "." + field, position, "x", minimum, maximum, 0, errors);
            validateInteger(path + "." + field, position, "y", minY, maxY - 1, 0, errors);
            validateInteger(path + "." + field, position, "z", minimum, maximum, 0, errors);
        }
        return position;
    }

    private static void validateRotation(String path, JSONObject entry, List<String> errors) {
        if (!entry.has("rotation")) {
            return;
        }
        JSONObject rotation = entry.optJSONObject("rotation");
        if (rotation == null) {
            errors.add(path + ".rotation must be an object.");
            return;
        }
        validateNumber(path + ".rotation", rotation, "x", -IrisStaticObjectRotation.MAXIMUM_ANGLE,
                IrisStaticObjectRotation.MAXIMUM_ANGLE, errors);
        validateNumber(path + ".rotation", rotation, "y", -IrisStaticObjectRotation.MAXIMUM_ANGLE,
                IrisStaticObjectRotation.MAXIMUM_ANGLE, errors);
        validateNumber(path + ".rotation", rotation, "z", -IrisStaticObjectRotation.MAXIMUM_ANGLE,
                IrisStaticObjectRotation.MAXIMUM_ANGLE, errors);
    }

    private static void validateInterpolation(String path, JSONObject entry, List<String> errors) {
        if (!entry.has("scaleInterpolation")) {
            return;
        }
        Object raw = entry.opt("scaleInterpolation");
        if (raw instanceof String name) {
            for (IrisObjectPlacementScaleInterpolator value : IrisObjectPlacementScaleInterpolator.values()) {
                if (value.name().equals(name)) {
                    return;
                }
            }
        }
        errors.add(path + ".scaleInterpolation must be NONE, TRILINEAR, TRICUBIC or TRIHERMITE.");
    }

    private static void validateSeed(String path, JSONObject entry, List<String> errors) {
        if (!entry.has("seed")) {
            return;
        }
        if (entry.opt("seed") instanceof Number number) {
            try {
                new BigDecimal(number.toString()).longValueExact();
                return;
            } catch (ArithmeticException | NumberFormatException ignored) {
            }
        }
        errors.add(path + ".seed must be an integer between " + Long.MIN_VALUE + " and " + Long.MAX_VALUE + ".");
    }

    private static void validateEdits(File packFolder, String path, JSONObject entry, List<String> errors) {
        if (!entry.has("edit")) {
            return;
        }
        JSONArray edits = entry.optJSONArray("edit");
        if (edits == null) {
            errors.add(path + ".edit must be an array.");
            return;
        }
        for (int index = 0; index < edits.length(); index++) {
            String editPath = path + ".edit[" + index + "]";
            JSONObject edit = resolveObject(packFolder, edits.opt(index), "object-block-replacer", editPath, errors);
            if (edit == null) {
                continue;
            }
            validateBlockList(editPath + ".find", edit.optJSONArray("find"), errors);
            JSONObject replacement = resolveObject(packFolder, edit.opt("replace"), "palette",
                    editPath + ".replace", errors);
            if (replacement != null) {
                validateBlockList(editPath + ".replace.palette", replacement.optJSONArray("palette"), errors);
            }
            validateNumber(editPath, edit, "chance", IrisObjectReplace.MIN_CHANCE, IrisObjectReplace.MAX_CHANCE, errors);
            validateBoolean(editPath, edit, "exact", errors);
        }
    }

    private static void validateBlockList(String path, JSONArray blocks, List<String> errors) {
        if (blocks == null || blocks.length() == 0) {
            errors.add(path + " must be a nonempty array of block objects.");
            return;
        }
        for (int index = 0; index < blocks.length(); index++) {
            JSONObject block = blocks.optJSONObject(index);
            if (block == null || !(block.opt("block") instanceof String key) || key.isBlank()) {
                errors.add(path + "[" + index + "] must be a block object with a nonblank block key.");
            }
        }
    }

    private static JSONObject resolveObject(File packFolder, Object value, String snippetType,
                                             String path, List<String> errors) {
        if (value instanceof JSONObject object) {
            return object;
        }
        if (value instanceof String reference && reference.startsWith("snippet/")) {
            SnippetFolder.Lookup snippet = new SnippetFolder(snippetType).find(packFolder, reference);
            if (!snippet.found()) {
                errors.add(path + " references missing " + snippetType + " snippet '" + reference + "'.");
                return null;
            }
            try {
                return PackValidationIo.parseJson(snippet.file());
            } catch (IOException | RuntimeException e) {
                errors.add(path + " could not read snippet '" + reference + "': " + e.getMessage());
                return null;
            }
        }
        errors.add(path + " must be an object or a " + snippetType + " snippet reference.");
        return null;
    }

    private static Path resolveContained(Path root, String relative) {
        try {
            Path path = root.resolve(relative).normalize();
            return path.startsWith(root) ? path : null;
        } catch (InvalidPathException ignored) {
            return null;
        }
    }

    private static void validateNumber(String path, JSONObject owner, String field,
                                       double minimum, double maximum, List<String> errors) {
        if (!owner.has(field)) {
            return;
        }
        if (!(owner.opt(field) instanceof Number number) || !Double.isFinite(number.doubleValue())
                || number.doubleValue() < minimum || number.doubleValue() > maximum) {
            errors.add(path + "." + field + " must be finite and between " + minimum + " and " + maximum + ".");
        }
    }

    private static void validateInteger(String path, JSONObject owner, String field, int minimum,
                                        int maximum, int fallback, List<String> errors) {
        Object raw = owner.has(field) ? owner.opt(field) : fallback;
        if (!(raw instanceof Number number) || !Double.isFinite(number.doubleValue())
                || number.doubleValue() != Math.rint(number.doubleValue())
                || number.doubleValue() < minimum || number.doubleValue() > maximum) {
            errors.add(path + "." + field + " must be an integer between " + minimum + " and " + maximum + ".");
        }
    }

    private static void validateBoolean(String path, JSONObject owner, String field, List<String> errors) {
        if (owner.has(field) && !(owner.opt(field) instanceof Boolean)) {
            errors.add(path + "." + field + " must be a boolean.");
        }
    }
}
