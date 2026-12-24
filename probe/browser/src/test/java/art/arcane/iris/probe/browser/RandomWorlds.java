/*
 * Iris is a World Generator for Minecraft Servers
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

package art.arcane.iris.probe.browser;

import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.volmlib.util.interpolation.InterpolationMethod;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.util.SplittableRandom;

/** Small packs with one dimension named world, whose settings are random but the same in every run. */
final class RandomWorlds {
    static final String DIMENSION = "world";
    private static final int[] BOUNDS_STEPS = {4, 4, 8, 16};
    private static final int[] SAMPLING_STEPS = {1, 1, 1, 2, 4};

    private final SplittableRandom random;
    private final RandomGenerators noise;
    private final JsonObject files = new JsonObject();
    private final int biomes;
    private final int generators;

    private RandomWorlds(long seed) {
        random = new SplittableRandom(seed);
        noise = new RandomGenerators(random);
        biomes = random.nextInt(4, 14);
        generators = random.nextInt(1, 7);
    }

    /** The files by their path. */
    static JsonObject of(long seed) {
        RandomWorlds world = new RandomWorlds(seed);
        world.write();
        return world.files;
    }

    /** The same files with a dimension that keeps to one of its biomes, one of its regions or both. */
    static JsonObject focused(long seed) {
        RandomWorlds world = new RandomWorlds(seed);
        world.write();
        String path = "dimensions/" + DIMENSION + ".json";
        JsonObject dimension = JsonParser.parseString(world.files.get(path).getAsString()).getAsJsonObject();
        if (seed % 3 > 0) {
            dimension.addProperty("focus", "some/biome" + world.random.nextInt(world.biomes));
        }
        if (seed % 3 < 2) {
            dimension.addProperty("focusRegion", "region" + world.random.nextInt(dimension.getAsJsonArray("regions").size()));
        }
        world.put(path, dimension.toString());
        return world.files;
    }

    private void write() {
        put("expressions/wave.json", "{\"variables\": [{\"name\": \"n\", \"styleValue\": {\"style\": \"SIMPLEX\", \"zoom\": 0.4}}], \"expression\": \"0.5 + n * sin(x / 90) / 2\"}");
        put("snippet/style/shared.json", noise.style(1).toString());
        for (int index = 0; index < generators; index++) {
            JsonObject generator = noise.generator();
            JsonObject interpolator = new JsonObject();
            interpolator.addProperty("function", any(InterpolationMethod.values()).name());
            interpolator.addProperty("horizontalScale", random.nextInt(2) == 0 ? 7D : random.nextDouble(1D, 24D));
            generator.add("interpolator", interpolator);
            put("generators/ground" + index + ".json", generator.toString());
        }
        for (int index = 0; index < biomes; index++) {
            put("biomes/some/biome" + index + ".json", biome(index).toString());
        }
        int regions = random.nextInt(1, 5);
        JsonArray listed = new JsonArray();
        for (int index = 0; index < regions; index++) {
            put("regions/region" + index + ".json", region().toString());
            listed.add(index == 0 || random.nextInt(4) > 0 ? new JsonPrimitive("region" + index) : weighted("region", "region" + index));
        }
        put("dimensions/" + DIMENSION + ".json", dimension(listed).toString());
    }

    private JsonObject dimension(JsonArray regions) {
        JsonObject dimension = new JsonObject();
        dimension.addProperty("name", "World");
        dimension.addProperty("version", 1);
        dimension.add("regions", regions);
        for (String style : new String[]{"regionStyle", "continentalStyle", "landBiomeStyle", "seaBiomeStyle", "shoreBiomeStyle", "caveBiomeStyle"}) {
            dimension.add(style, style());
        }
        noise.maybe(dimension, "landChance", 0.2D, 0.8D);
        for (String zoom : new String[]{"regionZoom", "continentZoom", "biomeZoom", "landZoom", "seaZoom"}) {
            noise.maybe(dimension, zoom, 0.2D, 3D);
        }
        JsonObject height = new JsonObject();
        height.addProperty("min", -64);
        height.addProperty("max", 256);
        dimension.add("dimensionHeight", height);
        dimension.addProperty("fluidHeight", random.nextInt(20, 100));
        dimension.addProperty("biomeBoundsSamplingStep", BOUNDS_STEPS[random.nextInt(BOUNDS_STEPS.length)]);
        dimension.addProperty("terrainSamplingStep", SAMPLING_STEPS[random.nextInt(SAMPLING_STEPS.length)]);
        if (random.nextInt(3) == 0) {
            JsonObject overlay = new JsonObject();
            overlay.add("generator", style());
            overlay.addProperty("min", -random.nextInt(9));
            overlay.addProperty("max", random.nextInt(9));
            JsonArray overlays = new JsonArray();
            overlays.add(overlay);
            dimension.add("overlayNoise", overlays);
        }
        return dimension;
    }

    private JsonObject region() {
        JsonObject region = new JsonObject();
        region.addProperty("name", "Region" + "!".repeat(random.nextInt(5)));
        region.addProperty("rarity", random.nextInt(1, 5));
        region.add("landBiomes", biomes(random.nextInt(1, 5), 0));
        region.add("seaBiomes", biomes(random.nextInt(3), 0));
        region.add("shoreBiomes", biomes(random.nextInt(3), 0));
        region.add("caveBiomes", biomes(random.nextInt(4), 0));
        for (String zoom : new String[]{"landBiomeZoom", "seaBiomeZoom", "shoreBiomeZoom", "caveBiomeZoom", "shoreHeightZoom"}) {
            noise.maybe(region, zoom, 0.3D, 3D);
        }
        noise.maybe(region, "shoreHeightMin", 0D, 4D);
        noise.maybe(region, "shoreHeightMax", 0D, 12D);
        noise.maybe(region, "shoreMinimumWidth", 0D, 20D);
        return region;
    }

    private JsonObject biome(int number) {
        JsonObject biome = new JsonObject();
        biome.addProperty("name", "Biome " + number);
        biome.addProperty("derivative", "minecraft:plains");
        biome.addProperty("rarity", random.nextInt(1, 7));
        biome.add("childStyle", style());
        noise.maybe(biome, "childShrinkFactor", 0.5D, 3D);
        if (random.nextInt(3) == 0) {
            biome.add("children", biomes(random.nextInt(1, 4), number + 1));
        }
        JsonArray links = new JsonArray();
        for (int count = random.nextInt(4); count > 0; count--) {
            JsonObject link = new JsonObject();
            int low = random.nextInt(-30, 60);
            link.addProperty("generator", "ground" + random.nextInt(generators));
            link.addProperty("min", low);
            link.addProperty("max", random.nextInt(4) == 0 ? low : low + random.nextInt(80));
            links.add(link);
        }
        if (!links.isEmpty()) {
            biome.add("generators", links);
        }
        return biome;
    }

    /** Biomes from this number on, so that no weighted list leads back to itself. */
    private JsonArray biomes(int count, int first) {
        JsonArray listed = new JsonArray();
        boolean weighted = random.nextInt(3) == 0;
        for (int index = 0; index < count && first < biomes; index++) {
            String key = "some/biome" + random.nextInt(first, biomes);
            listed.add(weighted && random.nextInt(2) == 0 ? weighted("biome", key) : new JsonPrimitive(key));
        }
        return listed;
    }

    private JsonObject weighted(String property, String key) {
        JsonObject entry = new JsonObject();
        entry.addProperty(property, key);
        entry.addProperty("weight", random.nextInt(1, 6));
        return entry;
    }

    private JsonElement style() {
        JsonObject style = switch (random.nextInt(8)) {
            case 0 -> new JsonObject();
            case 1 -> {
                JsonObject expression = new JsonObject();
                expression.addProperty("expression", "wave");
                yield expression;
            }
            case 2 -> null;
            default -> noise.style(1);
        };
        if (style == null) {
            return new JsonPrimitive("snippet/style/shared");
        }
        if (style.isEmpty()) {
            style.addProperty("style", any(NoiseStyle.values()).name());
            style.addProperty("seed", random.nextInt(100));
        }
        return style;
    }

    private <T> T any(T[] values) {
        return values[random.nextInt(values.length)];
    }

    private void put(String path, String text) {
        files.addProperty(path, text);
    }
}
