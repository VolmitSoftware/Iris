package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.generation.decoration.IrisDecorationPart;
import art.arcane.iris.generation.decoration.IrisDecorator;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyMaterials;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.FloatRange;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.IntRange;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;

import java.util.List;

/** The bound and shape checks hydrology settings run on pack values, each failing with the field it names. */
final class HydrologyChecks {
    private HydrologyChecks() {
    }

    static float unit(double value, String field) {
        if (!Double.isFinite(value) || value < 0D || value > 1D) {
            throw new IllegalArgumentException("Hydrology " + field + " must be within 0..1, got " + value);
        }
        return (float) value;
    }

    static void requireScalarWithin(double value, double min, double max, String field) {
        if (!Double.isFinite(value) || value < min || value > max) {
            throw new IllegalArgumentException("Hydrology " + field + " must stay within " + min + ".." + max + ", got " + value);
        }
    }

    static void requireWithin(double value, double min, double max, String field, List<? extends Number> written) {
        if (value < min || value > max) {
            throw new IllegalArgumentException("Hydrology range " + field + " must stay within " + min + ".." + max + ", got " + written);
        }
    }

    static void requireDecorators(List<IrisDecorator> decorators, String path) {
        if (decorators == null) {
            return;
        }
        for (int index = 0; index < decorators.size(); index++) {
            requireDecorator(decorators.get(index), path + "[" + index + "]");
        }
    }

    static void requireDecorator(IrisDecorator decorator, String path) {
        if (decorator == null) {
            throw new IllegalArgumentException(path + " is empty; write it as a decorator object");
        }
        requireWaterPart(decorator.getPartOf(), path);
        requireWrittenDecoratorPalette(decorator, path);
        requireBlockNames(decorator.getPalette(), path + ".palette");
        requireBlockNames(decorator.getTopPalette(), path + ".topPalette");
        requireBlockNames(decorator.getWhitelist(), path + ".whitelist");
        requireBlockNames(decorator.getBlacklist(), path + ".blacklist");
        requirePlacement(decorator, path);
    }

    private static void requireWaterPart(IrisDecorationPart part, String path) {
        boolean water = part == IrisDecorationPart.SEA_FLOOR || part == IrisDecorationPart.SEA_SURFACE || part == IrisDecorationPart.SHORE_LINE;
        if (!water) {
            throw new IllegalArgumentException(path + ".partOf is " + part + "; water decorators grow on SEA_FLOOR (the bed under the water),"
                    + " SEA_SURFACE (still water) or SHORE_LINE (dry ground beside the water)");
        }
    }

    private static void requireWrittenDecoratorPalette(IrisDecorator decorator, String path) {
        if (decorator.getPalette() == null || decorator.getPalette().isEmpty()) {
            throw new IllegalArgumentException(path + ".palette has no blocks: its list is empty;"
                    + " write it as [{\"block\": \"minecraft:seagrass\"}]");
        }
        if (new IrisDecorator().getPalette().equals(decorator.getPalette())) {
            throw new IllegalArgumentException(path + ".palette is missing or misspelt, so it would grow the default 'grass';"
                    + " write it as [{\"block\": \"minecraft:seagrass\"}], naming grass as minecraft:short_grass");
        }
    }

    private static void requirePlacement(IrisDecorator decorator, String path) {
        if (decorator.getForceBlock() != null) {
            throw new IllegalArgumentException(path + ".forceBlock is not allowed: it would replace the ground that holds the water");
        }
        if (!(decorator.getChance() >= 0D && decorator.getChance() <= 1D)) {
            throw new IllegalArgumentException(path + ".chance must stay within 0..1, got " + decorator.getChance());
        }
        if (decorator.getStackMin() < 1 || decorator.getStackMin() > decorator.getStackMax()) {
            throw new IllegalArgumentException(path + " needs 1 <= stackMin <= stackMax, got stackMin " + decorator.getStackMin()
                    + " and stackMax " + decorator.getStackMax());
        }
    }

    static void requireBlockNames(List<IrisBlockData> blocks, String path) {
        if (blocks == null) {
            return;
        }
        for (int index = 0; index < blocks.size(); index++) {
            IrisBlockData block = blocks.get(index);
            if (block == null || block.getBlock() == null || block.getBlock().isBlank()) {
                throw new IllegalArgumentException(path + "[" + index + "] names no block");
            }
        }
    }

    static void requireWrittenPalette(IrisMaterialPalette palette, String field) {
        if (palette != null && unwritten(palette)) {
            throw new IllegalArgumentException("Hydrology " + field + " has no blocks: its \"palette\" list is missing, misspelt or empty;"
                    + " write it as {\"palette\": [{\"block\": \"minecraft:sand\"}]} or leave it unset to keep the biome's layers");
        }
    }

    static boolean unwritten(IrisMaterialPalette palette) {
        return palette.getPalette() == null || palette.getPalette().isEmpty() || palette.isFallbackPalette();
    }

    static void requireAreaOrder(int minArea, int maxArea, String field) {
        if (minArea > maxArea) {
            throw new IllegalArgumentException("Hydrology " + field + ".minArea " + minArea + " is above " + field + ".maxArea " + maxArea);
        }
    }

    static FloatRange floatRange(List<Double> values, String field, RangeFloor floor) {
        requirePair(values, field, floor);
        return new FloatRange(values.get(0).floatValue(), values.get(1).floatValue());
    }

    static IntRange intRange(List<Integer> values, String field, RangeFloor floor) {
        requirePair(values, field, floor);
        return new IntRange(values.get(0), values.get(1));
    }

    static void requirePair(List<? extends Number> values, String field, RangeFloor floor) {
        if (values == null || values.size() != 2 || values.get(0) == null || values.get(1) == null) {
            throw new IllegalArgumentException("Hydrology range " + field + " must be written as [min, max], got " + values);
        }
        double min = values.get(0).doubleValue();
        if (min > values.get(1).doubleValue()) {
            throw new IllegalArgumentException("Hydrology range " + field + " has its min above its max: " + values);
        }
        boolean belowFloor = switch (floor) {
            case NON_NEGATIVE -> min < 0D;
            case POSITIVE -> min <= 0D;
        };
        if (belowFloor) {
            throw new IllegalArgumentException("Hydrology range " + field + " must " + floor.requirement + ", got " + values);
        }
    }

    static void requireShoreDepth(IrisHydrologyMaterials materials, String field) {
        if (materials != null) {
            requireAtLeast(materials.getShoreDepth(), 1, field + ".shoreDepth");
        }
    }

    static void requireWithin(int value, int min, int max, String field) {
        if (value < min || value > max) {
            throw new IllegalArgumentException("Hydrology " + field + " must stay within " + min + ".." + max + ", got " + value);
        }
    }

    static void requireAtLeast(int value, int min, String field) {
        if (value < min) {
            throw new IllegalArgumentException("Hydrology " + field + " must be at least " + min + ", got " + value);
        }
    }

    static void requireNonNegative(double value, String field) {
        if (!(Double.isFinite(value) && value >= 0D)) {
            throw new IllegalArgumentException("Hydrology " + field + " must be a finite value of at least 0, got " + value);
        }
    }

    static void requirePositive(float value, String field) {
        if (!(Float.isFinite(value) && value > 0f)) {
            throw new IllegalArgumentException("Hydrology " + field + " must be a finite value above 0, got " + value);
        }
    }

    enum RangeFloor {
        NON_NEGATIVE("not go below 0"),
        POSITIVE("stay above 0");

        private final String requirement;

        RangeFloor(String requirement) {
            this.requirement = requirement;
        }
    }
}
