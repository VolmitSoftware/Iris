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

package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.layout.GroundColumn.Kind;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSortedSet;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A plan being drawn up. It keeps everything inside the reach, objects off each other and shaped ground from sinking
 * below the water beside it, slopes edges into the land, and measures the finished plan.
 */
public final class LayoutDraft {
    /** How far {@link #soften} usually works around shaped ground, in blocks. */
    public static final int SOFTEN_REACH = 8;
    /** How much height a slope of that many columns makes up for while the land runs away from it. */
    static final int SOFTEN_RISE = 12;
    private static final int GENTLE_SOFTEN = 3;
    /** One in so many columns may lie in a pit or on a rock that does not count. */
    private static final int FEW = 20;
    private static final int PATH_SMOOTHING = 3;
    private static final int DECK_CLEARANCE = 3;
    private static final int WALLED_STEP = 2;
    static final int[][] BESIDE = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    private final LayoutTerrain terrain;
    private final PieceCatalog catalog;
    private final LayoutBounds reach;
    private final GroundWorks ground = new GroundWorks();
    private final List<PlannedPiece> pieces = new ArrayList<>();
    private final List<LayoutPlan.Walk> walks = new ArrayList<>();
    private final LongOpenHashSet occupied = new LongOpenHashSet();
    private final LongOpenHashSet ways = new LongOpenHashSet();
    /** How high the fluid stands in the columns of a moat. */
    private final Long2IntOpenHashMap moat = new Long2IntOpenHashMap();
    private IrisPosition known;
    private IrisPosition goal;
    private SiteDrawing drawing;
    private int minY = Integer.MAX_VALUE;
    private int maxY = Integer.MIN_VALUE;

    public LayoutDraft(LayoutContext context) {
        this.terrain = context.terrain();
        this.catalog = context.pieces();
        this.reach = context.reach();
        this.moat.defaultReturnValue(Integer.MIN_VALUE);
        this.known = new IrisPosition(context.x(), context.y(), context.z());
    }

    /** The column's ground as planned so far: shaped, or the natural one. */
    public int ground(int x, int z) {
        GroundColumn column = ground.at(x, z);
        return column == null ? terrain.ground(x, z) : column.y();
    }

    /** What is planned for the column's ground; null when it is left alone. */
    public GroundColumn column(int x, int z) {
        return ground.at(x, z);
    }

    /** Whether an object covers the column. */
    public boolean isOccupied(int x, int z) {
        return occupied.contains(GroundWorks.key(x, z));
    }

    /** Whether a path runs over the column. */
    public boolean isWay(int x, int z) {
        return ways.contains(GroundWorks.key(x, z));
    }

    public boolean isShaped(int x, int z) {
        return ground.at(x, z) != null;
    }

    /** Whether something is raised on the column that nobody steps over or walks under. */
    boolean isBarred(int x, int z) {
        int head = ground(x, z) + 2;
        return ground.raised(x, z).stream().anyMatch(run -> run.covers(head));
    }

    /** Whether the columns are in reach and every object keeps {@code gap} free blocks to them. */
    public boolean isFree(LayoutBounds columns, int gap) {
        if (!reach.contains(columns)) {
            return false;
        }
        for (PlannedPiece piece : pieces) {
            if (piece.plot().intersects(columns, gap)) {
                return false;
            }
        }
        return true;
    }

    public boolean isDry(LayoutBounds columns) {
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                if (terrain.isWater(x, z)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** The difference between the lowest and the highest ground of the columns, as planned so far. */
    public int rise(LayoutBounds columns) {
        int[] heights = heights(columns);
        return heights[heights.length - 1] - heights[0];
    }

    /** The height that levels the columns with the least digging, and lies above any water in or beside them. */
    public int level(LayoutBounds columns) {
        int[] heights = heights(columns);
        int level = heights[heights.length / 2];
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                level = Math.max(level, waterBeside(x, z));
            }
        }
        return level;
    }

    /** The same for columns that are not a rectangle, moved where slopes make up for the lowest and the highest of them. */
    int level(LongSortedSet columns) {
        int[] heights = new int[columns.size()];
        int highestWater = Integer.MIN_VALUE;
        int index = 0;
        for (LongIterator each = columns.iterator(); each.hasNext(); index++) {
            long column = each.nextLong();
            heights[index] = ground(GroundWorks.x(column), GroundWorks.z(column));
            highestWater = Math.max(highestWater, waterBeside(GroundWorks.x(column), GroundWorks.z(column)));
        }
        Arrays.sort(heights);
        int low = heights[heights.length / FEW];
        int high = heights[heights.length - 1 - heights.length / FEW];
        int reach = Math.max(SOFTEN_RISE, Math.ceilDiv(high - low, 2));
        return Math.max(Math.clamp(heights[heights.length / 2], high - reach, low + reach), highestWater);
    }

    private int[] heights(LayoutBounds columns) {
        int[] heights = new int[columns.width() * columns.depth()];
        int index = 0;
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                heights[index++] = ground(x, z);
            }
        }
        Arrays.sort(heights);
        return heights;
    }

    /** Shapes one column, replacing what was planned for it. A column out of reach is left alone. */
    public void shape(int x, int z, GroundColumn column) {
        if (!reach.contains(x, z)) {
            return;
        }
        int lowest = column.kind() == Kind.DECK && terrain.isWater(x, z) ? terrain.waterSurface(x, z) + 1 : waterBeside(x, z);
        int y = Math.clamp(Math.max(column.y(), lowest), terrain.minY(), terrain.maxY());
        ground.set(x, z, new GroundColumn(y, column.kind(), column.surface(), column.headroom(), column.fence()));
    }

    /** Levels the columns at one height. */
    public void pad(LayoutBounds columns, int y, GroundSurface surface, int headroom) {
        GroundColumn column = new GroundColumn(y, Kind.GROUND, surface, headroom);
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                shape(x, z, column);
            }
        }
    }

    /** Which columns something is meant for. */
    interface Columns {
        boolean contains(int x, int z);
    }

    /** Asks for the column to be free of trees and other objects of the land up to a height, and leaves its ground alone. */
    void clear(int x, int z, int highest) {
        clear(x, z, highest, terrain.minY(), terrain.maxY());
    }

    /** The same for a column whose ground has to stay between two heights. */
    void clear(int x, int z, int highest, int lowestGround, int highestGround) {
        GroundColumn planned = ground.at(x, z);
        if (planned == null && terrain.isWater(x, z)) {
            return;
        }
        GroundColumn column = planned == null ? new GroundColumn(terrain.ground(x, z), Kind.GROUND, GroundSurface.NATURAL, 0) : planned;
        int y = Math.clamp(column.y(), lowestGround, highestGround);
        shape(x, z, new GroundColumn(y, column.kind(), column.surface(), Math.max(column.headroom(), highest - y), column.fence()));
    }

    /** The same for the paths among {@code which}, and for as many columns as {@code beside} to either side of them. */
    void clearWays(Columns which, int beside, int headroom) {
        for (long way : ways.toLongArray()) {
            int wayX = GroundWorks.x(way);
            int wayZ = GroundWorks.z(way);
            if (!which.contains(wayX, wayZ)) {
                continue;
            }
            for (int x = wayX - beside; x <= wayX + beside; x++) {
                for (int z = wayZ - beside; z <= wayZ + beside; z++) {
                    clear(x, z, ground(x, z) + headroom);
                }
            }
        }
    }

    /** Makes the column part of a path at the height it has; a null {@code surface} leaves what is on it. */
    public void pave(int x, int z, GroundSurface surface) {
        ways.add(GroundWorks.key(x, z));
        GroundColumn column = ground.at(x, z);
        if (surface != null) {
            shape(x, z, column == null ? new GroundColumn(terrain.ground(x, z), Kind.GROUND, surface, 0) : column.withSurface(surface));
        }
    }

    /** Stands blocks on the column. Shape its ground too, or the biome's plants grow into them. */
    public void raise(int x, int z, GroundRun run) {
        if (reach.contains(x, z)) {
            ground.raise(x, z, run);
        }
    }

    /** Fills a dug column. The ground beside it no longer sinks below the fluid. */
    void flood(int x, int z, GroundRun fluid) {
        raise(x, z, fluid);
        moat.put(GroundWorks.key(x, z), fluid.to());
    }

    /** Puts a fence on the column, on whatever ground is planned there. */
    public void fence(int x, int z, GroundFence fence) {
        GroundColumn column = ground.at(x, z);
        shape(x, z, (column == null ? new GroundColumn(terrain.ground(x, z), Kind.GROUND, GroundSurface.BARE, fence.height()) : column).withFence(fence));
    }

    /**
     * Places an object. The ground under it is the caller's to level, with {@link #pad} on the piece's plot.
     *
     * @param y the object's first layer above the ground
     */
    public PlannedPiece place(String key, PieceSize size, int x, int y, int z, BlockFace front, ProceduralInputs inputs, long seed) {
        LayoutBounds plot = size.footprint(x, z, front);
        PlannedPiece piece = new PlannedPiece(key, x, y, z, front, inputs, seed, plot);
        pieces.add(piece);
        minY = Math.min(minY, y - size.below());
        maxY = Math.max(maxY, y + size.height() - 1);
        for (int blockX = plot.minX(); blockX <= plot.maxX(); blockX++) {
            for (int blockZ = plot.minZ(); blockZ <= plot.maxZ(); blockZ++) {
                occupied.add(GroundWorks.key(blockX, blockZ));
            }
        }
        return piece;
    }

    /**
     * Places an object whose columns go up and down with the ground, as it is planned by now, and keeps the land clear of
     * trees there. Over water it lies on a deck.
     */
    PlannedPiece drape(PieceDraw.Option option, int x, int z, BlockFace front, ProceduralInputs inputs, long seed) {
        PieceSize size = option.size();
        LayoutBounds plot = size.footprint(x, z, front);
        int sink = option.entry().getSink();
        for (int blockX = plot.minX(); blockX <= plot.maxX(); blockX++) {
            for (int blockZ = plot.minZ(); blockZ <= plot.maxZ(); blockZ++) {
                boolean bridges = ground.at(blockX, blockZ) == null && terrain.isWater(blockX, blockZ);
                shape(blockX, blockZ, new GroundColumn(ground(blockX, blockZ), bridges ? Kind.DECK : Kind.GROUND, GroundSurface.BARE, size.height() - sink));
                minY = Math.min(minY, ground(blockX, blockZ) + 1 - sink);
                maxY = Math.max(maxY, ground(blockX, blockZ) - sink + size.height());
                occupied.add(GroundWorks.key(blockX, blockZ));
            }
        }
        int level = ground(x, z);
        PlannedPiece piece = new PlannedPiece(option.key(), x, level + 1 - sink, z, front, inputs, seed, plot, level);
        pieces.add(piece);
        return piece;
    }

    /**
     * Places what the layout builds itself, over the pieces placed so far and under those placed later.
     *
     * @param plot the columns it stays in
     */
    public void draw(SiteDrawing drawn, LayoutBounds plot, int x, int y, int z, int lowest, int highest, ProceduralInputs inputs, long seed) {
        if (drawing != null) {
            throw new IllegalStateException("The plan already has a drawing");
        }
        drawing = drawn;
        pieces.add(new PlannedPiece(SiteDrawing.KEY_PREFIX + "site", x, y, z, BlockFace.SOUTH, inputs, seed, plot));
        minY = Math.min(minY, lowest);
        maxY = Math.max(maxY, highest);
    }

    /**
     * Lays a path that follows the land one step at a time and crosses water on a deck. Columns under objects are skipped, and
     * it is level with the ground of an object right before it.
     *
     * @param width in blocks
     * @param deck  what it is made of where it bridges water or a drop
     */
    public void path(int fromX, int fromZ, int toX, int toZ, int width, GroundSurface surface, GroundSurface deck, int headroom) {
        int steps = Math.max(1, Math.max(Math.abs(toX - fromX), Math.abs(toZ - fromZ)));
        int[] heights = pathHeights(fromX, fromZ, toX, toZ, steps);
        double lengthSquared = Math.max(1D, Math.pow(toX - fromX, 2) + Math.pow(toZ - fromZ, 2));
        double half = width / 2D;
        int margin = (int) Math.ceil(half);
        for (int x = Math.min(fromX, toX) - margin; x <= Math.max(fromX, toX) + margin; x++) {
            for (int z = Math.min(fromZ, toZ) - margin; z <= Math.max(fromZ, toZ) + margin; z++) {
                double along = Math.clamp(((double) (x - fromX) * (toX - fromX) + (double) (z - fromZ) * (toZ - fromZ)) / lengthSquared, 0, 1);
                double distance = Math.hypot(x - (fromX + along * (toX - fromX)), z - (fromZ + along * (toZ - fromZ)));
                if (distance >= half || !reach.contains(x, z) || occupied.contains(GroundWorks.key(x, z))) {
                    continue;
                }
                int y = heights[(int) Math.round(along * steps)];
                boolean bridges = isGap(x, z, y);
                shape(x, z, new GroundColumn(y, bridges ? Kind.DECK : Kind.GROUND, bridges ? deck : surface, headroom));
                ways.add(GroundWorks.key(x, z));
            }
        }
    }

    /** Whether a way at height {@code y} bridges the column: water or a drop that nothing planned so far fills. */
    boolean isGap(int x, int z, int y) {
        GroundColumn column = ground.at(x, z);
        return column != null && column.kind() == Kind.GROUND ? y - column.y() > DECK_CLEARANCE
                : terrain.isWater(x, z) || y - terrain.ground(x, z) > DECK_CLEARANCE;
    }

    boolean isDeck(int x, int z) {
        GroundColumn column = ground.at(x, z);
        return column != null && column.kind() == Kind.DECK;
    }

    /**
     * Lays a path from the front of a piece to a position. The row before its front is kept at its height, and once the
     * piece is baked the path goes on along it and up to the piece's entrance, wherever that is.
     */
    public void approach(PlannedPiece piece, int toX, int toZ, int width, GroundSurface surface, GroundSurface deck, int headroom) {
        int level = ground(piece.x(), piece.z());
        int side = (piece.front().stepX() == 0 ? piece.plot().width() : piece.plot().depth()) / 2;
        for (int sideways = -side; sideways <= side; sideways++) {
            int x = piece.columnX(1, sideways);
            int z = piece.columnZ(1, sideways);
            if (!isShaped(x, z) && !terrain.isWater(x, z) && !occupied.contains(GroundWorks.key(x, z))) {
                shape(x, z, new GroundColumn(level, Kind.GROUND, GroundSurface.NATURAL, headroom));
            }
        }
        path(piece.columnX(1, 0), piece.columnZ(1, 0), toX, toZ, width, surface, deck, headroom);
        walk(piece, width, surface);
    }

    /** Leads the way to a piece on to its entrance, wherever the baked object has it, along the level row before its front. */
    public void walk(PlannedPiece piece, int width, GroundSurface surface) {
        PieceDoor door = PieceDoor.front(catalog.doors(piece.key()), ground(piece.x(), piece.z()) + 1 - piece.y());
        walks.add(new LayoutPlan.Walk(piece, surface, width, door == null ? null : door.turned(piece.front())));
    }

    /** Paves every column of the paths that lies one block over the next one of them. */
    public void climb(GroundSurface steps) {
        for (long key : ways.toLongArray()) {
            int x = GroundWorks.x(key);
            int z = GroundWorks.z(key);
            GroundColumn column = ground.at(x, z);
            for (int side = 0; side < 4 && column.kind() == Kind.GROUND; side++) {
                int besideX = x + BESIDE[side][0];
                int besideZ = z + BESIDE[side][1];
                if (ways.contains(GroundWorks.key(besideX, besideZ)) && ground(besideX, besideZ) == column.y() - 1) {
                    shape(x, z, column.withSurface(steps));
                    break;
                }
            }
        }
    }

    private int[] pathHeights(int fromX, int fromZ, int toX, int toZ, int steps) {
        int[] land = new int[steps + 1];
        int[] lowest = new int[steps + 1];
        int[] highest = new int[steps + 1];
        Arrays.fill(lowest, Integer.MIN_VALUE);
        Arrays.fill(highest, Integer.MAX_VALUE);
        for (int step = 0; step <= steps; step++) {
            int x = (int) Math.round(fromX + (double) step * (toX - fromX) / steps);
            int z = (int) Math.round(fromZ + (double) step * (toZ - fromZ) / steps);
            land[step] = terrain.isWater(x, z) ? Math.max(ground(x, z), terrain.waterSurface(x, z) + 1) : ground(x, z);
            for (int near = 0; near <= steps && occupied.contains(GroundWorks.key(x, z)); near++) {
                int away = Math.max(0, Math.abs(step - near) - 1);
                lowest[near] = Math.max(lowest[near], land[step] - away);
                highest[near] = Math.min(highest[near], land[step] + away);
            }
        }
        int[] heights = new int[steps + 1];
        for (int step = 0; step <= steps; step++) {
            int reachable = Math.min(PATH_SMOOTHING, Math.min(step, steps - step));
            int sum = 0;
            for (int near = step - reachable; near <= step + reachable; near++) {
                sum += land[near];
            }
            heights[step] = Math.floorDiv(2 * sum + 2 * reachable + 1, 2 * (2 * reachable + 1));
        }
        for (int step = 1; step <= steps; step++) {
            heights[step] = Math.clamp(heights[step], heights[step - 1] - 1, heights[step - 1] + 1);
        }
        for (int step = steps - 1; step >= 0; step--) {
            heights[step] = Math.clamp(heights[step], heights[step + 1] - 1, heights[step + 1] + 1);
        }
        for (int step = 0; step <= steps; step++) {
            heights[step] = Math.max(lowest[step], Math.min(highest[step], heights[step]));
        }
        return heights;
    }

    /**
     * Slopes the land around everything shaped so far up or down to it, gently at first and steeper further out, so no
     * pad ends in a wall of dirt. Call it once, after the last column is shaped.
     *
     * @param blocks how far out it may work
     */
    public void soften(int blocks) {
        soften(blocks, Integer.MAX_VALUE);
    }

    /**
     * The same, but cliffs stay cliffs.
     *
     * @param cliff how much further the land may get from a slope than it is from the ground that slope starts at
     */
    void soften(int blocks, int cliff) {
        EvenGround even = evenGround();
        even.bedWays();
        LongArrayList edge = new LongArrayList(ground.size());
        LongArrayList allowed = new LongArrayList(ground.size());
        ground.forEach((key, column) -> {
            edge.add(key.longValue());
            allowed.add((long) cliff + (column.kind() == Kind.DECK ? 0 : Math.abs(column.y() - terrain.ground(GroundWorks.x(key), GroundWorks.z(key)))));
        });
        LongArrayList front = edge;
        LongArrayList limits = allowed;
        for (int distance = 1; distance <= blocks && !front.isEmpty(); distance++) {
            int step = 1 + Math.max(0, distance - 1) / GENTLE_SOFTEN;
            LongArrayList next = new LongArrayList();
            LongArrayList heights = new LongArrayList();
            LongArrayList nextLimits = new LongArrayList();
            LongOpenHashSet seen = new LongOpenHashSet();
            for (int index = 0; index < front.size(); index++) {
                int x = GroundWorks.x(front.getLong(index));
                int z = GroundWorks.z(front.getLong(index));
                for (int side = 0; side < (distance % 2 == 0 ? BESIDE.length : 4); side++) {
                    int besideX = x + BESIDE[side][0];
                    int besideZ = z + BESIDE[side][1];
                    if (ground.at(besideX, besideZ) != null || !reach.contains(besideX, besideZ)
                            || terrain.isWater(besideX, besideZ) || seen.contains(GroundWorks.key(besideX, besideZ))) {
                        continue;
                    }
                    int natural = terrain.ground(besideX, besideZ);
                    int softened = softened(besideX, besideZ, natural, step);
                    if (Math.abs(softened - natural) > limits.getLong(index)) {
                        continue;
                    }
                    seen.add(GroundWorks.key(besideX, besideZ));
                    if (softened != natural) {
                        next.add(GroundWorks.key(besideX, besideZ));
                        heights.add(softened);
                        nextLimits.add(limits.getLong(index));
                    }
                }
            }
            for (int index = 0; index < next.size(); index++) {
                shape(GroundWorks.x(next.getLong(index)), GroundWorks.z(next.getLong(index)),
                        new GroundColumn((int) heights.getLong(index), Kind.GROUND, GroundSurface.NATURAL, 0));
            }
            front = next;
            limits = nextLimits;
        }
        even.removeBumps();
    }

    private EvenGround evenGround() {
        return new EvenGround(this, ground, terrain, reach, ways);
    }

    private int softened(int x, int z, int natural, int step) {
        int lowest = Integer.MIN_VALUE;
        int highest = Integer.MAX_VALUE;
        for (int[] side : BESIDE) {
            GroundColumn beside = ground.at(x + side[0], z + side[1]);
            if (beside != null && beside.kind() == Kind.GROUND) {
                lowest = Math.max(lowest, beside.y() - step);
                highest = Math.min(highest, beside.y() + step);
            }
        }
        if (lowest == Integer.MIN_VALUE) {
            return natural;
        }
        return lowest <= highest ? Math.clamp(natural, lowest, highest) : Math.floorDiv(lowest + highest, 2);
    }

    /**
     * Holds ground that was cut or filled with walls instead of slopes: wherever one column stands two blocks or more over
     * the next, or over paving, the higher one shows {@code wall}. Call it once, in place of {@link #soften}.
     */
    public void retain(IrisMaterialPalette wall) {
        evenGround().removeBumps();
        LongArrayList moved = new LongArrayList();
        ground.forEach((key, column) -> {
            if (column.kind() == Kind.GROUND && (column.surface().top() != null || column.y() != terrain.ground(GroundWorks.x(key), GroundWorks.z(key)))) {
                moved.add(key.longValue());
            }
        });
        for (int index = 0; index < moved.size(); index++) {
            int x = GroundWorks.x(moved.getLong(index));
            int z = GroundWorks.z(moved.getLong(index));
            for (int side = 0; side < 4; side++) {
                int besideX = x + BESIDE[side][0];
                int besideZ = z + BESIDE[side][1];
                int difference = ground(x, z) - ground(besideX, besideZ);
                if (difference >= WALLED_STEP) {
                    hold(x, z, wall);
                } else if (difference <= -WALLED_STEP) {
                    hold(besideX, besideZ, wall);
                }
            }
        }
    }

    private void hold(int x, int z, IrisMaterialPalette wall) {
        GroundColumn column = ground.at(x, z);
        GroundColumn held = column == null ? new GroundColumn(terrain.ground(x, z), Kind.GROUND, GroundSurface.NATURAL, 0) : column;
        if (held.kind() == Kind.GROUND && held.surface().fill() == null) {
            shape(x, z, new GroundColumn(held.y(), Kind.GROUND, held.surface().withFill(wall), held.headroom(), held.fence()));
        }
    }

    /** Closes the caves that open beside shaped ground, so that no road leads past a pit. Call it once, after the last column is shaped. */
    public void closeMouths() {
        for (long mouth : new CaveMouths(ground, terrain, reach).columns().toLongArray()) {
            int x = GroundWorks.x(mouth);
            int z = GroundWorks.z(mouth);
            shape(x, z, new GroundColumn(terrain.ground(x, z), Kind.GROUND, GroundSurface.NATURAL, 0));
        }
    }

    /** Tells where the site is found when that is not the position it was asked for at. */
    public void knownAt(int x, int y, int z) {
        known = new IrisPosition(x, y, z);
    }

    /** Tells what the site is there for, when that is not found in its middle. */
    public void leadsTo(LayoutBounds room, int y) {
        goal = middle(room, y);
    }

    private static IrisPosition middle(LayoutBounds area, int y) {
        return new IrisPosition(Math.floorDiv(area.minX() + area.maxX(), 2), y, Math.floorDiv(area.minZ() + area.maxZ(), 2));
    }

    /** The object placed last. */
    public PlannedPiece last() {
        return pieces.getLast();
    }

    /** The plan as drawn; null when no object was placed. */
    public LayoutPlan finish() {
        if (pieces.isEmpty()) {
            return null;
        }
        int[] range = {minY, maxY};
        LayoutBounds[] bounds = {pieces.getFirst().plot()};
        for (PlannedPiece piece : pieces) {
            bounds[0] = bounds[0].union(piece.plot());
        }
        ground.forEach((key, column) -> {
            int x = GroundWorks.x(key);
            int z = GroundWorks.z(key);
            int above = column.y() + Math.max(column.headroom(), column.fence() == null ? 0 : column.fence().height());
            int dug = column.y() < terrain.ground(x, z) ? terrain.ground(x, z) + 1 : column.y();
            range[0] = Math.min(range[0], column.y());
            range[1] = Math.max(range[1], Math.min(Math.max(above, dug), terrain.maxY()));
            if (!bounds[0].contains(x, z)) {
                bounds[0] = bounds[0].union(new LayoutBounds(x, z, x, z));
            }
        });
        ground.forEachRaised((key, runs) -> {
            int x = GroundWorks.x(key);
            int z = GroundWorks.z(key);
            for (GroundRun run : runs) {
                range[0] = Math.min(range[0], run.from());
                range[1] = Math.max(range[1], run.to());
            }
            bounds[0] = bounds[0].union(new LayoutBounds(x, z, x, z));
        });
        return new LayoutPlan(pieces, ground, walks, bounds[0], range[0], range[1], known, goal == null ? middle(bounds[0], known.getY()) : goal, drawing);
    }

    private int waterBeside(int x, int z) {
        int highest = terrain.waterSurface(x, z);
        boolean isDug = moat.containsKey(GroundWorks.key(x, z));
        for (int[] side : BESIDE) {
            highest = Math.max(highest, terrain.waterSurface(x + side[0], z + side[1]));
            highest = isDug ? highest : Math.max(highest, moat.get(GroundWorks.key(x + side[0], z + side[1])));
        }
        return highest;
    }
}
