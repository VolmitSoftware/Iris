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

package art.arcane.iris.generation.procedural;

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.ObjectAnchor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Walks through a baked object the way a player would: steps of half a block up, stairs from their low side, ladders, two
 * blocks of headroom, and doors that open. Heights are in half blocks.
 */
final class BlockWalk {
    /** Blocks of walls, roofs and chimneys, and what stands as tall as they do. */
    private static final Pattern BUILT = Pattern.compile("minecraft:((wall|trim|roof|chimney|foundation|floor)_(block|stairs|slab)|bookshelf)");
    private static final int HEAD = 4;
    /** How far before an entrance someone comes from, and how far around the object the walk goes. */
    private static final int AWAY = 3;
    private static final int[][] SIDES = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};
    private static final List<String> SIDE_NAMES = List.of("north", "east", "south", "west");
    private static final Set<String> WORKSTATIONS = Stream.of("barrel", "blast_furnace", "brewing_stand", "cartography_table", "cauldron", "composter",
            "fletching_table", "grindstone", "lectern", "loom", "smithing_table", "smoker", "stonecutter").map(name -> "minecraft:" + name).collect(Collectors.toSet());

    /** What grows over a worn building without holding anybody up. */
    private static final Set<String> GROWTH = Set.of("minecraft:vine", "minecraft:glow_lichen", "minecraft:cobweb", "minecraft:short_grass", "minecraft:fern", "minecraft:dead_bush", "minecraft:snow");

    /** Blocks that leave part of their space open, whatever way they are turned. */
    private static final Pattern PARTIAL = Pattern.compile(".*(_fence|_gate|_wall|_pane|_bars|_carpet|_door|_trapdoor|_bed|chest|anvil|composter|cauldron|lectern|stonecutter"
            + "|grindstone|bell|campfire|[:_]lantern|torch|candle|cake|brewing_stand|ladder|scaffolding|chain|_banner|_sign|cobweb|_plate|_button|_leaves|_head|_skull|pot|vine|_rod"
            + "|lever|rail|snow|lichen|roots|_grass|fern|bush|:potted_.*|water|_moss)");
    private static final Pattern POST = Pattern.compile(".*(_fence|_wall|_pane|_bars|chain|_rod)");

    /** A height to stand at in a column, and what one stands on. */
    record Surface(int x, int height, int z, int side) {
        static final int ANY = -1;
    }

    private final Map<Long, String> blocks = new HashMap<>();
    private final Set<Long> cleared = new HashSet<>();
    private final Set<Long> holding = new HashSet<>();
    private final int groundY;
    private int minX = Integer.MAX_VALUE;
    private int minZ = Integer.MAX_VALUE;
    private int maxX = Integer.MIN_VALUE;
    private int maxZ = Integer.MIN_VALUE;
    private int minY = Integer.MAX_VALUE;
    private int maxY = Integer.MIN_VALUE;
    private final Set<Surface> reached = new HashSet<>();
    private int climb = 1;

    BlockWalk(IrisObject object) {
        object.getBlocks().forEach((position, state) -> {
            if (!state.isAir()) {
                blocks.put(key(position.getBlockX(), position.getBlockY(), position.getBlockZ()), state.key());
                minX = Math.min(minX, position.getBlockX());
                maxX = Math.max(maxX, position.getBlockX());
                minY = Math.min(minY, position.getBlockY());
                maxY = Math.max(maxY, position.getBlockY());
                minZ = Math.min(minZ, position.getBlockZ());
                maxZ = Math.max(maxZ, position.getBlockZ());
            }
        });
        for (IrisBlockVector position : object.getDetails().cleared()) {
            cleared.add(key(position.getBlockX(), position.getBlockY(), position.getBlockZ()));
        }
        object.getDetails().fixtures().forEach((position, fixture) -> {
            if (!fixture.loot().isEmpty()) {
                holding.add(key(position.getBlockX(), position.getBlockY(), position.getBlockZ()));
            }
        });
        groundY = object.getDetails().origin().getBlockY();
        maxY = Math.max(maxY, groundY);
    }

    int firstZ() {
        return minZ;
    }

    int lastZ() {
        return maxZ;
    }

    double middleZ() {
        return (minZ + maxZ) / 2D;
    }

    int groundY() {
        return groundY;
    }

    int height() {
        return maxY - groundY + 1;
    }

    Map<Long, String> blocks() {
        return blocks;
    }

    /** Lets the walk jump up whole blocks too, as over rubble. */
    BlockWalk jumping() {
        climb = 2;
        return this;
    }

    /** Walks everywhere that can be reached from the anchor, on the terrain around the object too. */
    BlockWalk from(ObjectAnchor anchor) {
        return walk(anchor, 0, null);
    }

    /** Walks up to an entrance from a few blocks before it, and on to everywhere that can be reached. */
    BlockWalk fromOutside(ObjectAnchor entrance) {
        return walk(entrance, AWAY, null);
    }

    /** Walks from a few blocks before an entrance straight on, without ever stepping aside. */
    BlockWalk straightIn(ObjectAnchor entrance) {
        return walk(entrance, AWAY, entrance.facing().opposite());
    }

    /** @param ahead the only way to walk; null for every way */
    private BlockWalk walk(ObjectAnchor anchor, int before, BlockFace ahead) {
        int x = anchor.position().getBlockX() + anchor.facing().stepX() * before;
        int z = anchor.position().getBlockZ() + anchor.facing().stepZ() * before;
        ArrayDeque<Surface> open = new ArrayDeque<>();
        for (Surface surface : surfaces(x, z)) {
            if (surface.height() == 2 * groundY) {
                open.add(surface);
                reached.add(surface);
            }
        }
        while (!open.isEmpty()) {
            Surface at = open.poll();
            for (Surface other : surfaces(at.x(), at.z())) {
                boolean sameStair = Math.abs(other.height() - at.height()) == 1 && at.side() != Surface.ANY && other.side() != Surface.ANY;
                boolean ladder = isLadder(at.x(), at.height(), at.z()) && Math.abs(other.height() - at.height()) <= 2;
                if ((sameStair || ladder) && reached.add(other)) {
                    open.add(other);
                }
            }
            for (int side = 0; side < SIDES.length; side++) {
                int nextX = at.x() + SIDES[side][0];
                int nextZ = at.z() + SIDES[side][1];
                boolean aside = ahead != null && (SIDES[side][0] != ahead.stepX() || SIDES[side][1] != ahead.stepZ());
                if (aside || nextX < minX - AWAY || nextX > maxX + AWAY || nextZ < minZ - AWAY || nextZ > maxZ + AWAY || !leaves(at, side)) {
                    continue;
                }
                for (Surface next : surfaces(nextX, nextZ)) {
                    int up = next.height() - at.height();
                    if (up <= climb && up >= -2 && leaves(next, (side + 2) % 4) && reached.add(next)) {
                        open.add(next);
                    }
                }
            }
        }
        return this;
    }

    /** Whether a half of a stair block is open toward the side: its low half not to the tall side, its high half not to the low one. */
    private boolean leaves(Surface surface, int side) {
        if (surface.side() == Surface.ANY) {
            return true;
        }
        boolean high = surface.height() % 2 == 0;
        return high ? side != (surface.side() + 2) % 4 : side != surface.side();
    }

    private boolean isLadder(int x, int height, int z) {
        return name(x, Math.floorDiv(height, 2), z).endsWith("ladder") || name(x, Math.floorDiv(height, 2) - 1, z).endsWith("ladder");
    }

    /** Every open spot on a floor inside the object that nobody can get to. The space under stairs is not meant to be entered. */
    List<Surface> cutOff() {
        List<Surface> missed = new ArrayList<>();
        for (long position : cleared) {
            int x = x(position);
            int y = y(position);
            int z = z(position);
            if (!isFloor(x, y - 1, z) || isUnderStairs(x, y, z)) {
                continue;
            }
            for (Surface surface : surfaces(x, z)) {
                if (surface.height() == 2 * y && !reached.contains(surface)) {
                    missed.add(surface);
                }
            }
        }
        return missed;
    }

    private boolean isUnderStairs(int x, int y, int z) {
        for (int above = y + 1; above < y + 5; above++) {
            if (blocks.containsKey(key(x, above, z))) {
                return name(x, above, z).endsWith("_stairs");
            }
        }
        return false;
    }

    /** Whether a spot was kept empty for a room, a staircase or the way in. */
    boolean isCleared(long key) {
        return cleared.contains(key);
    }

    /** Whether a spot was cleared over a floor of the building. */
    boolean isInside(long key) {
        return cleared.contains(key) && name(x(key), y(key) - 1, z(key)).endsWith("floor_block");
    }

    /** Whether the first floor above the ground in a column, up to two blocks high, is one of the building's. */
    boolean isRoom(int x, int z) {
        for (int y = groundY; y <= groundY + 2; y++) {
            if (isInside(key(x, y, z))) {
                return true;
            }
        }
        return false;
    }

    /** Every empty position that air from outside gets to, through faces of blocks only. */
    Set<Long> outsideAir() {
        Set<Long> outside = new HashSet<>();
        ArrayDeque<Long> open = new ArrayDeque<>();
        long start = key(minX - 1, maxY + 1, minZ - 1);
        outside.add(start);
        open.add(start);
        while (!open.isEmpty()) {
            long at = open.poll();
            for (BlockFace face : BlockFace.values()) {
                int x = x(at) + face.stepX();
                int y = y(at) + face.stepY();
                int z = z(at) + face.stepZ();
                long next = key(x, y, z);
                boolean near = x >= minX - 1 && x <= maxX + 1 && z >= minZ - 1 && z <= maxZ + 1 && y >= groundY && y <= maxY + 1;
                if (near && !blocks.containsKey(next) && outside.add(next)) {
                    open.add(next);
                }
            }
        }
        return outside;
    }

    private boolean isFloor(int x, int y, int z) {
        String name = name(x, y, z);
        return name.endsWith("floor_block") || name.endsWith("foundation_block");
    }

    Set<Surface> reached() {
        return reached;
    }

    /** The workstations, and what holds loot, that nobody can stand next to, and the beds without a free spot on the floor beside them. */
    List<String> outOfReach() {
        List<String> missed = new ArrayList<>();
        blocks.forEach((position, state) -> {
            boolean bed = state.contains("part=head");
            if (!bed && !WORKSTATIONS.contains(nameOf(state)) && !holding.contains(position)) {
                return;
            }
            int x = x(position);
            int y = y(position);
            int z = z(position);
            int[] foot = bed ? SIDES[(SIDE_NAMES.indexOf(facing(state)) + 2) % 4] : new int[2];
            boolean near = bed ? hasFloorBeside(x, y, z) || hasFloorBeside(x + foot[0], y, z + foot[1]) : isBeside(x, y, z);
            if (!near) {
                missed.add(nameOf(state) + " at " + x + " " + y + " " + z);
            }
        });
        missed.sort(null);
        return missed;
    }

    /** Windows with part of the building right before or behind the glass. */
    List<String> blindWindows() {
        List<String> blind = new ArrayList<>();
        blocks.forEach((position, state) -> {
            if (nameOf(state).endsWith("glass_pane")) {
                List<String> closed = Arrays.stream(SIDES).map(side -> name(x(position) + side[0], y(position), z(position) + side[1]))
                        .filter(beside -> beside.endsWith("glass_pane") || BUILT.matcher(beside).matches()).toList();
                if (closed.size() > 2) {
                    blind.add("window at " + x(position) + " " + (y(position) - groundY) + " " + z(position) + " between " + closed);
                }
            }
        });
        blind.sort(null);
        return blind;
    }

    /** Window panes without a block to join on both sides. */
    List<String> unframedPanes() {
        return blocks.entrySet().stream().filter(block -> nameOf(block.getValue()).endsWith("glass_pane"))
                .filter(block -> !(block.getValue().contains("north=true") && block.getValue().contains("south=true") || block.getValue().contains("east=true") && block.getValue().contains("west=true")))
                .map(block -> "pane at " + spot(block.getKey()) + " between " + Arrays.stream(SIDES).map(side -> blocks.getOrDefault(beside(block.getKey(), side[0], 0, side[1]), "air")).toList()).sorted().toList();
    }

    /** Panes with a whole block right before or behind them. */
    List<String> blockedPanes() {
        return blocks.entrySet().stream().filter(block -> nameOf(block.getValue()).endsWith("glass_pane")).filter(block -> {
            boolean eastWest = block.getValue().contains("east=true") && block.getValue().contains("west=true");
            boolean northSouth = block.getValue().contains("north=true") && block.getValue().contains("south=true");
            return eastWest != northSouth && Stream.of(0, 2).map(side -> SIDES[eastWest ? side : side + 1])
                    .anyMatch(side -> isWhole(blocks.getOrDefault(beside(block.getKey(), side[0], 0, side[1]), ""), "side"));
        }).map(block -> "pane at " + spot(block.getKey())).sorted().toList();
    }

    /** Doors with no floor on either side. */
    List<String> doorsWithoutFloor() {
        return doors().filter(door -> y(door) > groundY && ways(door).noneMatch(way -> blocks.containsKey(beside(way, 0, -1, 0))))
                .map(door -> "door at " + spot(door)).sorted().toList();
    }

    /** Doors with a block that is not only grown over them in the way on either side. */
    List<String> blockedDoors() {
        return doors().filter(door -> ways(door).flatMap(way -> Stream.of(way, beside(way, 0, 1, 0))).map(way -> nameOf(blocks.getOrDefault(way, "minecraft:vine")))
                .anyMatch(name -> !GROWTH.contains(name) && !name.endsWith("carpet"))).map(door -> "door at " + spot(door)).sorted().toList();
    }

    /** The lower halves of the doors. */
    private Stream<Long> doors() {
        return blocks.entrySet().stream().filter(block -> nameOf(block.getValue()).endsWith("_door") && block.getValue().contains("half=lower")).map(Map.Entry::getKey);
    }

    /** The spots before and behind a door. */
    private Stream<Long> ways(long door) {
        int side = SIDE_NAMES.indexOf(facing(blocks.get(door)));
        return Stream.of(side, (side + 2) % 4).map(way -> beside(door, SIDES[way][0], 0, SIDES[way][1]));
    }

    /** Lanterns, torches, candles and the like that the game would drop, as nothing holds them where they need it. */
    List<String> unheld() {
        return blocks.entrySet().stream().filter(block -> !isHeld(block.getKey(), block.getValue()))
                .map(block -> nameOf(block.getValue()) + " at " + spot(block.getKey()) + " " + block.getValue().replaceAll(".*(facing=\\w+|hanging=\\w+).*", "$1")
                        + " over " + name(x(block.getKey()), y(block.getKey()) - 1, z(block.getKey())) + " under " + name(x(block.getKey()), y(block.getKey()) + 1, z(block.getKey())))
                .sorted().toList();
    }

    private boolean isHeld(long key, String state) {
        String name = nameOf(state);
        if (name.endsWith("wall_torch") || name.endsWith(":ladder")) {
            int[] out = SIDES[SIDE_NAMES.indexOf(facing(state))];
            return isWhole(blocks.getOrDefault(beside(key, -out[0], 0, -out[1]), ""), facing(state));
        }
        if (!name.endsWith("torch") && !name.endsWith(":lantern") && !name.endsWith("soul_lantern") && !name.endsWith("candle") && !name.endsWith(":bell")) {
            return true;
        }
        boolean hangs = state.contains("hanging=true") || state.contains("attachment=ceiling");
        String holder = blocks.getOrDefault(beside(key, 0, hangs ? 1 : -1, 0), "");
        return !hangs && y(key) <= groundY || isWhole(holder, hangs ? "down" : "up") || POST.matcher(nameOf(holder)).matches() && !holder.contains("axis=x") && !holder.contains("axis=z");
    }

    /** Whether a side of a block is whole: "up", "down" or the name of one to the side. */
    private static boolean isWhole(String state, String side) {
        String name = nameOf(state);
        if (name.endsWith("_slab")) {
            return state.contains("type=double") || state.contains("type=top") && side.equals("up") || state.contains("type=bottom") && side.equals("down");
        }
        if (name.endsWith("_stairs")) {
            return state.contains("half=top") && side.equals("up") || state.contains("half=bottom") && side.equals("down") || side.equals(facing(state)) && !state.contains("shape=outer");
        }
        return !name.isEmpty() && !PARTIAL.matcher(name).matches();
    }

    private static long beside(long key, int x, int y, int z) {
        return key(x(key) + x, y(key) + y, z(key) + z);
    }

    /** Where a block is, with its height above the ground. */
    private String spot(long key) {
        return x(key) + " " + (y(key) - groundY) + " " + z(key);
    }

    /** Whether there is an open block of floor beside a block that people get to; a doorway is none. */
    private boolean hasFloorBeside(int x, int y, int z) {
        for (int[] side : SIDES) {
            String name = name(x + side[0], y, z + side[1]);
            if ((name.isEmpty() || name.endsWith("_carpet") || GROWTH.contains(name)) && reached.contains(new Surface(x + side[0], 2 * y, z + side[1], Surface.ANY))) {
                return true;
            }
        }
        return false;
    }

    /** Whether someone can stand beside a block, at its height or one block off. */
    private boolean isBeside(int x, int y, int z) {
        for (int[] side : SIDES) {
            for (Surface surface : surfaces(x + side[0], z + side[1])) {
                if (Math.abs(surface.height() - 2 * y) <= 2 && reached.contains(surface)) {
                    return true;
                }
            }
        }
        return false;
    }

    private List<Surface> surfaces(int x, int z) {
        List<Surface> surfaces = new ArrayList<>();
        for (int y = Math.min(minY, groundY); y <= maxY + 1; y++) {
            String state = blocks.getOrDefault(key(x, y, z), "");
            if (state.contains("ladder")) {
                surfaces.add(new Surface(x, 2 * y, z, Surface.ANY));
                surfaces.add(new Surface(x, 2 * y + 2, z, Surface.ANY));
            } else if (state.contains("_stairs") && state.contains("half=bottom")) {
                int tall = tallSide(state);
                if (isOpen(x, 2 * y + 2, z)) {
                    surfaces.add(new Surface(x, 2 * y + 1, z, tall));
                    surfaces.add(new Surface(x, 2 * y + 2, z, tall));
                }
            } else if (state.contains("_slab") && state.contains("type=bottom")) {
                if (isOpen(x, 2 * y + 1, z)) {
                    surfaces.add(new Surface(x, 2 * y + 1, z, Surface.ANY));
                }
            } else if (blocks(x, 2 * y - 1, z) && isOpen(x, 2 * y, z) && !blocks.getOrDefault(key(x, y - 1, z), "").contains("half=bottom")
                    || y == groundY && !blocks.containsKey(key(x, y - 1, z)) && !cleared.contains(key(x, y - 1, z)) && isOpen(x, 2 * y, z)) {
                surfaces.add(new Surface(x, 2 * y, z, Surface.ANY));
            }
        }
        return surfaces;
    }

    private boolean isOpen(int x, int height, int z) {
        for (int half = height; half < height + HEAD; half++) {
            if (blocks(x, half, z)) {
                return false;
            }
        }
        return true;
    }

    /** Whether something in this half of a block is in the way. */
    private boolean blocks(int x, int half, int z) {
        String state = blocks.get(key(x, Math.floorDiv(half, 2), z));
        if (state == null) {
            return false;
        }
        String name = nameOf(state);
        if (name.endsWith("_door") || name.endsWith("carpet") || name.endsWith("torch") || name.endsWith("_pressure_plate") || name.endsWith("ladder")
                || name.endsWith("_button") || GROWTH.contains(name) || name.endsWith("_trapdoor") && state.contains("open=true")) {
            return false;
        }
        if (name.endsWith("_slab") && !state.contains("double")) {
            return Math.floorMod(half, 2) == (state.contains("type=top") ? 1 : 0);
        }
        return true;
    }

    private static int tallSide(String state) {
        return SIDE_NAMES.indexOf(facing(state));
    }

    static String facing(String state) {
        int from = state.indexOf("facing=") + "facing=".length();
        return state.substring(from).split("[],]")[0];
    }

    String name(int x, int y, int z) {
        return nameOf(blocks.getOrDefault(key(x, y, z), ""));
    }

    static String nameOf(String state) {
        int bracket = state.indexOf('[');
        return bracket < 0 ? state : state.substring(0, bracket);
    }

    static long key(int x, int y, int z) {
        return (x & 0x1FFFFFL) | (y & 0x1FFFFFL) << 21 | (z & 0x1FFFFFL) << 42;
    }

    static int x(long key) {
        return signed(key);
    }

    static int y(long key) {
        return signed(key >>> 21);
    }

    static int z(long key) {
        return signed(key >>> 42);
    }

    private static int signed(long value) {
        return (int) (value & 0x1FFFFFL) << 11 >> 11;
    }
}
