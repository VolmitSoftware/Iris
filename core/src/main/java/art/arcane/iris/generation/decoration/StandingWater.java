package art.arcane.iris.generation.decoration;

import art.arcane.iris.generation.block.B;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Writes the blocks of objects and structures over the finished terrain of a chunk. They hold water where the terrain has
 * water, unless they stand in a room with air there, and where water that was drawn with them reaches. Everywhere else they
 * are dry, and water plants are left out. Under water, so is whatever water washes off.
 */
public final class StandingWater {
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final Map<NativeBlockState, Kind> KINDS = new ConcurrentHashMap<>();

    private final Hunk<NativeBlockState> blocks;
    /** What stood before each block that was drawn with water where the terrain has none. */
    private final Int2ObjectMap<NativeBlockState> loose = new Int2ObjectOpenHashMap<>();
    /** What was drawn dry and took in the water of the terrain. */
    private final IntOpenHashSet soaked = new IntOpenHashSet();
    /** The water or the ground that stood where something was written that water washes off. */
    private final Int2ObjectMap<NativeBlockState> washed = new Int2ObjectOpenHashMap<>();
    /** Where air was written into the water of the terrain. */
    private final IntArrayList emptied = new IntArrayList();
    private NativeBlockState lastState;
    private Kind lastKind;

    private enum Kind {
        NEVER_WET,
        WASHED_OFF,
        AIR,
        DRAWN_DRY,
        DRAWN_WET,
        WATER_PLANT
    }

    public StandingWater(Hunk<NativeBlockState> blocks) {
        this.blocks = blocks;
    }

    public void set(int x, int y, int z, NativeBlockState state) {
        Kind kind = kind(state);
        if (kind == Kind.NEVER_WET) {
            blocks.set(x, y, z, state);
            return;
        }
        NativeBlockState terrain = blocks.get(x, y, z);
        boolean wet = holdsWater(terrain);
        if (kind == Kind.WASHED_OFF) {
            blocks.set(x, y, z, state);
            if (terrain != null && !terrain.isAir()) {
                washed.put(cell(x, y, z), terrain);
            }
            return;
        }
        if (kind == Kind.AIR) {
            blocks.set(x, y, z, state);
            if (wet) {
                emptied.add(cell(x, y, z));
            }
            return;
        }
        if (wet) {
            blocks.set(x, y, z, waterlogged(state, true));
            if (kind == Kind.DRAWN_DRY) {
                soaked.add(cell(x, y, z));
            }
            return;
        }
        blocks.set(x, y, z, state);
        if (kind != Kind.DRAWN_DRY) {
            loose.put(cell(x, y, z), terrain);
        }
    }

    /** Dries what no water reaches, after the last block. */
    public void settle() {
        dryRooms();
        flood(true);
        flood(false);
        washed.clear();
        if (loose.isEmpty()) {
            return;
        }
        IntArrayFIFOQueue reached = new IntArrayFIFOQueue();
        for (int cell : loose.keySet()) {
            if (isFed(cell & 15, cell >> 8, cell >> 4 & 15)) {
                reached.enqueue(cell);
            }
        }
        while (!reached.isEmpty()) {
            int cell = reached.dequeueInt();
            if (!loose.containsKey(cell)) {
                continue;
            }
            loose.remove(cell);
            int x = cell & 15;
            int y = cell >> 8;
            int z = cell >> 4 & 15;
            blocks.set(x, y, z, waterlogged(blocks.get(x, y, z), true));
            if (y > 0) {
                reached.enqueue(cell - 256);
            }
            for (int[] side : SIDES) {
                if (isInside(x + side[0], z + side[1])) {
                    reached.enqueue(cell(x + side[0], y, z + side[1]));
                }
            }
        }
        for (Int2ObjectMap.Entry<NativeBlockState> dry : loose.int2ObjectEntrySet()) {
            int cell = dry.getIntKey();
            int x = cell & 15;
            int y = cell >> 8;
            int z = cell >> 4 & 15;
            NativeBlockState state = blocks.get(x, y, z);
            blocks.set(x, y, z, kind(state) == Kind.WATER_PLANT ? dry.getValue() : waterlogged(state, false));
        }
        loose.clear();
    }

    private void dryRooms() {
        for (int index = 0; index < emptied.size(); index++) {
            int cell = emptied.getInt(index);
            int x = cell & 15;
            int y = cell >> 8;
            int z = cell >> 4 & 15;
            if (!blocks.get(x, y, z).isAir()) {
                continue;
            }
            dry(x, y - 1, z);
            dry(x, y + 1, z);
            for (int[] side : SIDES) {
                dry(x + side[0], y, z + side[1]);
            }
        }
        emptied.clear();
        soaked.clear();
    }

    private void dry(int x, int y, int z) {
        if (!isInside(x, z) || y < 0 || y >= blocks.getHeight()) {
            return;
        }
        int cell = cell(x, y, z);
        washed.remove(cell);
        if (soaked.contains(cell)) {
            blocks.set(x, y, z, waterlogged(blocks.get(x, y, z), false));
        }
    }

    /**
     * Leaves out what water washes off, unless a room with air keeps the water away.
     *
     * @param inWater whether it goes through what was written into water, or through what was written into the ground and has water above or beside it
     */
    private void flood(boolean inWater) {
        for (Int2ObjectMap.Entry<NativeBlockState> before : washed.int2ObjectEntrySet()) {
            int cell = before.getIntKey();
            int x = cell & 15;
            int y = cell >> 8;
            int z = cell >> 4 & 15;
            NativeBlockState state = blocks.get(x, y, z);
            if (holdsWater(before.getValue()) != inWater || kind(state) != Kind.WASHED_OFF || !inWater && !isFed(x, y, z)) {
                continue;
            }
            blocks.set(x, y, z, before.getValue());
            if (y + 1 < blocks.getHeight() && !washed.containsKey(cell + 256) && isUpperHalf(blocks.get(x, y + 1, z), state)) {
                blocks.set(x, y + 1, z, B.getAirState());
            }
        }
    }

    private static boolean isUpperHalf(NativeBlockState state, NativeBlockState lower) {
        return state != null && "lower".equals(IrisProceduralBlocks.propertyValue(lower, "half"))
                && "upper".equals(IrisProceduralBlocks.propertyValue(state, "half")) && state.materialKey().equals(lower.materialKey());
    }

    /** Whether water stands above or beside the position. */
    private boolean isFed(int x, int y, int z) {
        if (y + 1 < blocks.getHeight() && feeds(x, y + 1, z)) {
            return true;
        }
        for (int[] side : SIDES) {
            if (isInside(x + side[0], z + side[1]) && feeds(x + side[0], y, z + side[1])) {
                return true;
            }
        }
        return false;
    }

    private boolean feeds(int x, int y, int z) {
        return holdsWater(blocks.get(x, y, z)) && !loose.containsKey(cell(x, y, z));
    }

    private static int cell(int x, int y, int z) {
        return y << 8 | z << 4 | x;
    }

    private static boolean isInside(int x, int z) {
        return x >= 0 && x < 16 && z >= 0 && z < 16;
    }

    private static boolean holdsWater(NativeBlockState state) {
        if (state == null || state.isAir()) {
            return false;
        }
        return state.isWater() || state.isWaterLogged()
                || IrisProceduralBlocks.isWaterPlant(state) && !IrisProceduralBlocks.hasProperty(state, "waterlogged");
    }

    private static NativeBlockState waterlogged(NativeBlockState state, boolean wet) {
        String value = wet ? "true" : "false";
        String current = IrisProceduralBlocks.propertyValue(state, "waterlogged");
        return current == null || current.equals(value) ? state : state.withProperty("waterlogged", value);
    }

    private Kind kind(NativeBlockState state) {
        if (state != lastState) {
            lastKind = KINDS.computeIfAbsent(state, StandingWater::kindOf);
            lastState = state;
        }
        return lastKind;
    }

    private static Kind kindOf(NativeBlockState state) {
        if (state.isAir()) {
            return Kind.AIR;
        }
        if (IrisProceduralBlocks.isWaterPlant(state)) {
            return Kind.WATER_PLANT;
        }
        if (IrisProceduralBlocks.isWashedOff(state)) {
            return Kind.WASHED_OFF;
        }
        String drawn = IrisProceduralBlocks.propertyValue(state, "waterlogged");
        return drawn == null ? Kind.NEVER_WET : drawn.equals("true") ? Kind.DRAWN_WET : Kind.DRAWN_DRY;
    }
}
