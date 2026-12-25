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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.cave.field.HeightBand;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisEngineMantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.mantle.runtime.MantleDataAdapter;
import art.arcane.volmlib.util.mantle.runtime.MantleHooks;
import art.arcane.volmlib.util.math.Position2;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Blocks that the carvers of an engine open in its mantle, under flat ground instead of its own. */
public final class EngineCaves {
    private final int bottom;
    private final int height;
    private final Map<Position2, MantleChunk<Matter>> chunks = new HashMap<>();
    private final Set<List<Integer>> pillars = new HashSet<>();
    private final CaveDesign design;

    private EngineCaves(Engine engine, String key, int ground, CaveSample.Box box) throws Exception {
        bottom = engine.getWorld().minHeight();
        height = engine.getHeight();
        IrisCave cave = engine.getData().getCaveLoader().load(key);
        design = CaveDesign.of(CaveWorld.of(engine), cave, 0L);
        IrisCaveCarver3D noise = cave.shaped() ? null : new IrisCaveCarver3D(engine, cave.noise());
        EngineMantle mantle = engine.getMantle();
        MantleDataAdapter<Matter> adapter = IrisEngineMantle.createRuntimeDataAdapter(engine.getData());
        int[] surface = new int[256];
        Arrays.fill(surface, ground - bottom);
        double[] weights = new double[256];
        Arrays.fill(weights, 1D);
        for (int x = (box.x() >> 4) - 1; x <= (box.x() + box.width() * box.step() >> 4) + 1; x++) {
            for (int z = (box.z() >> 4) - 1; z <= (box.z() + box.depth() * box.step() >> 4) + 1; z++) {
                MantleChunk<Matter> chunk = new MantleChunk<>((height + 15) >> 4, x, z, adapter, MantleHooks.NONE);
                StandingPillars standing = new StandingPillars(height);
                chunks.put(new Position2(x, z), chunk);
                try (MantleWriter writer = MantleWriter.around(mantle, mantle.getMantle(), chunk, x, z, 0)) {
                    if (noise == null) {
                        design.carve(new MantleCaveCellSink(chunk, height), x, z, weights, surface, HeightBand.UNLIMITED, standing);
                    } else {
                        noise.carve(writer, x, z, null, 0D, 0D, null, surface);
                    }
                }
                int left = x << 4;
                int top = z << 4;
                standing.forEach((int localX, int y, int localZ) -> pillars.add(List.of(left + localX, y, top + localZ)));
            }
        }
    }

    /** The cells of a view as the engine leaves them, before loose rock is opened. */
    public static byte[] cells(Engine engine, String key, int ground, CaveSample.Box box) throws Exception {
        return new EngineCaves(engine, key, ground, box).read(box);
    }

    /** The density that a carver of the engine reads at every block. */
    public static double[] density(Engine engine, String key, CaveSample.Box box) throws Exception {
        IrisCave cave = engine.getData().getCaveLoader().load(key);
        IrisCaveCarver3D noise = new IrisCaveCarver3D(engine, cave.noise());
        CaveCarveScratch scratch = CaveCarveScratch.borrow();
        double[] values = new double[box.width() * box.height() * box.depth()];
        for (int index = 0; index < values.length; index++) {
            int[] place = place(box, index);
            values[index] = noise.sampleDensityOptimized(scratch, place[0], place[1] - engine.getWorld().minHeight(), place[2]);
        }
        scratch.release();
        return values;
    }

    private byte[] read(CaveSample.Box box) {
        byte[] cells = new byte[box.width() * box.height() * box.depth()];
        for (int index = 0; index < cells.length; index++) {
            int[] place = place(box, index);
            int y = place[1] - bottom;
            MatterCavern cell = at(place[0], y, place[2]);
            if (cell != null && cell.isCavern()) {
                cells[index] = (byte) CavePreview.Cell.of(cell, place[0], y, place[2], this::at).ordinal();
            } else if (pillars.contains(List.of(place[0], y, place[2]))) {
                cells[index] = (byte) CavePreview.Cell.PILLAR.ordinal();
            }
        }
        return cells;
    }

    private static int[] place(CaveSample.Box box, int index) {
        int layer = box.width() * box.depth();
        return new int[]{box.x() + index % box.width() * box.step(), box.y() + index / layer,
                box.z() + index % layer / box.width() * box.step()};
    }

    private MatterCavern at(int x, int y, int z) {
        return y < 0 || y >= height ? null : TerrainMatterView.getComposedCavern(chunks.get(new Position2(x >> 4, z >> 4)), x, y, z);
    }
}
