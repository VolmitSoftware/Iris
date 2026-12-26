package art.arcane.iris.generation.datapack.biome;

import art.arcane.iris.generation.datapack.noise.PerlinNoise;
import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.random.LegacyRandom;

import java.util.Arrays;
import java.util.List;
import java.util.function.ToIntFunction;

/** Biomes that mods put into the End. */
interface EndBiomes {
    /** Whether the height is asked at the corner of a cell, while the game asks once for a chunk. */
    boolean isByCell();

    /** @param plain the biome that the cell has in the game */
    int biome(int plain, int quartX, int quartZ);

    /**
     * @param areas   what TerraBlender and Fabric API know. With both, TerraBlender answers first and Fabric is not asked.
     * @param numbers gives a biome its number, also one that the game does not have there
     */
    static EndBiomes read(Json areas, long seed, ToIntFunction<String> numbers) {
        Blended blended = new Blended();
        Replaced replaced = new Replaced(new PerlinNoise(new LegacyRandom(seed)));
        for (Json area : areas.elements()) {
            String name = area.need("area").asString();
            List<Json> choices = area.need("biomes").elements();
            int[] biomes = new int[choices.size()];
            double[] weights = new double[biomes.length];
            for (int i = 0; i < biomes.length; i++) {
                biomes[i] = numbers.applyAsInt(DataFiles.fullId(choices.get(i).need("biome").asString()));
                weights[i] = choices.get(i).need("weight").asDouble();
            }
            if (area.has("of")) {
                replaced.add(name, numbers.applyAsInt(DataFiles.fullId(area.get("of").asString())), biomes, weights);
            } else {
                blended.add(name, seed, area.need("size").asInt(), biomes, weights);
            }
        }
        return blended.isEmpty() ? replaced : blended;
    }

    /** TerraBlender: each height of the land has patches of its own biomes. */
    final class Blended implements EndBiomes {
        // In the order of BiomeSource.end.
        private static final List<String> AREAS = List.of("", "highlands", "midlands", "island", "edge");
        private final Patches[] patches = new Patches[AREAS.size()];
        private final int[][] biomes = new int[AREAS.size()][];

        private void add(String area, long seed, int size, int[] biomes, double[] weights) {
            int index = AREAS.indexOf(area);
            if (index < 1) {
                throw new IllegalArgumentException("unknown area of the End " + area);
            }
            int[] whole = new int[weights.length];
            for (int i = 0; i < whole.length; i++) {
                whole[i] = (int) weights[i];
            }
            patches[index] = new Patches(seed, size, whole);
            this.biomes[index] = biomes;
        }

        private boolean isEmpty() {
            for (Patches area : patches) {
                if (area != null) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public boolean isByCell() {
            return true;
        }

        @Override
        public int biome(int plain, int quartX, int quartZ) {
            return patches[plain] == null ? plain : biomes[plain][patches[plain].at(quartX, quartZ)];
        }
    }

    /** Fabric API: a noise picks what a biome of the game becomes. */
    final class Replaced implements EndBiomes {
        private static final double SCALE = 64D;
        private static final int HIGHLANDS = 1;
        private static final int MIDLANDS = 2;
        private static final int BARRENS = 4;

        /** @param bounds the sum of the weights up to and with each biome */
        private record Choice(int[] biomes, double[] bounds) {
        }

        private final PerlinNoise noise;
        // By the number of the biome that they stand for.
        private Choice[] replacements = {};
        private Choice[] midlands = {};
        private Choice[] barrens = {};

        private Replaced(PerlinNoise noise) {
            this.noise = noise;
        }

        private void add(String area, int of, int[] biomes, double[] weights) {
            double[] bounds = new double[weights.length];
            double sum = 0D;
            for (int i = 0; i < bounds.length; i++) {
                sum += weights[i];
                bounds[i] = sum;
            }
            Choice choice = biomes.length == 0 ? null : new Choice(biomes, bounds);
            switch (area) {
                case "biomes" -> replacements = with(replacements, of, choice);
                case "midlands" -> midlands = with(midlands, of, choice);
                case "barrens" -> barrens = with(barrens, of, choice);
                default -> throw new IllegalArgumentException("unknown area of the End " + area);
            }
        }

        private static Choice[] with(Choice[] choices, int of, Choice choice) {
            Choice[] all = Arrays.copyOf(choices, Math.max(choices.length, of + 1));
            all[of] = choice;
            return all;
        }

        @Override
        public boolean isByCell() {
            return false;
        }

        @Override
        public int biome(int plain, int quartX, int quartZ) {
            if (plain != MIDLANDS && plain != BARRENS) {
                return pick(replacements, plain, plain, quartX, quartZ);
            }
            int highlands = pick(replacements, HIGHLANDS, HIGHLANDS, quartX, quartZ);
            return pick(plain == MIDLANDS ? midlands : barrens, highlands, plain, quartX, quartZ);
        }

        private int pick(Choice[] choices, int of, int otherwise, int quartX, int quartZ) {
            Choice choice = of < choices.length ? choices[of] : null;
            if (choice == null) {
                return otherwise;
            }
            int last = choice.bounds.length - 1;
            double drawn = Math.min(Math.abs(noise.get(quartX / SCALE, 0D, quartZ / SCALE)), 1F) * choice.bounds[last];
            int index = 0;
            while (index < last && drawn >= choice.bounds[index]) {
                index++;
            }
            return choice.biomes[index];
        }
    }
}
