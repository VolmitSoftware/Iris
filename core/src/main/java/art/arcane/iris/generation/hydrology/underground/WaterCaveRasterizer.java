package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.mantle.MantleWriter;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.matter.slices.UpdateMatter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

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
    /** Water falling into lower water. */
    static final byte FALL = 4;
    private static final int CHUNK = 16;
    private static final byte UNGUARDED = 0;
    private static final byte SHARED = Byte.MAX_VALUE;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /** Finds the cells that a cave has to leave as they are. */
    @FunctionalInterface
    public interface Exclusion {
        Exclusion NOWHERE = cave -> (x, y, z) -> false;

        Blocked of(WaterCave cave);
    }

    @FunctionalInterface
    public interface Blocked {
        boolean at(int x, int y, int z);
    }

    /** The block of water that falls in a column. */
    @FunctionalInterface
    public interface FallingWater {
        NativeBlockState at(String fluid, int x, int z);
    }

    public void write(List<WaterCave> caves, int chunkX, int chunkZ, MantleWriter writer, Exclusion exclusion, FallingWater falling) {
        Cells cells = cells(caves, chunkX, chunkZ, exclusion);
        if (cells == null) {
            return;
        }
        HydrologyCaveCell[] wet = new HydrologyCaveCell[caves.size()];
        HydrologyCaveCell[] dry = new HydrologyCaveCell[caves.size()];
        HydrologyCaveCell[] guard = new HydrologyCaveCell[caves.size()];
        for (int index = 0; index < wet.length; index++) {
            WaterCave cave = cells.caves().get(index);
            wet[index] = new HydrologyCaveCell(HydrologyCaveAction.WET_SOURCE, cave.fluid()).in(cave.biome());
            dry[index] = new HydrologyCaveCell(HydrologyCaveAction.DRY_AIR, cave.fluid()).in(cave.biome());
            guard[index] = new HydrologyCaveCell(HydrologyCaveAction.SEAL_GUARD, cave.fluid());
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
                            case GUARD -> CaveCells.put(writer, x, y, z, guard[owner]);
                            case FALL -> {
                                // The writer takes no block over a cave cell, so the water goes first.
                                writer.setData(x, y, z, falling.at(cells.caves().get(owner).fluid(), x, z));
                                writer.setData(x, y, z, dry[owner]);
                                writer.setData(x, y, z, UpdateMatter.ON);
                            }
                            default -> {
                            }
                        }
                    }
                }
            }
        });
    }

    /** The blocks of a chunk that its water caves and their walls take up. */
    public static Blocked taken(List<WaterCave> caves, int chunkX, int chunkZ, Exclusion exclusion) {
        Cells cells = cells(caves, chunkX, chunkZ, exclusion);
        return cells == null ? (x, y, z) -> false : (x, y, z) -> cells.at(x & 15, y, z & 15) != NONE;
    }

    static Cells cells(List<WaterCave> caves, int chunkX, int chunkZ, Exclusion exclusion) {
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
        boolean any = false;
        for (int index = 0; index < shapes.length; index++) {
            if (shapes[index] != null) {
                opened[index] = open(shapes[index], grid, exclusion.of(shapes[index].cave()));
                any |= opened[index].any();
            }
        }
        return any ? new Settling(grid, opened, ordered).cells() : null;
    }

    private static Opened open(WaterCaveShape shape, Grid grid, Blocked blocked) {
        boolean[] passage = new boolean[grid.size()];
        boolean[] tunnel = new boolean[grid.size()];
        int[] heads = new int[grid.span() * grid.span()];
        Arrays.fill(heads, WaterCaveShape.NO_WATER);
        int[][] ranges = new int[grid.span() * grid.span()][];
        for (int gz = 0; gz < grid.span(); gz++) {
            for (int gx = 0; gx < grid.span(); gx++) {
                int column = gz * grid.span() + gx;
                ranges[column] = shape.range(grid.originX() + gx, grid.originZ() + gz);
                if (ranges[column] != null) {
                    heads[column] = shape.head(grid.originX() + gx, grid.originZ() + gz);
                }
            }
        }
        boolean any = false;
        for (int gz = 0; gz < grid.span(); gz++) {
            for (int gx = 0; gx < grid.span(); gx++) {
                int x = grid.originX() + gx;
                int z = grid.originZ() + gz;
                boolean own = grid.own(gx, gz);
                int[] range = ranges[gz * grid.span() + gx];
                if (range != null) {
                    int top = Math.min(grid.maxY(), own ? range[1] : highestBeside(heads, grid, gx, gz));
                    for (int y = Math.max(grid.minY(), range[0]); y <= top; y++) {
                        if (shape.inside(x, y, z) && !blocked.at(x, y, z)) {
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
        return new Opened(passage, tunnel, heads, any);
    }

    /** The highest water in the column or right beside it, up to which it may matter to its neighbours whether the column is open. */
    private static int highestBeside(int[] heads, Grid grid, int gx, int gz) {
        int highest = heads[gz * grid.span() + gx];
        for (int[] side : SIDES) {
            if (gx + side[0] >= 0 && gx + side[0] < grid.span() && gz + side[1] >= 0 && gz + side[1] < grid.span()) {
                highest = Math.max(highest, heads[(gz + side[1]) * grid.span() + gx + side[0]]);
            }
        }
        return highest;
    }

    /** What one cave opens in the grid, before it meets the others. */
    private record Opened(boolean[] passage, boolean[] tunnel, int[] heads, boolean any) {
        boolean water(Grid grid, int gx, int y, int gz) {
            return y <= heads[gz * grid.span() + gx] && passage[grid.index(gx, y, gz)];
        }

        /**
         * Whether rock stays here to carry the lip of a fall. Only the top block of water runs over it, because the game would turn deeper
         * falling water still wherever two still blocks touch it.
         */
        boolean carriesLip(Grid grid, int gx, int y, int gz) {
            if (y >= heads[gz * grid.span() + gx]) {
                return false;
            }
            for (int[] side : SIDES) {
                int sideX = gx + side[0];
                int sideZ = gz + side[1];
                if (grid.holds(sideX, y, sideZ) && y > heads[sideZ * grid.span() + sideX] && passage[grid.index(sideX, y, sideZ)]) {
                    return true;
                }
            }
            return false;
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
                    owners[cell] = guards[cell] == SHARED ? 0 : (byte) (guards[cell] - 1);
                }
            }
            for (int cave = 0; cave < opened.length; cave++) {
                if (opened[cave] != null) {
                    dropWater(cave);
                }
            }
            return new Cells(grid.minY(), grid.maxY(), caves, slice(kinds), slice(owners));
        }

        private void placeWater(int cave) {
            Opened own = opened[cave];
            for (int gz = 0; gz < grid.span(); gz++) {
                for (int gx = 0; gx < grid.span(); gx++) {
                    int head = Math.min(grid.maxY(), own.heads()[gz * grid.span() + gx]);
                    for (int y = grid.minY(); y <= head; y++) {
                        if (own.passage()[grid.index(gx, y, gz)] && !own.carriesLip(grid, gx, y, gz) && !besideEarlierWater(cave, gx, y, gz)) {
                            int cell = grid.index(gx, y, gz);
                            kinds[cell] = WET;
                            owners[cell] = (byte) cave;
                            guardAround(cave, gx, y, gz, head);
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

        private void guardAround(int cave, int gx, int y, int gz, int head) {
            byte mark = (byte) (cave + 1);
            int top = Math.min(head, y + SHELL);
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
                    int head = own.heads()[gz * grid.span() + gx];
                    for (int y = grid.minY(); y <= grid.maxY(); y++) {
                        int cell = grid.index(gx, y, gz);
                        if (kinds[cell] != NONE) {
                            continue;
                        }
                        boolean air = y > head && own.passage()[cell] && (guards[cell] == UNGUARDED || guards[cell] == mark);
                        if (air || own.tunnel()[cell] && guards[cell] == UNGUARDED) {
                            kinds[cell] = DRY;
                            owners[cell] = (byte) cave;
                        }
                    }
                }
            }
        }

        /** Turns the air beside higher water into water that falls until it lands. */
        private void dropWater(int cave) {
            Opened own = opened[cave];
            for (int gz = grid.margin(); gz < grid.margin() + CHUNK; gz++) {
                for (int gx = grid.margin(); gx < grid.margin() + CHUNK; gx++) {
                    int head = own.heads()[gz * grid.span() + gx];
                    int highest = head;
                    for (int[] side : SIDES) {
                        highest = Math.max(highest, own.heads()[(gz + side[1]) * grid.span() + gx + side[0]]);
                    }
                    boolean falls = false;
                    for (int y = Math.min(highest, grid.maxY()); y > head && y >= grid.minY(); y--) {
                        int cell = grid.index(gx, y, gz);
                        falls = kinds[cell] == DRY && owners[cell] == cave && (falls || waterBeside(cave, gx, y, gz) > 0);
                        if (falls) {
                            kinds[cell] = FALL;
                        }
                    }
                    closeCorners(cave, gx, gz, head, Math.min(highest, grid.maxY()));
                }
            }
        }

        /** Water that lands between two still blocks right away would turn still itself, so rock takes its place. */
        private void closeCorners(int cave, int gx, int gz, int head, int highest) {
            for (int y = Math.max(head + 1, grid.minY()); y <= highest; y++) {
                boolean lands = y == grid.minY() || kinds[grid.index(gx, y - 1, gz)] != FALL;
                if (kinds[grid.index(gx, y, gz)] == FALL && lands && waterBeside(cave, gx, y, gz) > 1) {
                    kinds[grid.index(gx, y, gz)] = GUARD;
                }
            }
        }

        private int waterBeside(int cave, int gx, int y, int gz) {
            int count = 0;
            for (int[] side : SIDES) {
                int beside = grid.index(gx + side[0], y, gz + side[1]);
                count += kinds[beside] == WET && owners[beside] == cave ? 1 : 0;
            }
            return count;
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

        /** Index in {@link #caves} of the cave a cell belongs to. */
        int owner(int lx, int y, int lz) {
            return y < minY || y > maxY ? 0 : owners[((y - minY) * CHUNK + lz) * CHUNK + lx];
        }
    }
}
