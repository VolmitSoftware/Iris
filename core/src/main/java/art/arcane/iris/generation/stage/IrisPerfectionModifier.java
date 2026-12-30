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

package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.chunk.ColumnExtent;
import art.arcane.iris.generation.chunk.SectionBuffer;
import art.arcane.iris.generation.hydrology.grid.GridCompute;
import art.arcane.iris.generation.chunk.SectionBuffer.ColumnFlags;
import art.arcane.iris.generation.decoration.IrisSpeleothems;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.EngineAssignedModifier;
import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.iris.generation.block.BoundBlockState;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.block.B;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.iris.generation.concurrent.BurstExecutor;
import art.arcane.volmlib.util.scheduling.PrecisionStopwatch;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import it.unimi.dsi.fastutil.ints.IntArrayList;

public class IrisPerfectionModifier extends EngineAssignedModifier<NativeBlockState> {
    private static final int SOLID = 1;
    private static final int SPIKE = 2;
    private static final int DECORANT = 4;
    private static final int RESCAN = 1 << 16;
    private static final int SLICE_TASKS = 4;
    private static final List<String> SIDES = List.of("north", "east", "south", "west");
    private static final BoundBlockState AIR = BoundBlockState.of("AIR");
    private static final BoundBlockState WATER = BoundBlockState.of("WATER");
    private static final Map<String, BoundBlockState> ORE_BASES = buildOreBases();

    public IrisPerfectionModifier(Engine engine) {
        super(engine, "Perfection");
    }

    private static Map<String, BoundBlockState> buildOreBases() {
        Map<String, BoundBlockState> map = new HashMap<>();
        BoundBlockState stone = BoundBlockState.of("STONE");
        BoundBlockState deepslate = BoundBlockState.of("DEEPSLATE");
        BoundBlockState netherrack = BoundBlockState.of("NETHERRACK");
        BoundBlockState blackstone = BoundBlockState.of("BLACKSTONE");
        map.put("minecraft:coal_ore", stone);
        map.put("minecraft:copper_ore", stone);
        map.put("minecraft:iron_ore", stone);
        map.put("minecraft:gold_ore", stone);
        map.put("minecraft:redstone_ore", stone);
        map.put("minecraft:lapis_ore", stone);
        map.put("minecraft:diamond_ore", stone);
        map.put("minecraft:emerald_ore", stone);
        map.put("minecraft:deepslate_coal_ore", deepslate);
        map.put("minecraft:deepslate_copper_ore", deepslate);
        map.put("minecraft:deepslate_iron_ore", deepslate);
        map.put("minecraft:deepslate_gold_ore", deepslate);
        map.put("minecraft:deepslate_redstone_ore", deepslate);
        map.put("minecraft:deepslate_lapis_ore", deepslate);
        map.put("minecraft:deepslate_diamond_ore", deepslate);
        map.put("minecraft:deepslate_emerald_ore", deepslate);
        map.put("minecraft:nether_gold_ore", netherrack);
        map.put("minecraft:nether_quartz_ore", netherrack);
        map.put("minecraft:ancient_debris", netherrack);
        map.put("minecraft:gilded_blackstone", blackstone);
        return map;
    }

    private static String baseKey(NativeBlockState state) {
        String key = state.key();
        int bracket = key.indexOf('[');
        return bracket < 0 ? key : key.substring(0, bracket);
    }

    @Override
    public void onModify(int x, int z, Hunk<NativeBlockState> output, boolean multicore, ChunkContext context) {
        PrecisionStopwatch p = PrecisionStopwatch.start();
        if (getDimension().isHideOresForHiddenOre()) {
            hideOres(output, multicore);
        }
        int[] masks = surfaceMasks(ColumnFlags.sections(output));
        int tasks = multicore ? SLICE_TASKS : 1;
        int slicesPerTask = 16 / tasks;
        BurstExecutor burst = burst().burst(multicore);
        for (int task = 0; task < tasks; task++) {
            int firstSlice = task * slicesPerTask;
            burst.queue(() -> perfectSlices(output, firstSlice, firstSlice + slicesPerTask, x, z, masks));
        }
        burst.complete();

        getEngine().getMetrics().getPerfection().put(p.getMilliseconds());
    }

    // The palette is stable until the workers start. A spike can change its neighbours vertically,
    // so those columns always take the original path. All mutations still go through the listener.
    static int[] surfaceMasks(SectionBuffer buffer) {
        if (buffer == null) return null;
        int count = buffer.sectionCount();
        while (count > 0 && buffer.section(count - 1) == null) count--;
        if (count == 0) return new int[0];
        int height = Math.min(count * 16, buffer.getHeight());
        NativeBlockState[] palette = buffer.palette();
        short[] codes = new short[palette.length];
        boolean any = false;
        for (int id = 1; id < codes.length; id++) {
            NativeBlockState state = palette[id];
            int code = (state.isAir() || state.isFluid() ? 0 : SOLID)
                    | (IrisSpeleothems.isSpike(state) ? SPIKE : 0) | (B.isDecorant(state) ? DECORANT : 0);
            codes[id] = (short) code;
            any |= (code & (SPIKE | DECORANT)) != 0;
        }
        if (!any) return new int[0];
        short[][] sections = new short[count][];
        for (int index = 0; index < count; index++) sections[index] = buffer.section(index);
        int[] result = GridCompute.surfaces(codes, sections, height);
        return result != null ? result : scanSurfaces(codes, sections, height);
    }

    static int[] scanSurfaces(short[] codes, short[][] sections, int height) {
        int[] result = new int[sections.length * 256];
        for (int s = 0; s < sections.length; s++) {
            short[] blocks = sections[s];
            if (blocks == null) continue;
            int limit = Math.min(16, height - s * 16) * 256;
            for (int i = 0; i < limit; i++) {
                int code = codes[blocks[i] & 0xffff];
                if ((code & (SPIKE | DECORANT)) == 0) continue;
                int cell = s * 256 + (i & 255);
                if ((code & SPIKE) != 0 || (s == 0 && i < 256)) {
                    result[cell] |= RESCAN;
                } else if ((code & SOLID) != 0) {
                    int above = 0;
                    if (i + 256 < limit) above = blocks[i + 256] & 0xffff;
                    else if (s + 1 < sections.length && sections[s + 1] != null) {
                        above = sections[s + 1][i & 255] & 0xffff;
                    }
                    if ((codes[above] & SOLID) == 0) result[cell] |= 1 << (i >> 8);
                }
            }
        }
        return result;
    }

    private void perfectSlices(Hunk<NativeBlockState> output, int firstSlice, int lastSlice, int originX, int originZ,
                               int[] masks) {
        IntArrayList surfaces = new IntArrayList();
        StateFlags states = new StateFlags();
        NativeBlockState air = AIR.get();
        NativeBlockState water = WATER.get();
        ColumnFlags columns = new ColumnFlags(output, states::of);
        byte[] column = new byte[output.getHeight()];
        for (int x = firstSlice; x < lastSlice; x++) {
            for (int z = 0; z < 16; z++) {
                try {
                    if (masks != null) {
                        surfaces.clear();
                        boolean rescan = false;
                        for (int i = masks.length - 256 + (z << 4) + x; i >= 0; i -= 256) {
                            int bits = masks[i];
                            if ((bits & RESCAN) != 0) {
                                rescan = true;
                                break;
                            }
                            while (bits != 0) {
                                int top = 31 - Integer.numberOfLeadingZeros(bits);
                                surfaces.add((i >>> 8) * 16 + top);
                                bits ^= 1 << top;
                            }
                        }
                        if (!rescan && (surfaces.isEmpty() || !removeUnsupportedDecorants(output, x, z, surfaces, air))) continue;
                    }
                    perfectColumn(output, x, z, surfaces, states, air, water, columns, column);
                } catch (Throwable e) {
                    GenerationFailures.skipPlacement(e, "perfection", "column", originX + x, -1, originZ + z, "none");
                }
            }
        }
    }

    private static void perfectColumn(Hunk<NativeBlockState> output, int x, int z, IntArrayList surfaces,
                                      StateFlags states, NativeBlockState air, NativeBlockState water,
                                      ColumnFlags columns, byte[] column) {
        do {
            surfaces.clear();
            int highest = Math.min(output.getHeight() - 1, ColumnExtent.highestStoredY(output, x, z));
            columns.read(x, z, 0, Math.max(0, highest), column);
            int top = Math.max(highest, 0);
            while (top > 0 && (column[top] & SOLID) == 0) {
                top--;
            }
            boolean inside = true;
            surfaces.add(top);
            boolean columnRead = true;
            for (int y = top; y >= 0; y--) {
                int flags = columnRead ? column[y] : states.of(output.get(x, y, z));
                if ((flags & SPIKE) != 0) {
                    flags = states.of(normalizeSpike(output.get(x, y, z), output, x, z, y, air, water));
                    columnRead = false;
                }
                boolean now = (flags & SOLID) != 0;
                if (now != inside) {
                    inside = now;
                    if (inside) {
                        surfaces.add(y);
                    }
                }
            }
        } while (removeUnsupportedDecorants(output, x, z, surfaces, air));
    }

    private static boolean removeUnsupportedDecorants(Hunk<NativeBlockState> output, int x, int z,
                                                      IntArrayList surfaces, NativeBlockState air) {
        boolean changed = false;
        for (int index = 0; index < surfaces.size(); index++) {
            int y = surfaces.getInt(index);
            NativeBlockState tip = output.get(x, y, z);
            // A button on a wall is held from the side, whatever lies below it.
            if (!B.isDecorant(tip) || "wall".equals(IrisProceduralBlocks.propertyValue(tip, "face")) || isHeldFromTheSide(output, x, y, z, tip)) {
                continue;
            }
            NativeBlockState below = output.get(x, y - 1, z);
            boolean remove = below == null || !B.canPlaceOnto(tip, below);
            boolean removeBelow = false;
            if (!remove && "lower".equals(IrisProceduralBlocks.propertyValue(below, "half"))) {
                NativeBlockState support = output.get(x, y - 2, z);
                if (support == null || !B.canPlaceOnto(below, support)) {
                    remove = true;
                    removeBelow = true;
                }
            }
            if (remove) {
                changed = true;
                output.set(x, y, z, air);
                if (removeBelow) {
                    output.set(x, y - 1, z, air);
                }
            }
        }
        return changed;
    }

    /** Whether a vine, glow lichen or sculk vein still has a wall on one of its sides. The next chunk counts as a wall. */
    private static boolean isHeldFromTheSide(Hunk<NativeBlockState> output, int x, int y, int z, NativeBlockState state) {
        if (!B.isVineBlock(state)) {
            return false;
        }
        for (String side : SIDES) {
            if (!"true".equals(IrisProceduralBlocks.propertyValue(state, side))) {
                continue;
            }
            int[] offset = IrisProceduralBlocks.faceOffset(side);
            int wallX = x + offset[0];
            int wallZ = z + offset[2];
            if (wallX < 0 || wallX > 15 || wallZ < 0 || wallZ > 15 || isWall(output.get(wallX, y, wallZ))) {
                return true;
            }
        }
        return false;
    }

    /** Leaves out what this pass may take away itself, so the order of the columns does not matter. */
    private static boolean isWall(NativeBlockState state) {
        return state != null && !state.isAir() && !state.isFluid() && !B.isDecorant(state) && !IrisSpeleothems.isSpike(state);
    }

    static NativeBlockState normalizeSpike(NativeBlockState state, Hunk<NativeBlockState> output,
                                              int x, int z, int y, NativeBlockState air, NativeBlockState water) {
        if (IrisSpeleothems.isSupported(state, output, x, z, y)) {
            IrisSpeleothems.finishAtTip(output, x, z, y);
            return output.get(x, y, z);
        }

        String material = IrisProceduralBlocks.materialKey(state);
        String direction = IrisProceduralBlocks.propertyValue(state, "vertical_direction");
        boolean upward = "up".equals(direction);
        int step = upward ? 1 : -1;
        int nextY = y;
        while (nextY >= 0 && nextY < output.getHeight()) {
            NativeBlockState current = output.get(x, nextY, z);
            if (!IrisSpeleothems.isSpike(current)
                    || !material.equals(IrisProceduralBlocks.materialKey(current))
                    || !direction.equals(IrisProceduralBlocks.propertyValue(current, "vertical_direction"))) {
                break;
            }
            output.set(x, nextY, z, current.isWaterLogged() ? water : air);
            nextY += step;
        }

        if (nextY >= 0 && nextY < output.getHeight()) {
            NativeBlockState retained = output.get(x, nextY, z);
            if (IrisSpeleothems.isSpike(retained)
                    && material.equals(IrisProceduralBlocks.materialKey(retained))
                    && !direction.equals(IrisProceduralBlocks.propertyValue(retained, "vertical_direction"))) {
                IrisSpeleothems.finishColumn(output, x, z, nextY, 1, !upward);
            }
        }
        return output.get(x, y, z);
    }

    private void hideOres(Hunk<NativeBlockState> output, boolean multicore) {
        BurstExecutor burst = burst().burst(multicore);
        int height = output.getHeight();
        int slicesPerTask = 16 / SLICE_TASKS;
        for (int firstSlice = 0; firstSlice < 16; firstSlice += slicesPerTask) {
            int first = firstSlice;
            burst.queue(() -> {
                for (int i = first; i < first + slicesPerTask; i++) {
                    for (int j = 0; j < 16; j++) {
                        for (int k = height - 1; k >= 0; k--) {
                            NativeBlockState block = output.get(i, k, j);
                            if (block == null) {
                                continue;
                            }
                            BoundBlockState base = ORE_BASES.get(baseKey(block));
                            if (base != null) {
                                output.set(i, k, j, base.get());
                            }
                        }
                    }
                }
            });
        }
        burst.complete();
    }

    private static final class StateFlags {
        private static final int SLOTS = 64;

        private final NativeBlockState[] states = new NativeBlockState[SLOTS];
        private final byte[] flags = new byte[SLOTS];

        private int of(NativeBlockState state) {
            if (state == null) {
                return 0;
            }
            int slot = System.identityHashCode(state) & (SLOTS - 1);
            if (states[slot] == state) {
                return flags[slot];
            }
            int computed = (state.isAir() || state.isFluid() ? 0 : SOLID) | (IrisSpeleothems.isSpike(state) ? SPIKE : 0);
            states[slot] = state;
            flags[slot] = (byte) computed;
            return computed;
        }
    }
}
