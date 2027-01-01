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

package art.arcane.iris.structure.object;

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.BlockFace;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What a turned object holds and which cells it empties, as offsets from where it is placed.
 *
 * @param fixtures what blocks hold, by their index in the bake
 * @param cleared  x, y and z of every cell to empty, one after another
 */
public record PlacementContents(Map<Integer, ObjectFixture> fixtures, int[] cleared) {
    static final PlacementContents NONE = new PlacementContents(Map.of(), new int[0]);

    /** The blocks a turned object ends up with, and what they hold. */
    public record Kept(RotationResampler.Targets targets, PlacementContents contents) {
    }

    /** Where a block of the source object that holds something is, and the block it rests on, null for one that rests on none. */
    public record Source(IrisBlockVector position, IrisBlockVector support, ObjectFixture fixture) {
    }

    /** The contents after a turn that moves every block to a cell of its own. */
    static PlacementContents turned(ObjectDetails details, Map<Integer, Source> held, Turn turn) {
        Map<Integer, ObjectFixture> fixtures = new HashMap<>();
        held.forEach((index, source) -> fixtures.put(index, source.fixture()));
        int[] cleared = new int[details.cleared().size() * 3];
        IrisBlockVector target = new IrisBlockVector(0, 0, 0);
        int next = 0;
        for (IrisBlockVector position : details.cleared()) {
            RotationResampler.transform(position, target, turn.spin(), turn.ceilingHang(), turn.translate());
            cleared[next++] = (int) Math.round(target.getX());
            cleared[next++] = (int) Math.round(target.getY());
            cleared[next++] = (int) Math.round(target.getZ());
        }
        return new PlacementContents(fixtures, cleared);
    }

    /** What an object turned by any angles ends up with, for a copy of it that is made without placing it. */
    public static Kept resampled(ObjectDetails details, Map<Integer, Source> held, RotationResampler blocks, RotationResampler clearedCells,
                                 double xDegrees, double yDegrees, double zDegrees) {
        Turn turn = new Turn(new SpinKernel(IrisObjectRotation.of(xDegrees, yDegrees, zDegrees), 0, 0, 0), false, null);
        return resampled(details, held, turn.resample(blocks), clearedCells, turn);
    }

    /** Any other turn may lose a block or repeat it. A block that holds something ends up in exactly one cell. */
    static Kept resampled(ObjectDetails details, Map<Integer, Source> held, RotationResampler.Targets targets,
                          RotationResampler clearedCells, Turn turn) {
        int[] sources = targets.sources().clone();
        Long2IntOpenHashMap cells = new Long2IntOpenHashMap(sources.length);
        cells.defaultReturnValue(-1);
        Map<Integer, IntArrayList> copies = new HashMap<>();
        for (int index = 0; index < sources.length; index++) {
            cells.put(cell(targets.x()[index], targets.y()[index], targets.z()[index]), index);
            if (held.containsKey(sources[index])) {
                copies.computeIfAbsent(sources[index], ignored -> new IntArrayList()).add(index);
            }
        }
        Map<Integer, ObjectFixture> fixtureByTarget = new HashMap<>();
        IntOpenHashSet dropped = new IntOpenHashSet();
        LongOpenHashSet sourceCleared = new LongOpenHashSet();
        details.cleared().forEach(position -> sourceCleared.add(cell(position.getBlockX(), position.getBlockY(), position.getBlockZ())));
        IntArrayList opened = new IntArrayList();
        for (int source : held.keySet().stream().sorted().toList()) {
            Source block = held.get(source);
            IntArrayList own = copies.getOrDefault(source, new IntArrayList());
            int kept = keptCopy(block, own, targets, cells, turn);
            if (kept < 0 || sources[kept] != source && held.containsKey(sources[kept])) {
                continue;
            }
            sources[kept] = source;
            fixtureByTarget.put(kept, block.fixture());
            if (block.fixture().single()) {
                own.rem(kept);
                dropped.addAll(own);
                if (standsInClearing(block.position(), sourceCleared)) {
                    opened.addAll(own);
                }
            }
        }

        int count = sources.length - dropped.size();
        int[] x = new int[count];
        int[] y = new int[count];
        int[] z = new int[count];
        int[] kept = new int[count];
        Map<Integer, ObjectFixture> fixtures = new HashMap<>();
        int next = 0;
        for (int index = 0; index < sources.length; index++) {
            if (dropped.contains(index)) {
                continue;
            }
            x[next] = targets.x()[index];
            y[next] = targets.y()[index];
            z[next] = targets.z()[index];
            kept[next] = sources[index];
            ObjectFixture fixture = fixtureByTarget.get(index);
            if (fixture != null) {
                fixtures.put(next, fixture);
            }
            next++;
        }

        IntArrayList cleared = new IntArrayList();
        if (!details.cleared().isEmpty()) {
            RotationResampler.Targets empty = turn.resample(clearedCells);
            for (int index = 0; index < empty.count(); index++) {
                if (cells.get(cell(empty.x()[index], empty.y()[index], empty.z()[index])) < 0) {
                    cleared.addAll(List.of(empty.x()[index], empty.y()[index], empty.z()[index]));
                }
            }
        }
        for (int index : opened) {
            cleared.addAll(List.of(targets.x()[index], targets.y()[index], targets.z()[index]));
        }
        return new Kept(new RotationResampler.Targets(x, y, z, kept), new PlacementContents(fixtures, cleared.toIntArray()));
    }

    /** The copy that still touches what the block rests on, else the one where the block itself moves to, else any. */
    private static int keptCopy(Source block, IntArrayList own, RotationResampler.Targets targets, Long2IntOpenHashMap cells, Turn turn) {
        if (block.support() != null) {
            IrisBlockVector support = turn.apply(block.support());
            for (int index : own) {
                if (Math.abs(targets.x()[index] - support.getBlockX()) + Math.abs(targets.y()[index] - support.getBlockY())
                        + Math.abs(targets.z()[index] - support.getBlockZ()) == 1) {
                    return index;
                }
            }
        }
        IrisBlockVector target = turn.apply(block.position());
        int exact = cells.get(cell(target.getBlockX(), target.getBlockY(), target.getBlockZ()));
        return own.isEmpty() || own.contains(exact) ? exact : own.getInt(0);
    }

    private static boolean standsInClearing(IrisBlockVector position, LongOpenHashSet cleared) {
        for (BlockFace face : BlockFace.values()) {
            if (cleared.contains(cell(position.getBlockX() + face.stepX(), position.getBlockY() + face.stepY(), position.getBlockZ() + face.stepZ()))) {
                return true;
            }
        }
        return false;
    }

    private static long cell(int x, int y, int z) {
        return ((long) (x & 0x1FFFFF)) | ((long) (y & 0x1FFFFF) << 21) | ((long) (z & 0x1FFFFF) << 42);
    }

    /** How a placement turns and moves its object. */
    record Turn(SpinKernel spin, boolean ceilingHang, IrisBlockVector translate) {
        /** The cell {@code source} moves to. */
        IrisBlockVector apply(IrisBlockVector source) {
            IrisBlockVector target = new IrisBlockVector(0, 0, 0);
            RotationResampler.transform(source, target, spin, ceilingHang, translate);
            return new IrisBlockVector((int) Math.round(target.getX()), (int) Math.round(target.getY()), (int) Math.round(target.getZ()));
        }

        RotationResampler.Targets resample(RotationResampler cells) {
            return cells.resample(spin, ceilingHang, translate);
        }
    }
}
