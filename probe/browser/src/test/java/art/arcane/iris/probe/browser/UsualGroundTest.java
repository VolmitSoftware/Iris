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

import art.arcane.iris.generation.datapack.terrain.LandChunk;
import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.generation.datapack.terrain.LandGenerator;
import art.arcane.iris.generation.land.SampleHills;
import org.junit.Test;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;

public class UsualGroundTest {
    private static final String ID = SampleHills.DIMENSION;
    private static final Map<String, String> STRIPS = Map.of(
            "dimension/" + ID, """
                    {"type": {"min_y": 0, "height": 64}, "generator": {"type": "minecraft:noise", "settings": "%s",
                     "biome_source": {"type": "minecraft:multi_noise", "biomes": [%s, %s]}}}"""
                    .formatted(ID, biome(SampleHills.HEATH, 0D, 0.3D), biome(SampleHills.MEADOW, 0.3D, 2D)),
            "worldgen/noise_settings/" + ID, """
                    {"noise": {"min_y": 0, "height": 64}, "sea_level": 0, "legacy_random_source": false, "default_fluid": "minecraft:water",
                     "noise_router": {"vegetation": 0, "continents": 0, "erosion": 0, "depth": 0, "ridges": 0, "chunk_surface_level": 0,
                      "temperature": {"type": "minecraft:abs", "input": {"type": "minecraft:noise", "noise": "sample:strips", "xz_scale": 2, "y_scale": 0}},
                      "final_density": {"type": "minecraft:gradient", "axis": "y", "from_coordinate": 0, "to_coordinate": 64, "from_value": 1, "to_value": -1}},
                     "material_rule": {"type": "minecraft:sequence", "sequence": [
                      {"type": "minecraft:condition", "if_true": {"type": "minecraft:biome", "biome_is": ["%s"]},
                       "then_run": {"type": "minecraft:block", "result_state": "minecraft:gravel"}},
                      {"type": "minecraft:block", "result_state": "minecraft:dirt"}]}}""".formatted(SampleHills.HEATH));

    /** A rule sees the biomes of single blocks, whose edges are not those of the cells that a map shows. */
    @Test
    public void theEdgeOfANarrowBiomeHasTheGroundOfItsMiddle() {
        LandDimension land = LandDimension.load(new SampleHills(STRIPS), ID, LandDimension.NORMAL, 4242L);
        LandGenerator generator = land.generator();
        UsualGround ground = new UsualGround(land.states(), land.generator());
        Set<String> found = new TreeSet<>();
        for (int chunkX = 0; chunkX < 24; chunkX++) {
            LandChunk chunk = generator.chunk(chunkX, 0);
            for (int x = 0; x < 16; x += 4) {
                for (int z = 0; z < 16; z += 4) {
                    String biome = land.biomes().get(chunk.biome(x >> 2, chunk.floor(x, z) - 1 >> 2, z >> 2)).id();
                    found.add(biome + " " + Set.copyOf(ground.at((chunkX << 4) + x, z)));
                }
            }
        }
        assertEquals(Set.of(SampleHills.HEATH + " " + Set.of("", "minecraft:gravel"), SampleHills.MEADOW + " " + Set.of("", "minecraft:dirt")), found);
    }

    private static String biome(String id, double from, double to) {
        return """
                {"biome": "%s", "parameters": {"temperature": [%s, %s], "humidity": 0, "continentalness": 0, "erosion": 0, "weirdness": 0, "depth": 0, "offset": 0}}"""
                .formatted(id, from, to);
    }
}
