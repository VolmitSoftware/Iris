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

package art.arcane.iris.probe;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.volmlib.util.stream.ProceduralStream;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** What the engine itself puts at a list of block columns, before rivers and 3D terrain. */
public final class EngineMaps {
    private EngineMaps() {
    }

    /** One list of columns for every seed, in the order of the columns. */
    public static List<List<Column>> of(Path pack, String dimension, long[] seeds, List<int[]> places) throws Exception {
        List<List<Column>> maps = new ArrayList<>();
        try (RealPackProbeSupport.Workspace workspace = RealPackProbeSupport.openWorkspace(pack.toFile(), dimension, "[browser]")) {
            for (long seed : seeds) {
                try (RealPackProbeSupport.EngineSession session = workspace.openEngine(seed, false, "map")) {
                    IrisComplex complex = session.engine().getComplex();
                    ProceduralStream<Double> ground = complex.getLand() == null ? complex.getBaseTerrainHeightStream() : complex.getNaturalHeightStream();
                    int bottom = session.engine().getMinHeight();
                    List<Column> columns = new ArrayList<>();
                    for (int[] place : places) {
                        columns.add(new Column(complex.getRegionStream().get(place[0], place[1]).getLoadKey(), Map.of(
                                "biome", key(complex.getBaseBiomeStream().get(place[0], place[1])),
                                "land", key(complex.getLandBiomeStream().get(place[0], place[1])),
                                "sea", key(complex.getSeaBiomeStream().get(place[0], place[1])),
                                "shore", key(complex.getShoreBiomeStream().get(place[0], place[1])),
                                "cave", key(complex.getCaveBiomeStream().get(place[0], place[1])),
                                "surface", key(complex.getNaturalTrueBiomeStream().get(place[0], place[1]))),
                                ground.getDouble(place[0], place[1]) + bottom));
                    }
                    maps.add(columns);
                }
            }
        }
        return maps;
    }

    /** What {@code question} finds out about an engine of the pack. */
    public static <T> T ask(Path pack, String dimension, long seed, Question<T> question) throws Exception {
        try (RealPackProbeSupport.Workspace workspace = RealPackProbeSupport.openWorkspace(pack.toFile(), dimension, "[browser]");
             RealPackProbeSupport.EngineSession session = workspace.openEngine(seed, false, "ask")) {
            return question.ask(session.engine());
        }
    }

    private static String key(IrisBiome biome) {
        return biome == null || biome.getLoadKey() == null ? "" : biome.getLoadKey();
    }

    @FunctionalInterface
    public interface Question<T> {
        T ask(Engine engine) throws Exception;
    }

    /**
     * @param biomes the biome of every target, empty where the region lists none
     * @param height world Y of the ground
     */
    public record Column(String region, Map<String, String> biomes, double height) {
    }
}
