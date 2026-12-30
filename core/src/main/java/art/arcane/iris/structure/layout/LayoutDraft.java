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
import it.unimi.dsi.fastutil.longs.LongCollection;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSortedSet;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.LongFunction;

/**
 * A plan being drawn up. It keeps everything inside the reach, objects off each other and shaped ground from sinking
 * below the water beside it, slopes edges into the land, and measures the finished plan.
 */
public final class LayoutDraft {
    /** How much room {@link #soften} needs around shaped ground, in blocks. */
    public static final int SOFTEN_REACH = 8;
    /** How much height a slope of that many columns makes up for while the land runs away from it. */
    static final int SOFTEN_RISE = 12;
    private static final long NOISE_SALT = 677L;
    /** One in so many columns may lie in a pit or on a rock that does not count. */
    private static final int FEW = 20;
    private static final int DECK_CLEARANCE = 3;
    private static final int WALLED_STEP = 2;
    static final int[][] BESIDE = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    private final LayoutTerrain terrain;
    private final PieceCatalog catalog;
    private final LayoutBounds reach;
    private final SiteObjects objects;
    private final LayoutNoise noise;
    private final GroundWorks ground = new GroundWorks();
    private final List<PlannedPiece> pieces = new ArrayList<>();
    private final List<LayoutPlan.Walk> walks = new ArrayList<>();
    private final List<WallJoint> joints = new ArrayList<>();
    private final LongOpenHashSet occupied = new LongOpenHashSet();
    private final LongOpenHashSet ways = new LongOpenHashSet();
    /** Shaped columns that lie wherever the slopes around them do. */
    private final LongOpenHashSet loose = new LongOpenHashSet();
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
        this.objects = context.objects();
        this.noise = new LayoutNoise(context.seed() + NOISE_SALT);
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

    /** Whether the column is shaped and stays at its height. */
    boolean isHeld(int x, int z) {
        return isShaped(x, z) && !loose.contains(GroundWorks.key(x, z));
    }

    /** Whether an object covers the column and needs its ground as it is. */
    boolean isStoodOn(int x, int z) {
        return isOccupied(x, z) && isHeld(x, z);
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

    /**
     * The same for columns that are not a rectangle, moved where slopes make up for the lowest and the highest of them.
     *
     * @param least the lowest it may be, and {@code most} the highest, unless water stands beside them
     */
    int level(LongSortedSet columns, int least, int most) {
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
        return Math.max(Math.clamp(Math.clamp(heights[heights.length / 2], high - reach, low + reach), least, most), highestWater);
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
        loose.remove(GroundWorks.key(x, z));
        ground.set(x, z, new GroundColumn(y, column.kind(), column.surface(), column.headroom(), column.fence()));
    }

    /** Shapes one column, whose ground still rises and falls with the slopes around what is shaped later. */
    void loosen(int x, int z, GroundColumn column) {
        shape(x, z, column);
        if (reach.contains(x, z)) {
            loose.add(GroundWorks.key(x, z));
        }
    }

    /** Keeps an unshaped column free of trees and lets its ground rise and fall with the slopes around it. */
    void loosen(int x, int z, int headroom) {
        if (!isShaped(x, z) && !terrain.isWater(x, z)) {
            loosen(x, z, new GroundColumn(terrain.ground(x, z), Kind.GROUND, GroundSurface.NATURAL, headroom));
        }
    }

    /**
     * Levels the ground an object stands in. What else it wants level around it still rises and falls with the slopes, unless it is held already.
     *
     * @param level    the columns it wants level
     * @param standing the ones of those that it stands in
     * @param column   what each of them becomes
     */
    void stand(LongCollection level, LongSet standing, LongFunction<GroundColumn> column) {
        for (LongIterator each = level.iterator(); each.hasNext(); ) {
            long key = each.nextLong();
            int x = GroundWorks.x(key);
            int z = GroundWorks.z(key);
            if (standing.contains(key) || terrain.isWater(x, z)) {
                shape(x, z, column.apply(key));
            } else if (!isHeld(x, z)) {
                GroundColumn beside = column.apply(key);
                loosen(x, z, new GroundColumn(ground(x, z), beside.kind(), beside.surface(), beside.headroom(), beside.fence()));
            }
        }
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

    /** Lets a wall run on into the plot of a tower or a gate, up to the object there. */
    void join(WallJoint joint) {
        joints.add(joint);
        joint.masonry().forEachRaised((column, runs) -> runs.forEach(run -> {
            minY = Math.min(minY, run.from());
            maxY = Math.max(maxY, run.to());
        }));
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
    PlannedPiece drape(SizedPiece sized, int x, int z, BlockFace front, long seed) {
        PieceDraw.Option option = sized.option();
        PieceSize size = sized.size();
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
        PlannedPiece piece = new PlannedPiece(option.key(), x, level + 1 - sink, z, front, sized.inputs(), seed, plot, level);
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
     * Lays a path that follows the land one step at a time and crosses water on a deck. Columns an object stands in are skipped, and
     * it is level with them right before it.
     *
     * @param width in blocks
     * @param deck  what it is made of where it bridges water or a drop
     */
    public void path(int fromX, int fromZ, int toX, int toZ, int width, GroundSurface surface, GroundSurface deck, int headroom) {
        int steps = Math.max(1, Math.max(Math.abs(toX - fromX), Math.abs(toZ - fromZ)));
        int[] heights = new PathHeights(this, terrain, width, true).between(fromX, fromZ, toX, toZ, steps);
        int[] natural = new PathHeights(this, terrain, width, false).between(fromX, fromZ, toX, toZ, steps);
        double lengthSquared = Math.max(1D, Math.pow(toX - fromX, 2) + Math.pow(toZ - fromZ, 2));
        double half = width / 2D;
        int margin = (int) Math.ceil(half);
        for (int x = Math.min(fromX, toX) - margin; x <= Math.max(fromX, toX) + margin; x++) {
            for (int z = Math.min(fromZ, toZ) - margin; z <= Math.max(fromZ, toZ) + margin; z++) {
                double along = Math.clamp(((double) (x - fromX) * (toX - fromX) + (double) (z - fromZ) * (toZ - fromZ)) / lengthSquared, 0, 1);
                double distance = Math.hypot(x - (fromX + along * (toX - fromX)), z - (fromZ + along * (toZ - fromZ)));
                if (distance >= half || !reach.contains(x, z) || isStoodOn(x, z)) {
                    continue;
                }
                int step = (int) Math.round(along * steps);
                int y = heights[step];
                // A way up to a raised object is a ramp. Only a drop in the land itself is bridged.
                boolean bridges = isGap(x, z, Math.min(y, natural[step]));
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
        levelFront(piece, headroom);
        path(piece.columnX(1, 0), piece.columnZ(1, 0), toX, toZ, width, surface, deck, headroom);
        walk(piece, width, surface);
    }

    /** Brings the free columns before the front of a piece to its height, from the path in the middle to as far aside as the piece stands in its front. */
    private void levelFront(PlannedPiece piece, int headroom) {
        int side = (piece.front().stepX() == 0 ? piece.plot().width() : piece.plot().depth()) / 2;
        int left = 0;
        int right = 0;
        for (int sideways = -side; sideways <= side; sideways++) {
            if (isHeld(piece.columnX(0, sideways), piece.columnZ(0, sideways))) {
                left = Math.min(left, sideways);
                right = Math.max(right, sideways);
            }
        }
        int level = ground(piece.x(), piece.z());
        for (int sideways = left; sideways <= right; sideways++) {
            int x = piece.columnX(1, sideways);
            int z = piece.columnZ(1, sideways);
            if (!isHeld(x, z) && !terrain.isWater(x, z) && !isOccupied(x, z)) {
                shape(x, z, new GroundColumn(level, Kind.GROUND, isShaped(x, z) ? column(x, z).surface() : GroundSurface.NATURAL, headroom));
            }
        }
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

    /**
     * Slopes the land around everything shaped so far up or down to it, so that no pad ends in a wall. Call it once, after
     * the last column is shaped.
     */
    public void soften() {
        soften(SOFTEN_RISE, null);
    }

    /**
     * The same, but cliffs stay cliffs, and what is left of a step where there is no room for a slope shows a wall.
     *
     * @param cliff how much further the land may get from a slope than it is from the ground that slope starts at
     * @param wall  what holds a step of two blocks and more; null for the biome's own ground
     */
    void soften(int cliff, IrisMaterialPalette wall) {
        if (ground.size() == 0) {
            return;
        }
        LongOpenHashSet made = new LongOpenHashSet(ground.size());
        ground.forEach((key, column) -> made.add(key.longValue()));
        made.removeAll(loose);
        EvenGround even = new EvenGround(this, ground, terrain, reach, ways);
        even.bedWays();
        new EarthSlopes(this, ground, terrain, reach, loose, noise, wall != null).lay(cliff);
        even.easeSteps(made);
        even.removeBumps();
        if (wall != null) {
            retain(made, wall);
        }
    }

    /** @param made the columns that were shaped on purpose; steps in the slopes around them stay earth */
    private void retain(LongOpenHashSet made, IrisMaterialPalette wall) {
        LongArrayList moved = new LongArrayList();
        ground.forEach((key, column) -> {
            if (made.contains(key.longValue()) && column.kind() == Kind.GROUND
                    && (column.surface().top() != null || column.y() != terrain.ground(GroundWorks.x(key), GroundWorks.z(key)))) {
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
            // A plot has the size of a few variants of the recipe. The one that stands here can be wider.
            LayoutBounds filled = objects.filled(piece);
            if (filled != null && reach.contains(filled)) {
                bounds[0] = bounds[0].union(filled);
            }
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
        return new LayoutPlan(pieces, ground, walks, joints, bounds[0], range[0], range[1], known, goal == null ? middle(bounds[0], known.getY()) : goal, drawing);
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
