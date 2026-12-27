package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.mantle.MantleWriter;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Writes the water caves of one chunk. Water is walled by rock on every side it does not share with more water, and where caves meet
 * each other the water keeps its wall and the dry side gives way.
 */
public final class WaterCaveRasterizer {
    public static final int SHELL = 2;
    /** Ring of columns read around the chunk where two caves may meet, so each side knows the other's water. */
    public static final int MEETING = 2 * SHELL;
    static final byte NONE = 0;
    static final byte WET = 1;
    static final byte DRY = 2;
    static final byte GUARD = 3;
    private static final int CHUNK = 16;
    private static final byte UNGUARDED = 0;
    private static final byte SHARED = Byte.MAX_VALUE;

    /** The cells that caves have to leave as they are. */
    @FunctionalInterface
    public interface Blocked {
        Blocked NOWHERE = (x, y, z) -> false;

        boolean at(int x, int y, int z);
    }

    /** @param blocked asked for only where a cave reaches the chunk, because working it out reads the water of the chunks around */
    public void write(List<WaterCave> caves, int chunkX, int chunkZ, MantleWriter writer, Supplier<Blocked> blocked) {
        Cells cells = cells(caves, chunkX, chunkZ, blocked);
        if (cells == null) {
            return;
        }
        HydrologyCaveCell[] wet = new HydrologyCaveCell[caves.size()];
        HydrologyCaveCell[] dry = new HydrologyCaveCell[caves.size()];
        HydrologyCaveCell guard = new HydrologyCaveCell(HydrologyCaveAction.SEAL_GUARD, HydrologyCaveCell.SEA_FLUID);
        for (int index = 0; index < wet.length; index++) {
            WaterCave cave = cells.caves().get(index);
            wet[index] = new HydrologyCaveCell(HydrologyCaveAction.WET_SOURCE, HydrologyCaveCell.SEA_FLUID).in(cave.biome());
            dry[index] = new HydrologyCaveCell(HydrologyCaveAction.DRY_AIR, HydrologyCaveCell.SEA_FLUID).in(cave.biome());
        }
        writer.withChunkFence(chunkX, chunkZ, () -> {
            for (int y = cells.minY(); y <= cells.maxY(); y++) {
                for (int lz = 0; lz < CHUNK; lz++) {
                    for (int lx = 0; lx < CHUNK; lx++) {
                        int x = (chunkX << 4) + lx;
                        int z = (chunkZ << 4) + lz;
                        int owner = cells.owner(lx, y, lz);
                        switch (cells.at(lx, y, lz)) {
                            case WET -> {
                                writer.setData(x, y, z, wet[owner]);
                                writer.clearData(x, y, z, NativeBlockState.class);
                            }
                            case DRY -> writer.setData(x, y, z, dry[owner]);
                            case GUARD -> CaveCells.put(writer, x, y, z, guard);
                            default -> {
                            }
                        }
                    }
                }
            }
        });
    }

    /** The blocks of a chunk that its water caves and their walls take up. */
    public static Blocked taken(List<WaterCave> caves, int chunkX, int chunkZ, Supplier<Blocked> blocked) {
        Cells cells = cells(caves, chunkX, chunkZ, blocked);
        return cells == null ? Blocked.NOWHERE : (x, y, z) -> cells.at(x & 15, y, z & 15) != NONE;
    }

    static Cells cells(List<WaterCave> caves, int chunkX, int chunkZ, Supplier<Blocked> blocked) {
        List<WaterCave> ordered = new ArrayList<>(caves);
        ordered.sort((first, second) -> Long.compare(first.id(), second.id()));
        int margin = ordered.size() > 1 ? MEETING : SHELL;
        int span = CHUNK + 2 * margin;
        int originX = (chunkX << 4) - margin;
        int originZ = (chunkZ << 4) - margin;
        WaterCaveShape[] shapes = new WaterCaveShape[ordered.size()];
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (int index = 0; index < shapes.length; index++) {
            WaterCave cave = ordered.get(index);
            if (!cave.touches(originX, originZ, originX + span - 1, originZ + span - 1)) {
                continue;
            }
            WaterCaveShape shape = new WaterCaveShape(cave).scoped(originX, originZ, originX + span - 1, originZ + span - 1);
            if (!shape.empty()) {
                shapes[index] = shape;
                minY = Math.min(minY, shape.minY() - SHELL);
                maxY = Math.max(maxY, shape.maxY());
            }
        }
        if (minY > maxY) {
            return null;
        }
        Grid grid = new Grid(originX, originZ, span, margin, Math.max(1, minY), maxY);
        Opened[] opened = new Opened[shapes.length];
        Blocked closed = blocked.get();
        boolean any = false;
        for (int index = 0; index < shapes.length; index++) {
            if (shapes[index] != null) {
                opened[index] = open(shapes[index], grid, closed);
                any |= opened[index].any();
            }
        }
        return any ? new Settling(grid, opened, ordered).cells() : null;
    }

    private static Opened open(WaterCaveShape shape, Grid grid, Blocked blocked) {
        boolean[] passage = new boolean[grid.size()];
        boolean[] tunnel = new boolean[grid.size()];
        int level = shape.cave().level();
        boolean any = false;
        for (int gz = 0; gz < grid.span(); gz++) {
            for (int gx = 0; gx < grid.span(); gx++) {
                int x = grid.originX() + gx;
                int z = grid.originZ() + gz;
                boolean own = grid.own(gx, gz);
                int[] range = shape.range(x, z);
                if (range != null) {
                    int top = Math.min(grid.maxY(), own ? range[1] : level);
                    WaterCaveShape.Column column = shape.column(x, z);
                    for (int y = Math.max(grid.minY(), range[0]); y <= top; y++) {
                        if (column.inside(y) && !blocked.at(x, y, z)) {
                            passage[grid.index(gx, y, gz)] = true;
                            any = true;
                        }
                    }
                }
                int[] way = own ? shape.tunnelRange(x, z) : null;
                if (way != null) {
                    for (int y = Math.max(grid.minY(), way[0]); y <= Math.min(grid.maxY(), way[1]); y++) {
                        if (shape.inTunnel(x, y, z) && !blocked.at(x, y, z)) {
                            tunnel[grid.index(gx, y, gz)] = true;
                            any = true;
                        }
                    }
                }
            }
        }
        return new Opened(passage, tunnel, level, any);
    }

    /** What one cave opens in the grid, before it meets the others. */
    private record Opened(boolean[] passage, boolean[] tunnel, int level, boolean any) {
        boolean water(Grid grid, int gx, int y, int gz) {
            return y <= level && passage[grid.index(gx, y, gz)];
        }
    }

    private record Grid(int originX, int originZ, int span, int margin, int minY, int maxY) {
        int size() {
            return span * span * (maxY - minY + 1);
        }

        int index(int gx, int y, int gz) {
            return (y - minY) * span * span + gz * span + gx;
        }

        boolean holds(int gx, int y, int gz) {
            return gx >= 0 && gx < span && gz >= 0 && gz < span && y >= minY && y <= maxY;
        }

        boolean own(int gx, int gz) {
            return gx >= margin && gx < margin + CHUNK && gz >= margin && gz < margin + CHUNK;
        }
    }

    private static final class Settling {
        private final Grid grid;
        private final Opened[] opened;
        private final List<WaterCave> caves;
        private final byte[] kinds;
        private final byte[] owners;
        private final byte[] guards;

        private Settling(Grid grid, Opened[] opened, List<WaterCave> caves) {
            this.grid = grid;
            this.opened = opened;
            this.caves = caves;
            this.kinds = new byte[grid.size()];
            this.owners = new byte[grid.size()];
            this.guards = new byte[grid.size()];
        }

        private Cells cells() {
            for (int cave = 0; cave < opened.length; cave++) {
                if (opened[cave] != null) {
                    placeWater(cave);
                }
            }
            for (int cave = 0; cave < opened.length; cave++) {
                if (opened[cave] != null) {
                    placeAir(cave);
                }
            }
            for (int cell = 0; cell < kinds.length; cell++) {
                if (kinds[cell] == NONE && guards[cell] != UNGUARDED) {
                    kinds[cell] = GUARD;
                }
            }
            return new Cells(grid.minY(), grid.maxY(), caves, slice(kinds), slice(owners));
        }

        private void placeWater(int cave) {
            Opened own = opened[cave];
            int level = Math.min(grid.maxY(), own.level());
            for (int gz = 0; gz < grid.span(); gz++) {
                for (int gx = 0; gx < grid.span(); gx++) {
                    for (int y = grid.minY(); y <= level; y++) {
                        if (own.passage()[grid.index(gx, y, gz)] && !besideEarlierWater(cave, gx, y, gz)) {
                            int cell = grid.index(gx, y, gz);
                            kinds[cell] = WET;
                            owners[cell] = (byte) cave;
                            guardAround(cave, gx, y, gz, level);
                        }
                    }
                }
            }
        }

        private boolean besideEarlierWater(int cave, int gx, int y, int gz) {
            for (int earlier = 0; earlier < cave; earlier++) {
                if (opened[earlier] == null) {
                    continue;
                }
                for (int dy = -SHELL; dy <= SHELL; dy++) {
                    for (int dz = -SHELL; dz <= SHELL; dz++) {
                        for (int dx = -SHELL; dx <= SHELL; dx++) {
                            if (grid.holds(gx + dx, y + dy, gz + dz) && opened[earlier].water(grid, gx + dx, y + dy, gz + dz)) {
                                return true;
                            }
                        }
                    }
                }
            }
            return false;
        }

        private void guardAround(int cave, int gx, int y, int gz, int level) {
            byte mark = (byte) (cave + 1);
            int top = Math.min(level, y + SHELL);
            for (int at = Math.max(grid.minY(), y - SHELL); at <= top; at++) {
                for (int dz = Math.max(0, gz - SHELL); dz <= Math.min(grid.span() - 1, gz + SHELL); dz++) {
                    for (int dx = Math.max(0, gx - SHELL); dx <= Math.min(grid.span() - 1, gx + SHELL); dx++) {
                        int cell = grid.index(dx, at, dz);
                        guards[cell] = guards[cell] == UNGUARDED || guards[cell] == mark ? mark : SHARED;
                    }
                }
            }
        }

        private void placeAir(int cave) {
            Opened own = opened[cave];
            byte mark = (byte) (cave + 1);
            for (int gz = grid.margin(); gz < grid.margin() + CHUNK; gz++) {
                for (int gx = grid.margin(); gx < grid.margin() + CHUNK; gx++) {
                    for (int y = grid.minY(); y <= grid.maxY(); y++) {
                        int cell = grid.index(gx, y, gz);
                        if (kinds[cell] != NONE) {
                            continue;
                        }
                        boolean air = y > own.level() && own.passage()[cell] && (guards[cell] == UNGUARDED || guards[cell] == mark);
                        if (air || own.tunnel()[cell] && guards[cell] == UNGUARDED) {
                            kinds[cell] = DRY;
                            owners[cell] = (byte) cave;
                        }
                    }
                }
            }
        }

        private byte[] slice(byte[] values) {
            byte[] own = new byte[CHUNK * CHUNK * (grid.maxY() - grid.minY() + 1)];
            for (int y = grid.minY(); y <= grid.maxY(); y++) {
                for (int lz = 0; lz < CHUNK; lz++) {
                    System.arraycopy(values, grid.index(grid.margin(), y, lz + grid.margin()), own, ((y - grid.minY()) * CHUNK + lz) * CHUNK, CHUNK);
                }
            }
            return own;
        }
    }

    record Cells(int minY, int maxY, List<WaterCave> caves, byte[] kinds, byte[] owners) {
        byte at(int lx, int y, int lz) {
            return y < minY || y > maxY ? NONE : kinds[((y - minY) * CHUNK + lz) * CHUNK + lx];
        }

        /** Index in {@link #caves} of the cave that opens a cell. */
        int owner(int lx, int y, int lz) {
            return y < minY || y > maxY ? 0 : owners[((y - minY) * CHUNK + lz) * CHUNK + lx];
        }
    }
}
