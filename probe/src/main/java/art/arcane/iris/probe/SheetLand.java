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

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.layout.GroundColumn;
import art.arcane.iris.structure.layout.GroundWorks;
import art.arcane.iris.structure.layout.LayoutBounds;
import art.arcane.iris.structure.layout.LayoutTerrain;
import art.arcane.iris.structure.object.IObjectPlacer;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * A made-up piece of land to try layouts on: seeded, endless, and changed only where something was built. It is grass land,
 * or Underworld ground once {@code land.top} is set: {@code land.top}, {@code land.under}, {@code land.rock},
 * {@code land.shore} and {@code land.plants} each name blocks, comma separated, of which every column takes one.
 */
final class SheetLand implements LayoutTerrain, IObjectPlacer {
    private static final int BASE = 70;
    private static final int RIVER_LEVEL = 66;
    private static final int SKIRT = 5;
    private static final double PLANTS = 0.14D;

    /** The shapes of land a sheet shows. */
    enum Shape {
        FLAT, HILLS, STEEP, RIVER
    }

    private final Shape shape;
    private final long seed;
    private final Map<Long, NativeBlockState> changed = new HashMap<>();
    private final NativeBlockState[] grass = states("land.top", "grass_block", "netherrack");
    private final NativeBlockState[] dirt = states("land.under", "dirt", "netherrack");
    private final NativeBlockState[] stone = states("land.rock", "stone", "blackstone");
    private final NativeBlockState[] sand = states("land.shore", "sand", "basalt,magma_block,blackstone");
    private final NativeBlockState[] plants = states("land.plants", "short_grass", "crimson_roots,crimson_roots,crimson_fungus");
    private final NativeBlockState water = state(isUnderworld() ? "lava" : "water");

    SheetLand(Shape shape, long seed) {
        this.shape = shape;
        this.seed = seed;
    }

    private static boolean isUnderworld() {
        return System.getProperty("land.top") != null;
    }

    private static NativeBlockState[] states(String property, String above, String below) {
        return Arrays.stream(System.getProperty(property, isUnderworld() ? below : above).split(",")).map(SheetLand::state).toArray(NativeBlockState[]::new);
    }

    private NativeBlockState pick(NativeBlockState[] states, int x, int y, int z) {
        return states[(int) (grain(x + 31 * y, z - 17 * y) * states.length)];
    }

    private static NativeBlockState state(String name) {
        return B.getState("minecraft:" + name);
    }

    @Override
    public int ground(int x, int z) {
        double rough = noise(x, z, 9) * 1.6;
        return (int) Math.round(switch (shape) {
            case FLAT -> BASE + noise(x, z, 24) * 1.4;
            case HILLS -> BASE + noise(x, z, 34) * 11 + rough;
            case STEEP -> BASE + 0.42 * x + 0.12 * z + noise(x, z, 26) * 6 + rough;
            case RIVER -> {
                double land = BASE + noise(x, z, 40) * 5 + rough;
                double bank = Math.abs(x - 17 - 7 * Math.sin(z / 19D)) - 5;
                yield bank < 0 ? RIVER_LEVEL - 3 : Math.min(land, RIVER_LEVEL + bank * 0.8);
            }
        });
    }

    @Override
    public int waterSurface(int x, int z) {
        return shape == Shape.RIVER && ground(x, z) < RIVER_LEVEL ? RIVER_LEVEL : DRY;
    }

    @Override
    public int minY() {
        return -63;
    }

    @Override
    public int maxY() {
        return 319;
    }

    private double noise(int x, int z, double zoom) {
        double scaledX = x / zoom + seed * 0.731;
        double scaledZ = z / zoom - seed * 0.413;
        int cellX = (int) Math.floor(scaledX);
        int cellZ = (int) Math.floor(scaledZ);
        double alongX = ease(scaledX - cellX);
        double alongZ = ease(scaledZ - cellZ);
        double near = grain(cellX, cellZ) * (1 - alongX) + grain(cellX + 1, cellZ) * alongX;
        double far = grain(cellX, cellZ + 1) * (1 - alongX) + grain(cellX + 1, cellZ + 1) * alongX;
        return near * (1 - alongZ) + far * alongZ - 0.5;
    }

    private static double ease(double t) {
        return t * t * (3 - 2 * t);
    }

    private double grain(int x, int z) {
        long mixed = seed + x * 0x9E3779B97F4A7C15L + z * 0xC2B2AE3D27D4EB4FL;
        mixed = (mixed ^ mixed >>> 30) * 0xBF58476D1CE4E5B9L;
        mixed = (mixed ^ mixed >>> 27) * 0x94D049BB133111EBL;
        return ((mixed ^ mixed >>> 31) >>> 11) * 0x1.0p-53;
    }

    /** A number that changes with every block that was built, whatever the order. */
    String digest() {
        long digest = 0;
        for (Map.Entry<Long, NativeBlockState> entry : changed.entrySet()) {
            long mixed = (entry.getKey() ^ (long) entry.getValue().key().hashCode() << 20) * 0x9E3779B97F4A7C15L;
            digest += (mixed ^ mixed >>> 32) * 0xC2B2AE3D27D4EB4FL;
        }
        return Long.toHexString(digest) + " of " + changed.size();
    }

    /** Prints what would not stay as it was built. */
    void check() {
        SheetCheck.print(this, shape + " " + seed, changed);
    }

    /** Lets plants grow on every column nothing keeps bare. */
    void grow(GroundWorks works, LayoutBounds around) {
        for (int x = around.minX(); x <= around.maxX(); x++) {
            for (int z = around.minZ(); z <= around.maxZ(); z++) {
                GroundColumn column = works.at(x, z);
                int y = column == null ? ground(x, z) : column.y();
                if ((column == null || column.surface().planted()) && !isWater(x, z) && grain(x, z + 9_999) < PLANTS
                        && !changed.containsKey(position(x, y, z)) && get(x, y + 1, z).isAir()) {
                    set(x, y + 1, z, pick(plants, x, y, z));
                }
            }
        }
    }

    /** The blocks of the area that can be seen, and enough of the ground under its edges to look solid. */
    Map<IrisBlockVector, NativeBlockState> visible(LayoutBounds around, int highest) {
        Map<IrisBlockVector, NativeBlockState> visible = new HashMap<>();
        int middleX = (around.minX() + around.maxX()) / 2;
        int middleZ = (around.minZ() + around.maxZ()) / 2;
        for (int x = around.minX(); x <= around.maxX(); x++) {
            for (int z = around.minZ(); z <= around.maxZ(); z++) {
                boolean edge = !around.grown(-1).contains(x, z);
                int lowest = Math.min(Math.min(top(x, z), Math.min(top(x + 1, z), top(x - 1, z))), Math.min(top(x, z + 1), top(x, z - 1))) - SKIRT;
                for (int y = highest; y >= lowest; y--) {
                    NativeBlockState state = get(x, y, z);
                    if (!state.isAir() && (edge || isOpen(x, y, z))) {
                        visible.put(new IrisBlockVector(x - middleX, y - BASE, z - middleZ), state);
                    }
                }
            }
        }
        return visible;
    }

    /**
     * What was built between two heights without the ground around it, but for the natural blocks its hollows border on.
     *
     * @param covered the columns whose surface is shown as well, so the rock over the rooms can be read; null for none
     */
    Map<IrisBlockVector, NativeBlockState> inside(LayoutBounds around, int lowest, int highest, LayoutBounds covered) {
        Map<IrisBlockVector, NativeBlockState> inside = new HashMap<>();
        int middleX = (around.minX() + around.maxX()) / 2;
        int middleZ = (around.minZ() + around.maxZ()) / 2;
        for (int x = around.minX(); x <= around.maxX(); x++) {
            for (int z = around.minZ(); z <= around.maxZ(); z++) {
                for (int y = lowest; y <= highest; y++) {
                    NativeBlockState state = get(x, y, z);
                    boolean rim = covered != null && covered.contains(x, z) && y == ground(x, z);
                    if (!state.isAir() && (rim || changed.containsKey(position(x, y, z)) || besideDugOut(x, y, z))) {
                        inside.put(new IrisBlockVector(x - middleX, y - lowest, z - middleZ), state);
                    }
                }
            }
        }
        return inside;
    }

    /**
     * What stands in a hollow and the sides of it one looks at from above, from the south and from the east: everything
     * that would hide its inside is left out.
     */
    Map<IrisBlockVector, NativeBlockState> cutOpen(LayoutBounds around, int lowest, int highest) {
        Map<IrisBlockVector, NativeBlockState> inside = new HashMap<>();
        for (int x = around.minX(); x <= around.maxX(); x++) {
            for (int z = around.minZ(); z <= around.maxZ(); z++) {
                for (int y = lowest; y <= highest; y++) {
                    NativeBlockState state = get(x, y, z);
                    boolean backs = isHollow(x + 1, y, z) || isHollow(x, y + 1, z) || isHollow(x, y, z + 1);
                    boolean hangs = !state.isOccluding() && !state.isFluid() && isRock(x, y + 1, z);
                    if (!state.isAir() && (state.isOccluding() ? backs : !hangs && changed.containsKey(position(x, y, z)))) {
                        inside.put(new IrisBlockVector(x, y, z), state);
                    }
                }
            }
        }
        return inside;
    }

    /** Everything around that borders on something one sees through, in world positions. */
    Map<IrisBlockVector, NativeBlockState> around(LayoutBounds around, int lowest, int highest) {
        Map<IrisBlockVector, NativeBlockState> seen = new HashMap<>();
        for (int x = around.minX(); x <= around.maxX(); x++) {
            for (int z = around.minZ(); z <= around.maxZ(); z++) {
                for (int y = lowest; y <= highest; y++) {
                    NativeBlockState state = get(x, y, z);
                    if (!state.isAir() && (changed.containsKey(position(x, y, z)) || besideDugOut(x, y, z))) {
                        seen.put(new IrisBlockVector(x, y, z), state);
                    }
                }
            }
        }
        return seen;
    }

    private boolean isHollow(int x, int y, int z) {
        return changed.containsKey(position(x, y, z)) && !get(x, y, z).isOccluding();
    }

    private boolean isRock(int x, int y, int z) {
        return get(x, y, z).isOccluding();
    }

    private boolean besideDugOut(int x, int y, int z) {
        return isDugOut(x + 1, y, z) || isDugOut(x - 1, y, z) || isDugOut(x, y + 1, z) || isDugOut(x, y - 1, z) || isDugOut(x, y, z + 1) || isDugOut(x, y, z - 1);
    }

    private boolean isDugOut(int x, int y, int z) {
        NativeBlockState state = changed.get(position(x, y, z));
        return state != null && !state.isOccluding() && y <= ground(x, z);
    }

    private int top(int x, int z) {
        int top = ground(x, z);
        while (get(x, top, z).isAir()) {
            top--;
        }
        return top;
    }

    private boolean isOpen(int x, int y, int z) {
        return seesThrough(x + 1, y, z) || seesThrough(x - 1, y, z) || seesThrough(x, y + 1, z) || seesThrough(x, y - 1, z)
                || seesThrough(x, y, z + 1) || seesThrough(x, y, z - 1);
    }

    private boolean seesThrough(int x, int y, int z) {
        return !get(x, y, z).isOccluding();
    }

    @Override
    public int getHighest(int x, int z, IrisData data) {
        return ground(x, z);
    }

    @Override
    public int getHighest(int x, int z, IrisData data, boolean ignoreFluid) {
        return ignoreFluid || !isWater(x, z) ? ground(x, z) : waterSurface(x, z);
    }

    @Override
    public void set(int x, int y, int z, NativeBlockState state) {
        changed.put(position(x, y, z), state);
    }

    @Override
    public NativeBlockState get(int x, int y, int z) {
        NativeBlockState state = changed.get(position(x, y, z));
        return state == null ? natural(x, y, z) : state;
    }

    private NativeBlockState natural(int x, int y, int z) {
        int ground = ground(x, z);
        if (y > ground) {
            return isWater(x, z) && y <= waterSurface(x, z) ? water : B.getAirState();
        }
        boolean shore = shape == Shape.RIVER && ground <= RIVER_LEVEL;
        return pick(y < ground - 3 ? stone : shore ? sand : y == ground ? grass : dirt, x, y, z);
    }

    private static long position(int x, int y, int z) {
        return (long) (x & 0x3FFFFFF) << 38 | (long) (z & 0x3FFFFFF) << 12 | y & 0xFFF;
    }

    static int x(long position) {
        return (int) (position >> 38);
    }

    static int y(long position) {
        return (int) (position << 52 >> 52);
    }

    static int z(long position) {
        return (int) (position << 26 >> 38);
    }

    @Override
    public boolean isPreventingDecay() {
        return true;
    }

    @Override
    public boolean isCarved(int x, int y, int z) {
        return false;
    }

    @Override
    public boolean isSolid(int x, int y, int z) {
        return get(x, y, z).isSolid();
    }

    @Override
    public boolean isUnderwater(int x, int z) {
        return isWater(x, z);
    }

    @Override
    public int getFluidHeight() {
        return RIVER_LEVEL;
    }

    @Override
    public int getFluidHeight(int x, int z) {
        return RIVER_LEVEL;
    }

    @Override
    public boolean isDebugSmartBore() {
        return false;
    }

    @Override
    public void setTile(int x, int y, int z, TileData tile) {
    }

    @Override
    public <T> void setData(int x, int y, int z, T data) {
    }

    @Override
    public <T> T getData(int x, int y, int z, Class<T> type) {
        return null;
    }

    @Override
    public Engine getEngine() {
        return null;
    }
}
