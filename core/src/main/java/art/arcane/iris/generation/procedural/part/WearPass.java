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

package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.ObjectBuilder;
import art.arcane.iris.generation.procedural.ProceduralBlocks;
import art.arcane.iris.generation.procedural.built.BlockForm;
import art.arcane.iris.generation.procedural.built.BlockForms;
import art.arcane.iris.generation.procedural.built.BlockShape;
import art.arcane.iris.generation.procedural.built.BuildBlock;
import art.arcane.iris.generation.procedural.built.BuildRole;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IntSummaryStatistics;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.LongConsumer;

/** Wears a painted object down: erodes it, drops what is left hanging and piles part of it up as rubble. */
final class WearPass {
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
    /** A stack of blocks this tall that starts above the ground still wears like a wall rather than a floor. */
    private static final int LEAST_WALL = 3;
    private static final int LONGEST_REACH = 24;
    private static final int SHORTEST_REACH = 2;
    /** What a step costs of the reach: sideways, along a thin strip, up a roof and along its slope, past what is left under it. */
    private static final int STEP = 2;
    private static final int THIN_STEP = 8;
    private static final int ROOF_STEP = 1;
    private static final int SLOPE_STEP = 5;
    private static final double WALL_PATCH = 4.5;
    private static final double SPAN_PATCH = 4;
    private static final double CORNER_STRENGTH = 0.12;
    private static final double FOUNDATION_SHARE = 0.45;
    /** Up to this decay people may still live there: floors and stairs hold, and neither rubble nor drifts lie inside. */
    private static final double LIVED_IN = 0.2;
    /** Up to this decay walls under a roof wear less than those in the open. */
    private static final double ROOF_HOLDS = 0.35;
    /** The fewest blocks a stretch of roof that still stands has when intact and what every step of decay adds. */
    private static final int LEAST_ROOF = 8;
    private static final int LEAST_ROOF_GROWTH = 40;
    /** The decay from which chimneys and posts come down with the walls that many blocks around them, and how far one may stand above those. */
    private static final double POSTS_FALL = 0.25;
    private static final int POST_OVER_WALLS = 3;
    private static final int POST_WALLS = 3;
    /** The fewest touching columns that still count as a wall, and the most a narrower rest of one stands above it. */
    private static final int WIDE = 5;
    private static final int LONGEST_REST = 2;
    /** How far to each side the wall under a kept block stands with it, and how much lower with every block. */
    private static final int PIER_REACH = 5;
    private static final double PIER_SLOPE = 1.75;
    /** Up to this decay one corner of a building stands to the eaves, with the walls sloping down from it; past the other it is gone. */
    private static final double CORNER_STANDS = 0.7;
    private static final double CORNER_GONE = 0.8;
    /** How far to both sides of that corner the walls stand as high, more to get past a window, and how much lower than the slope after that they may be broken off. */
    private static final int CORNER_WIDTH = 2;
    private static final int WIDEST_CORNER = 3;
    private static final int CORNER_ROUGHNESS = 1;
    /** Open blocks over what is spared. */
    private static final int HEADROOM = 3;
    /** How many times as long as what carries it a stretch of roof may be. */
    private static final int MOST_BALANCED = 3;
    private static final int LEAST_BALANCED = 4;
    /** The tallest a wall stands at a decay of 0.8. */
    private static final double LOW_WALL = 4.5;

    private final PartCanvas canvas;
    private final Map<Long, NativeBlockState> painted;
    private final double decay;
    private final int groundY;
    private final ObjectBuilder blocks;
    private final long seed;
    private final Set<Integer> keep = new HashSet<>();
    private final int foundation;
    private final int inner;
    private final Set<Integer> posts;
    /** The roles of floors, and of the stairs between them. */
    private final Set<Integer> walkedOn;
    private final int roof;
    private final Set<Integer> roofs;
    private final int frame;
    private final int trim;
    /** The blocks of every roof with its edges, and how many the roof they belong to had. */
    private final Map<Long, Integer> roofing = new TreeMap<>();
    /** The blocks of roofs that are not flat. */
    private final Set<Long> slopes = new HashSet<>();
    private final Map<Long, RubblePile.Fallen> fallen = new TreeMap<>();
    private final Map<NativeBlockState, Boolean> delicate = new HashMap<>();
    private final Attachments attachments;
    /** How high the wall under kept blocks stands with them, by its column, and the walls at the lasting corner. */
    private final Map<Long, Integer> piers = new HashMap<>();
    private final Map<Long, Integer> corners = new HashMap<>();
    /** The highest masonry of every column before anything fell, and how high it stood as a wall there. */
    private final Map<Long, Integer> wholeTops = new HashMap<>();
    private final Map<Long, Integer> wholeWalls = new HashMap<>();
    /** Where neither rubble nor anything else whole may lie. */
    private final Set<Long> keptOpen = new HashSet<>();

    private WearPass(PartCanvas canvas, Map<Long, NativeBlockState> painted, ProceduralWear wear, double decay, int groundY,
                     ObjectBuilder blocks, long seed) {
        this.canvas = canvas;
        this.painted = painted;
        this.decay = decay;
        this.groundY = groundY;
        this.blocks = blocks;
        this.seed = seed;
        for (String role : wear.keep()) {
            keep.add(canvas.role(role));
        }
        foundation = canvas.role(BuildRole.FOUNDATION.key());
        inner = canvas.role(BuildRole.INNER.key());
        posts = Set.of(canvas.role(BuildRole.CHIMNEY.key()), canvas.role(BuildRole.FRAME.key()));
        walkedOn = Set.of(canvas.role(BuildRole.FLOOR.key()), canvas.role(BuildRole.FURNITURE.key()));
        roof = canvas.role(BuildRole.ROOF.key());
        frame = canvas.role(BuildRole.FRAME.key());
        trim = canvas.role(BuildRole.TRIM.key());
        roofs = Set.of(roof, canvas.role(BuildRole.GABLE.key()));
        attachments = new Attachments(canvas, painted, fallen, groundY, this::isDelicate);
    }

    /** @param groundY the lowest height above the terrain, where rubble comes to rest */
    static void apply(PartCanvas canvas, Map<Long, NativeBlockState> painted, VariantRecipe recipe, int groundY, ObjectBuilder blocks, long seed) {
        ProceduralWear wear = recipe.definition().wear() == null ? new ProceduralWear() : recipe.definition().wear();
        double decay = recipe.decay();
        WearPass pass = new WearPass(canvas, painted, wear, decay, groundY, blocks, seed);
        if (painted.keySet().stream().allMatch(pass::isKept)) {
            return;
        }
        RubblePile rubble = new RubblePile(canvas, painted, blocks, groundY, seed + 1);
        painted.forEach((key, state) -> pass.addTop(pass.wholeTops, key, state));
        pass.measureRoofs();
        pass.measurePiers();
        pass.measureCorners();
        pass.erode();
        pass.dropHanging();
        while (pass.dropScraps()) {
            pass.dropHanging();
        }
        pass.breakEdges();
        pass.weather();
        pass.keepOpen();
        rubble.pile(pass.fallen.values(), Math.clamp(wear.rubble().sample(new RNG(seed + 2), 0), 0, 1), decay, pass.keptOpen);
        new Decorator(canvas, painted, blocks, seed, groundY, recipe).overgrow(wear.overgrowth(), decay, seed + 3,
                new RuinRoom(painted, pass::isMasonry, pass.wholeTops, pass.keptOpen, groundY));
    }

    /** Keeps doors, windows and the way over spared floor open, and all rooms where people still live. */
    private void keepOpen() {
        keptOpen.addAll(attachments.openings(RubblePile.HIGHEST / 2));
        for (long key : canvas.spared()) {
            long above = beside(key, BlockFace.UP);
            for (int up = 0; up < HEADROOM && !painted.containsKey(above); up++) {
                keptOpen.add(above);
                above = beside(above, BlockFace.UP);
            }
        }
        if (decay <= LIVED_IN) {
            keptOpen.addAll(canvas.cleared());
            keptOpen.addAll(fallen.keySet());
        }
    }

    private void measureRoofs() {
        Set<Long> blocks = new TreeSet<>();
        for (long key : painted.keySet()) {
            if (isRoof(key)) {
                blocks.add(key);
            }
        }
        Set<Integer> edging = Set.of(trim, frame);
        for (long key : List.copyOf(blocks)) {
            around(key, beside -> {
                if (painted.containsKey(beside) && canvas.get(beside) != null && edging.contains(canvas.get(beside).role()) && !painted.containsKey(beside(beside, BlockFace.DOWN))) {
                    blocks.add(beside);
                }
            });
        }
        for (Set<Long> piece : pieces(blocks)) {
            piece.forEach(key -> roofing.put(key, piece.size()));
        }
        for (long key : roofing.keySet()) {
            for (BlockFace side : SIDES) {
                long beside = beside(key, side);
                if (roofing.containsKey(beside(beside, BlockFace.UP)) || roofing.containsKey(beside(beside, BlockFace.DOWN))) {
                    slopes.add(key);
                }
            }
        }
    }

    /** What is kept and sticks out of a wall, such as an axle, needs that wall or roof down to the ground and some of it to both sides. */
    private void measurePiers() {
        for (long key : painted.keySet()) {
            if (!isKept(key) || canvas.get(key).role() == foundation) {
                continue;
            }
            for (BlockFace side : BlockFace.values()) {
                long wall = beside(key, side);
                if (side != BlockFace.UP && !isKept(wall) && isWallOrRoof(wall)) {
                    addPier(piers, PartCanvas.x(wall), PartCanvas.y(wall), PartCanvas.z(wall), 0, 0);
                }
            }
        }
    }

    /** One corner of every building: the one with the most solid walls, and where they would stand highest anyway. */
    private void measureCorners() {
        double share = Math.min(1, (CORNER_GONE - decay) / (CORNER_GONE - CORNER_STANDS));
        for (List<Long> tops : canvas.corners()) {
            tops.stream().max(Comparator.comparingInt((Long top) -> -cornerWidth(top))
                    .thenComparingDouble(top -> PartNoise.patches(PartCanvas.x(top), 0, PartCanvas.z(top), WALL_PATCH, seed + 23))
                    .thenComparing(Comparator.naturalOrder())).filter(top -> share > 0).ifPresent(top ->
                    addPier(corners, PartCanvas.x(top), groundY + (int) Math.round(share * (PartCanvas.y(top) - groundY)), PartCanvas.z(top), cornerWidth(top), CORNER_ROUGHNESS));
        }
    }

    /** How far from a corner the walls to both sides are past any window beside it. */
    private int cornerWidth(long top) {
        for (int width = CORNER_WIDTH; width < WIDEST_CORNER; width++) {
            int away = width;
            if (Arrays.stream(SIDES).allMatch(side -> isUnbroken(top, side.stepX() * away, side.stepZ() * away))) {
                return width;
            }
        }
        return WIDEST_CORNER;
    }

    /** Whether the wall so many blocks from its top's corner has no gap from the ground up, or there is none. */
    private boolean isUnbroken(long top, int stepX, int stepZ) {
        int x = PartCanvas.x(top) + stepX;
        int z = PartCanvas.z(top) + stepZ;
        for (int y = PartCanvas.y(top); y >= groundY && painted.containsKey(PartCanvas.key(x, PartCanvas.y(top) - 1, z)); y--) {
            if (!isMasonry(painted.get(PartCanvas.key(x, y, z)))) {
                return false;
            }
        }
        return true;
    }

    /** @param level how far to both sides it stays as high, and {@code roughness} how much lower than its slope it may be past that */
    private void addPier(Map<Long, Integer> tops, int x, int top, int z, int level, int roughness) {
        for (int stepX = -PIER_REACH; stepX <= PIER_REACH; stepX++) {
            for (int stepZ = -PIER_REACH; stepZ <= PIER_REACH; stepZ++) {
                int lower = (int) Math.round(PIER_SLOPE * Math.max(0, Math.hypot(stepX, stepZ) - level));
                int broken = lower == 0 ? 0 : (int) (PartNoise.hash(x + stepX, 0, z + stepZ, seed + 47) * (roughness + 1));
                tops.merge(PartCanvas.key(x + stepX, 0, z + stepZ), top - lower - broken, Math::max);
            }
        }
    }

    private boolean isWallOrRoof(long key) {
        PartCanvas.Cell cell = canvas.get(key);
        return cell != null && cell.role() != inner && !walkedOn.contains(cell.role()) && isMasonry(painted.get(key));
    }

    /** Whether the block stands with what is kept over it or with the lasting corner; edging that sticks out does not. */
    private boolean isPier(long key) {
        return isUnder(piers, key) || isUnder(corners, key);
    }

    private boolean isUnder(Map<Long, Integer> tops, long key) {
        return PartCanvas.y(key) <= tops.getOrDefault(PartCanvas.key(PartCanvas.x(key), 0, PartCanvas.z(key)), Integer.MIN_VALUE) && isWallOrRoof(key)
                && (canvas.get(key).role() != trim || painted.containsKey(beside(key, BlockFace.DOWN)));
    }

    /** The blocks in groups that touch by a face, an edge or a corner. */
    private static List<Set<Long>> pieces(Set<Long> blocks) {
        List<Set<Long>> pieces = new ArrayList<>();
        Set<Long> left = new HashSet<>(blocks);
        for (long first : blocks) {
            if (!left.remove(first)) {
                continue;
            }
            Set<Long> piece = new TreeSet<>(List.of(first));
            ArrayDeque<Long> open = new ArrayDeque<>(piece);
            while (!open.isEmpty()) {
                around(open.poll(), beside -> {
                    if (left.remove(beside)) {
                        piece.add(beside);
                        open.add(beside);
                    }
                });
            }
            pieces.add(piece);
        }
        return pieces;
    }

    private static void around(long key, LongConsumer beside) {
        for (int step = 0; step < 27; step++) {
            if (step != 13) {
                beside.accept(PartCanvas.key(PartCanvas.x(key) + step % 3 - 1, PartCanvas.y(key) + step / 3 % 3 - 1, PartCanvas.z(key) + step / 9 - 1));
            }
        }
    }

    /** Takes down shreds of roof, and chimneys and posts that stand alone. Returns whether there were any. */
    private boolean dropScraps() {
        int before = painted.size();
        Set<Long> standing = new TreeSet<>(roofing.keySet());
        standing.retainAll(painted.keySet());
        int least = LEAST_ROOF + (int) (LEAST_ROOF_GROWTH * decay);
        for (Set<Long> piece : pieces(standing)) {
            if (piece.size() < Math.min(least, roofing.get(piece.iterator().next()) / 2)) {
                removeAllButPiers(piece);
            }
        }
        dropBalancing();
        if (decay >= POSTS_FALL) {
            dropPosts();
            dropNarrowRests();
        }
        return painted.size() < before;
    }

    /** Takes down stretches of roof, with the gables under them, that rest on no more than a post or two at one end. */
    private void dropBalancing() {
        Set<Long> covering = new TreeSet<>();
        for (long key : painted.keySet()) {
            PartCanvas.Cell cell = canvas.get(key);
            if (roofing.containsKey(key) || cell != null && roofs.contains(cell.role())) {
                covering.add(key);
            }
        }
        for (long key : List.copyOf(covering)) {
            around(key, beside -> {
                if (painted.containsKey(beside) && canvas.get(beside) != null && canvas.get(beside).role() == trim) {
                    covering.add(beside);
                }
            });
        }
        for (Set<Long> piece : pieces(covering)) {
            Set<Long> held = new TreeSet<>();
            for (long key : piece) {
                for (BlockFace side : BlockFace.values()) {
                    long beside = beside(key, side);
                    if (side != BlockFace.UP && !piece.contains(beside) && isMasonry(painted.get(beside))) {
                        held.add(beside);
                    }
                }
            }
            int span = span(piece);
            if (span >= LEAST_BALANCED && span(held) * MOST_BALANCED < span) {
                removeAllButPiers(piece);
            }
        }
    }

    private void removeAllButPiers(Set<Long> blocks) {
        blocks.stream().filter(key -> !isPier(key)).forEach(this::remove);
    }

    /** The longer side of the ground the blocks cover. */
    private static int span(Set<Long> blocks) {
        IntSummaryStatistics x = blocks.stream().mapToInt(PartCanvas::x).summaryStatistics();
        IntSummaryStatistics z = blocks.stream().mapToInt(PartCanvas::z).summaryStatistics();
        return blocks.isEmpty() ? 0 : Math.max(x.getMax() - x.getMin(), z.getMax() - z.getMin()) + 1;
    }

    private void dropPosts() {
        Map<Long, Integer> tops = new HashMap<>();
        List<Long> standing = new ArrayList<>();
        for (Map.Entry<Long, NativeBlockState> block : painted.entrySet()) {
            PartCanvas.Cell cell = canvas.get(block.getKey());
            if (cell != null && posts.contains(cell.role())) {
                standing.add(block.getKey());
            } else if (!isDelicate(block.getValue())) {
                tops.merge(PartCanvas.key(PartCanvas.x(block.getKey()), 0, PartCanvas.z(block.getKey())), PartCanvas.y(block.getKey()), Math::max);
            }
        }
        standing.sort(Long::compare);
        for (long key : standing) {
            int highest = groundY;
            for (int x = PartCanvas.x(key) - POST_WALLS; x <= PartCanvas.x(key) + POST_WALLS; x++) {
                for (int z = PartCanvas.z(key) - POST_WALLS; z <= PartCanvas.z(key) + POST_WALLS; z++) {
                    highest = Math.max(highest, tops.getOrDefault(PartCanvas.key(x, 0, z), groundY));
                }
            }
            double over = PartNoise.hash(PartCanvas.x(key), 0, PartCanvas.z(key), seed + 41) * POST_OVER_WALLS;
            if (PartCanvas.y(key) > highest + (int) over && !isKept(key) && !isPier(key)) {
                remove(key);
            }
        }
    }

    /** Cuts pilasters, piers, corners and chimneys down to little more than the walls beside them, unless they stood out as far when whole. */
    private void dropNarrowRests() {
        Map<Long, Integer> tops = new TreeMap<>();
        painted.forEach((key, state) -> addTop(tops, key, state));
        List<Long> narrow = new ArrayList<>();
        tops.forEach((column, top) -> {
            int x = PartCanvas.x(column);
            int z = PartCanvas.z(column);
            long highest = PartCanvas.key(x, top, z);
            if (top <= groundY || canvas.built(highest) == null || carriesKept(highest)) {
                return;
            }
            int stoodOut = wholeTops.get(column) - wholeWalls.computeIfAbsent(column, ignored -> wallBeside(wholeTops, x, z));
            int most = 1 + (int) (PartNoise.hash(x, 0, z, seed + 43) * LONGEST_REST);
            int limit = Math.max(piers.getOrDefault(column, Integer.MIN_VALUE), wallBeside(tops, x, z) + Math.max(most, stoodOut));
            for (int y = top; y > Math.max(groundY, limit) && !isKept(PartCanvas.key(x, y, z)); y--) {
                narrow.add(PartCanvas.key(x, y, z));
            }
        });
        narrow.forEach(this::remove);
    }

    private void addTop(Map<Long, Integer> tops, long key, NativeBlockState state) {
        if (isMasonry(state)) {
            tops.merge(PartCanvas.key(PartCanvas.x(key), 0, PartCanvas.z(key)), PartCanvas.y(key), Math::max);
        }
    }

    /** The height this column reaches together with as many others touching it, or each other, as make a wall; cutting one to it lowers no other. */
    private int wallBeside(Map<Long, Integer> tops, int x, int z) {
        long column = PartCanvas.key(x, 0, z);
        PriorityQueue<Long> open = new PriorityQueue<>(Comparator.comparingInt((Long beside) -> tops.get(beside)).reversed());
        Set<Long> seen = new HashSet<>(List.of(column));
        open.add(column);
        int height = tops.get(column);
        for (int wide = 0; wide < WIDE; wide++) {
            if (open.isEmpty()) {
                return groundY;
            }
            long next = open.poll();
            height = Math.min(height, tops.get(next));
            for (int step = 0; step < 9; step++) {
                long beside = PartCanvas.key(PartCanvas.x(next) + step % 3 - 1, 0, PartCanvas.z(next) + step / 3 - 1);
                if (tops.containsKey(beside) && seen.add(beside)) {
                    open.add(beside);
                }
            }
        }
        return height;
    }

    /** Whether the block is kept, or stands right under something that is. */
    private boolean carriesKept(long key) {
        long above = key;
        while (painted.containsKey(above) && !isKept(above)) {
            above = beside(above, BlockFace.UP);
        }
        return painted.containsKey(above);
    }

    private boolean isMasonry(NativeBlockState state) {
        return state != null && !isDelicate(state);
    }

    private void erode() {
        Map<Long, List<Integer>> columns = new TreeMap<>();
        for (long key : painted.keySet()) {
            columns.computeIfAbsent(PartCanvas.key(PartCanvas.x(key), 0, PartCanvas.z(key)), ignored -> new ArrayList<>()).add(PartCanvas.y(key));
        }
        List<Long> removed = new ArrayList<>();
        columns.forEach((column, heights) -> {
            heights.sort(Integer::compare);
            int x = PartCanvas.x(column);
            int z = PartCanvas.z(column);
            int first = 0;
            for (int index = 1; index <= heights.size(); index++) {
                if (index == heights.size() || heights.get(index) != heights.get(index - 1) + 1) {
                    erodeStack(x, z, heights.get(first), heights.get(index - 1), removed);
                    first = index;
                }
            }
        });
        removed.forEach(this::remove);
    }

    /** Wears one unbroken stack of blocks: walls from their top down, floors and roofs through in patches. */
    private void erodeStack(int x, int z, int bottom, int top, List<Long> removed) {
        int wallTop = top;
        while (wallTop >= bottom && canvas.get(PartCanvas.key(x, wallTop, z)) != null && roofs.contains(canvas.get(PartCanvas.key(x, wallTop, z)).role())) {
            wallTop--;
        }
        boolean wall = wallTop >= bottom && (bottom <= groundY || top - bottom + 1 >= LEAST_WALL);
        int lowest = bottom;
        for (int y = bottom; y <= top; y++) {
            // Whatever a kept block stands on stays with it.
            lowest = isKept(PartCanvas.key(x, y, z)) ? y + 1 : lowest;
        }
        // The ground holds whatever lies below it.
        for (int y = Math.max(groundY, lowest); y <= top; y++) {
            long key = PartCanvas.key(x, y, z);
            PartCanvas.Cell cell = canvas.get(key);
            if (cell == null) {
                continue;
            }
            double local = Math.min(1, cell.role() == foundation ? decay * FOUNDATION_SHARE : cell.role() == inner ? decay * 1.25 : decay);
            boolean gone;
            boolean furniture = canvas.built(key) != null && canvas.built(key).block() != null;
            if (furniture || isDelicate(painted.get(key))) {
                gone = PartNoise.patches(x, y, z, 3, seed + 11) < local * 1.5;
            } else if (holds(key) || isPier(key)) {
                gone = false;
            } else if (wall) {
                // While a roof holds it keeps the wall under it dry, and the gable stands with it.
                double open = top > wallTop ? Math.min(1, local / ROOF_HOLDS) : 1;
                double height = wallTop - groundY + 1 + (top - wallTop) * (1 - open * open);
                gone = y - groundY >= standing(x, z, height, local * open) || y > wallTop && isHole(x, y, z, local);
            } else {
                gone = isHole(x, y, z, local);
            }
            if (gone) {
                removed.add(key);
            }
        }
    }

    /** Whether the block is of a floor or staircase people still use. */
    private boolean holds(long key) {
        PartCanvas.Cell cell = canvas.get(key);
        return decay <= LIVED_IN && cell != null && walkedOn.contains(cell.role());
    }

    private boolean isKept(long key) {
        PartCanvas.Cell cell = canvas.get(key);
        return cell != null && (keep.contains(cell.role()) || canvas.spared().contains(key));
    }

    /** Whether a floor or roof has fallen through here. */
    private boolean isHole(int x, int y, int z, double local) {
        return PartNoise.patches(x, y * 0.4, z, SPAN_PATCH, seed + 19) < 2.3 * local - 0.3;
    }

    /** How many blocks of a wall still stand in the column; corners hold out longest. */
    private double standing(int x, int z, double height, double local) {
        double spread = Math.min(0.55, 1.2 * local) * (1 - 1.2 * Math.max(0, local - 0.5));
        double left = 1.15 - 1.2 * Math.pow(local, 1.2) + (PartNoise.patches(x, 0, z, WALL_PATCH, seed + 23) - 0.5) * spread;
        boolean alongX = painted.containsKey(PartCanvas.key(x + 1, groundY, z)) || painted.containsKey(PartCanvas.key(x - 1, groundY, z));
        boolean alongZ = painted.containsKey(PartCanvas.key(x, groundY, z + 1)) || painted.containsKey(PartCanvas.key(x, groundY, z - 1));
        double share = Math.max(0, left + (alongX && alongZ ? CORNER_STRENGTH * (1 - local * local) : 0));
        double tallest = LOW_WALL * Math.pow((1 - local) / 0.2, 2);
        return Math.min(height * share, tallest) + (local < 0.1 ? 1 : PartNoise.hash(x, 0, z, seed + 17) - 0.5);
    }

    /** Glass, doors, furniture and the like, which go before the walls around them. */
    private boolean isDelicate(NativeBlockState state) {
        return delicate.computeIfAbsent(state, asked -> {
            String name = BlockForms.nameOf(asked);
            return !BlockForms.fillsBlock(asked) && !name.endsWith("_stairs") && !name.endsWith("_slab") && !name.endsWith("_wall");
        });
    }

    private void remove(long key) {
        NativeBlockState state = painted.remove(key);
        if (state == null) {
            return;
        }
        fallen.put(key, new RubblePile.Fallen(key, canvas.get(key), state));
        canvas.remove(key);
    }

    /** Takes away everything that no longer reaches the ground, and halves and hangings that lost what they belong to. */
    private void dropHanging() {
        int reach = (int) Math.round(STEP * (SHORTEST_REACH + (LONGEST_REACH - SHORTEST_REACH) * Math.pow(Math.max(0, 1 - decay * 1.6), 2)));
        boolean changed = true;
        while (changed) {
            Set<Long> held = held(reach);
            List<Long> loose = new ArrayList<>();
            for (Map.Entry<Long, NativeBlockState> block : painted.entrySet()) {
                if (!held.contains(block.getKey()) || !attachments.isWhole(block.getKey(), block.getValue()) || !attachments.isAttached(block.getKey(), block.getValue())) {
                    loose.add(block.getKey());
                }
            }
            loose.sort(Long::compare);
            loose.forEach(this::remove);
            changed = !loose.isEmpty();
        }
    }

    /**
     * What the ground carries: straight up a wall and along whatever is kept for free, and as far sideways, down or up a roof as the reach allows.
     * Blocks hold on by their faces; only the steps of a roof also rest on the edge of the step below, not the edging along them,
     * and those of a staircase on the edge of any block below.
     */
    private Set<Long> held(int reach) {
        Map<Long, Integer> costs = new HashMap<>();
        Map<Long, Integer> sideways = new HashMap<>();
        ArrayDeque<Long> open = new ArrayDeque<>();
        List<Long> feet = new ArrayList<>();
        for (long key : painted.keySet()) {
            if (PartCanvas.y(key) <= groundY) {
                feet.add(key);
            }
        }
        feet.sort(Long::compare);
        for (long key : feet) {
            costs.put(key, 0);
            open.add(key);
        }
        while (!open.isEmpty()) {
            long key = open.pollFirst();
            int cost = costs.get(key);
            if (isDelicate(painted.get(key)) && !isKept(key)) {
                continue;
            }
            for (int stepX = -1; stepX <= 1; stepX++) {
                for (int stepY = -1; stepY <= 1; stepY++) {
                    for (int stepZ = -1; stepZ <= 1; stepZ++) {
                        int apart = Math.abs(stepX) + Math.abs(stepY) + Math.abs(stepZ);
                        if (apart == 0 || apart == 3) {
                            continue;
                        }
                        boolean up = apart == 1 && stepY == 1;
                        long beside = PartCanvas.key(PartCanvas.x(key) + stepX, PartCanvas.y(key) + stepY, PartCanvas.z(key) + stepZ);
                        boolean climbs = apart == 2 && stepY == 1 && isStep(beside);
                        if (apart == 2 && !climbs && (stepY != 1 || !roofing.containsKey(key) || !painted.containsKey(beside) || !isRoof(beside))) {
                            continue;
                        }
                        int next = cost + (climbs ? ROOF_STEP : up ? roofing.containsKey(beside) ? ROOF_STEP : 0 : sideways.computeIfAbsent(beside, asked -> sideStep(asked, reach)));
                        if (next > reach || !painted.containsKey(beside) || costs.getOrDefault(beside, Integer.MAX_VALUE) <= next) {
                            continue;
                        }
                        costs.put(beside, next);
                        if (next == cost) {
                            open.addFirst(beside);
                        } else {
                            open.addLast(beside);
                        }
                    }
                }
            }
        }
        return costs.keySet();
    }

    /** What it costs to carry a block from its side or from above. */
    private int sideStep(long key, int reach) {
        if (isKept(key)) {
            return 0;
        }
        if (slopes.contains(key)) {
            return SLOPE_STEP;
        }
        if (!isThin(key)) {
            return STEP;
        }
        String axis = axisOfFrame(key);
        if (axis == null || axis.equals("y")) {
            return isUnder(corners, key) ? 0 : THIN_STEP;
        }
        BlockFace along = axis.equals("x") ? BlockFace.EAST : BlockFace.SOUTH;
        // A beam with both of its ends holds; a broken one keeps no more than a stub.
        return isCarried(key, axis, along) && isCarried(key, axis, along.opposite()) ? STEP : Math.max(THIN_STEP, reach);
    }

    /** Whether the beam still ends at another block in this direction. */
    private boolean isCarried(long key, String axis, BlockFace along) {
        long end = key;
        while (axis.equals(axisOfFrame(end))) {
            end = beside(end, along);
        }
        return painted.containsKey(end) && !isDelicate(painted.get(end));
    }

    /** Which way a log of the timber frame lies, or null when it is none. */
    private String axisOfFrame(long key) {
        PartCanvas.Cell cell = canvas.get(key);
        return cell != null && cell.role() == frame && painted.containsKey(key) ? ProceduralBlocks.propertyValue(painted.get(key), "axis") : null;
    }

    /** Whether the block is a step of a staircase. */
    private boolean isStep(long key) {
        BuildBlock block = canvas.built(key);
        return block != null && block.block() == null && BuildRole.FURNITURE.key().equals(block.role()) && painted.containsKey(key)
                && BlockForms.nameOf(painted.get(key)).endsWith("_stairs");
    }

    private boolean isRoof(long key) {
        PartCanvas.Cell cell = canvas.get(key);
        return cell != null && cell.role() == roof;
    }

    /** Whether few blocks touch this one, as in a beam or the last strip of a roof. */
    private boolean isThin(long key) {
        int touching = 0;
        for (int step = 0; step < 27; step++) {
            int stepX = step % 3 - 1;
            int stepY = step / 3 % 3 - 1;
            int stepZ = step / 9 - 1;
            int apart = Math.abs(stepX) + Math.abs(stepY) + Math.abs(stepZ);
            touching += (apart == 1 || apart == 2) && painted.containsKey(PartCanvas.key(PartCanvas.x(key) + stepX, PartCanvas.y(key) + stepY, PartCanvas.z(key) + stepZ)) ? 1 : 0;
        }
        return touching < 4;
    }

    /** Cuts blocks on broken edges to stairs that climb to a higher neighbour, or to slabs. */
    private void breakEdges() {
        List<Long> edges = new ArrayList<>();
        for (long key : fallen.keySet()) {
            long below = beside(key, BlockFace.DOWN);
            NativeBlockState state = painted.get(below);
            if (state != null && !holds(below) && BlockForms.fillsBlock(state) && canvas.built(below) != null && PartCanvas.y(below) >= groundY && !painted.containsKey(key)
                    && !isKeptBeam(below) && !canvas.spared().contains(below)) {
                edges.add(below);
            }
        }
        for (long key : edges) {
            double roll = PartNoise.hash(PartCanvas.x(key), PartCanvas.y(key), PartCanvas.z(key), seed + 29);
            BlockShape shape = null;
            for (BlockFace side : SIDES) {
                long above = PartCanvas.key(PartCanvas.x(key) + side.stepX(), PartCanvas.y(key) + 1, PartCanvas.z(key) + side.stepZ());
                if (roll < 0.55 && painted.containsKey(above) && painted.containsKey(beside(key, side))) {
                    shape = BlockShape.facing(BlockForm.STAIRS, side);
                    break;
                }
            }
            if (shape == null && roll > 0.72) {
                shape = BlockShape.of(BlockForm.SLAB);
            }
            NativeBlockState cut = shape == null ? null : BlockForms.shaped(blocks, painted.get(key), shape, null);
            if (cut != null && !BlockForms.nameOf(cut).equals(BlockForms.nameOf(painted.get(key))) && attachments.carriesOn(key, cut)) {
                painted.put(key, cut);
                canvas.build(key, new BuildBlock(canvas.built(key).role(), null, shape, null, null));
            }
        }
    }

    private boolean isKeptBeam(long key) {
        String axis = ProceduralBlocks.propertyValue(painted.get(key), "axis");
        return isKept(key) && axis != null && !axis.equals("y");
    }

    /** Cracks what still stands, and lets moss creep up from the ground, where the material has such blocks. */
    private void weather() {
        painted.replaceAll((key, state) -> {
            PartCanvas.Cell cell = canvas.get(key);
            if (cell == null || keep.contains(cell.role()) || canvas.built(key) == null || canvas.built(key).block() != null || isDelicate(state)) {
                return state;
            }
            int x = PartCanvas.x(key);
            int y = PartCanvas.y(key);
            int z = PartCanvas.z(key);
            double low = Math.max(0, 1 - (y - groundY) / 6D);
            if (PartNoise.patches(x, y, z, 3, seed + 31) < decay * (0.2 + 0.5 * low)) {
                return blocks.worn(state, BlockForms.Weathering.MOSSY);
            }
            return PartNoise.hash(x, y, z, seed + 37) < decay * 0.4 ? blocks.worn(state, BlockForms.Weathering.CRACKED) : state;
        });
    }

    private static long beside(long key, BlockFace face) {
        return Attachments.beside(key, face);
    }
}
