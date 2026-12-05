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

package art.arcane.iris.generation.biome;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;

import java.util.function.Function;

/**
 * Vanilla derivative and biome scatter resolution for {@link IrisBiome}. IrisBiome is Gson
 * deserialized from pack JSON, so its fields stay put and only the behavior lives here.
 */
final class IrisBiomeDerivatives {
    private IrisBiomeDerivatives() {
    }

    static String namespacedBiomeKey(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String trimmed = key.trim();
        return trimmed.indexOf(':') >= 0 ? trimmed : "minecraft:" + trimmed;
    }

    static String getVanillaDerivativeKey(String derivative, String vanillaDerivative) {
        String resolved = namespacedBiomeKey(vanillaDerivative);
        return resolved == null ? namespacedBiomeKey(derivative) : resolved;
    }

    static String getStructureDerivativeKey(IrisBiome biome) {
        String key = biome.getVanillaDerivativeKey();
        if (key == null || !key.startsWith("minecraft:")) {
            return key;
        }
        if (biome.isSea() && !isVanillaSeaStructureBiome(key)) {
            return "minecraft:the_void";
        }
        if (biome.isShore() && !isVanillaShoreStructureBiome(key)) {
            return "minecraft:beach";
        }
        return key;
    }

    static boolean isVanillaSeaStructureBiome(String key) {
        return key != null && (key.contains("ocean") || key.endsWith("river"));
    }

    static boolean isVanillaShoreStructureBiome(String key) {
        return key != null && (key.endsWith("beach") || key.endsWith("shore"));
    }

    static <B> B resolveVanillaDerivative(String derivative, String vanillaDerivative, Function<String, B> platformBiome) {
        B vanilla = vanillaDerivative == null ? null : platformBiome.apply(vanillaDerivative);
        return vanilla == null ? platformBiome.apply(derivative) : vanilla;
    }

    static String getAuthoredSkyBiome(IrisBiome biome, RNG rng, Engine engine, double x, double y, double z) {
        KList<String> biomeSkyScatter = biome.getBiomeSkyScatter();

        if (biomeSkyScatter.isEmpty()) {
            return getAuthoredGroundBiome(biome, rng, engine, x, y, z);
        }

        return pickScatterEntry(biome, biomeSkyScatter, rng, engine, x, y, z);
    }

    static String getAuthoredGroundBiome(IrisBiome biome, RNG rng, Engine engine, double x, double y, double z) {
        KList<String> biomeScatter = biome.getBiomeScatter();

        if (biomeScatter.isEmpty()) {
            return biome.getDerivative();
        }

        if (biomeScatter.size() == 1) {
            return biomeScatter.get(0);
        }

        return biome.getBiomeGenerator(rng, engine).fit(biomeScatter, x, y, z);
    }

    static String getSkyBiomeKey(IrisBiome biome, RNG rng, Engine engine, double x, double y, double z) {
        KList<String> biomeSkyScatter = biome.getBiomeSkyScatter();

        if (biomeSkyScatter.isEmpty()) {
            return getGroundBiomeKey(biome, rng, engine, x, y, z);
        }

        return physicalBiomeKey(engine, namespacedBiomeKey(pickScatterEntry(biome, biomeSkyScatter, rng, engine, x, y, z)));
    }

    static String getGroundBiomeKey(IrisBiome biome, RNG rng, Engine engine, double x, double y, double z) {
        KList<String> biomeScatter = biome.getBiomeScatter();

        if (biomeScatter.isEmpty()) {
            return physicalBiomeKey(engine, biome.getDerivativeKey());
        }

        return physicalBiomeKey(engine, namespacedBiomeKey(pickScatterEntry(biome, biomeScatter, rng, engine, x, y, z)));
    }

    static KList<String> getVisibleBiomeKeys(IrisBiome biome, Engine engine) {
        KList<String> keys = new KList<>();
        if (biome.getBiomeScatter().isEmpty()) {
            keys.add(physicalBiomeKey(engine, biome.getDerivativeKey()));
        }
        for (String scatter : biome.getBiomeScatter()) {
            keys.add(physicalBiomeKey(engine, namespacedBiomeKey(scatter)));
        }
        for (String scatter : biome.getBiomeSkyScatter()) {
            keys.add(physicalBiomeKey(engine, namespacedBiomeKey(scatter)));
        }
        return keys;
    }

    static IrisBiomeCustom getCustomBiome(IrisBiome biome, RNG rng, Engine engine, double x, double y, double z) {
        KList<IrisBiomeCustom> customDerivitives = biome.getCustomDerivitives();

        if (customDerivitives.size() == 1) {
            return customDerivitives.get(0);
        }

        return customDerivitives.get(biome.getBiomeGenerator(rng, engine).fit(0, customDerivitives.size() - 1, x, y, z));
    }

    private static String pickScatterEntry(IrisBiome biome, KList<String> scatter, RNG rng, Engine engine,
                                           double x, double y, double z) {
        if (scatter.size() == 1) {
            return scatter.get(0);
        }

        return scatter.get(biome.getBiomeGenerator(rng, engine).fit(0, scatter.size() - 1, x, y, z));
    }

    private static String physicalBiomeKey(Engine engine, String logicalKey) {
        if (engine == null || logicalKey == null) {
            return logicalKey;
        }
        return engine.getData().physicalBiomeResourceKey(engine.getDimension(), logicalKey);
    }
}
