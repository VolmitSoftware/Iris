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
import art.arcane.iris.generation.procedural.part.PartNoise;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import java.util.EnumMap;
import java.util.Map;

/** A room where the plan put it: one the dungeon builds itself, or an object of the pack. */
final class DungeonRoom {
    private static final long SEED_X = 341_873_128_712L;
    private static final long SEED_Z = 132_897_987_541L;

    private final IrisDungeonRoom design;
    private final PieceDraw.Option object;
    private final LayoutBounds walls;
    private final int originX;
    private final int originZ;
    private final int floor;
    private final int height;
    private final int depth;
    private final BlockFace ahead;
    private final boolean end;
    private final double zone;
    private final Map<BlockFace, DungeonLink> doors = new EnumMap<>(BlockFace.class);
    /** Where people may come in, by the side: the doors, and the sides that may open into a cave. */
    private final Map<BlockFace, Spread> ways = new EnumMap<>(BlockFace.class);
    private DungeonFloor plan;
    private boolean secret;

    private DungeonRoom(IrisDungeonRoom design, PieceDraw.Option object, LayoutBounds walls, int originX, int originZ, int floor, int height, int depth,
                        BlockFace ahead, boolean end, double zone) {
        this.design = design;
        this.object = object;
        this.walls = walls;
        this.originX = originX;
        this.originZ = originZ;
        this.floor = floor;
        this.height = height;
        this.depth = depth;
        this.ahead = ahead;
        this.end = end;
        this.zone = zone;
    }

    /**
     * A room built from the theme, entered at a column.
     *
     * @param x      the last column of the corridor, right before the wall
     * @param ahead  the way one walks in
     * @param size   the width and length between the walls
     * @param depth  how far its basin may go down under the floor, 0 for none
     * @param spread how the corridor lies around its middle line
     */
    static DungeonRoom built(IrisDungeonRoom design, int[] size, int height, int depth, int x, int z, int floor, BlockFace ahead, Spread spread, boolean end, double zone) {
        return new DungeonRoom(design, null, bounds(x, z, size[0] + 2, size[1] + 2, ahead, spread), 0, 0, floor, height, depth, ahead, end, zone);
    }

    static DungeonRoom object(PieceDraw.Option object, int x, int z, int floor, BlockFace ahead, Spread spread, boolean end, double zone) {
        PieceSize size = object.size();
        LayoutBounds walls = bounds(x, z, size.width(), size.depth(), ahead, spread);
        LayoutBounds around = size.footprint(0, 0, ahead.opposite());
        return new DungeonRoom(null, object, walls, walls.minX() - around.minX(), walls.minZ() - around.minZ(), floor,
                Math.max(1, size.height() - object.entry().getSink()), 0, ahead, end, zone);
    }

    private static LayoutBounds bounds(int x, int z, int width, int length, BlockFace ahead, Spread spread) {
        int sideways = -Math.floorDiv(width - 1 + spread.low() - spread.high(), 2);
        int fromX = ahead.stepX() == 0 ? x + sideways : x + (ahead.stepX() > 0 ? 1 : -length);
        int fromZ = ahead.stepZ() == 0 ? z + sideways : z + (ahead.stepZ() > 0 ? 1 : -length);
        return new LayoutBounds(fromX, fromZ, fromX + (ahead.stepX() == 0 ? width : length) - 1, fromZ + (ahead.stepZ() == 0 ? width : length) - 1);
    }

    /** The first column outside the wall on a side, in line with the middle of the room. */
    int doorX(BlockFace side, Spread spread) {
        return side.stepX() > 0 ? walls.maxX() + 1 : side.stepX() < 0 ? walls.minX() - 1
                : Math.floorDiv(walls.minX() + walls.maxX() + spread.low() - spread.high(), 2);
    }

    int doorZ(BlockFace side, Spread spread) {
        return side.stepZ() > 0 ? walls.maxZ() + 1 : side.stepZ() < 0 ? walls.minZ() - 1
                : Math.floorDiv(walls.minZ() + walls.maxZ() + spread.low() - spread.high(), 2);
    }

    /** Everything the room takes, with its walls, floor and ceiling. */
    LayoutBox box() {
        if (object != null) {
            int bottom = floor + 1 - object.entry().getSink();
            return new LayoutBox(walls, Math.min(floor, bottom - object.size().below()), bottom + object.size().height() - 1);
        }
        return new LayoutBox(design.isRough() ? walls.grown(1) : walls, floor - depth, floor + height + (design.isRough() ? 2 : 1));
    }

    /** What stands on its floor; only for a room built from the theme. */
    DungeonFloor plan(DungeonSetting set) {
        if (plan == null) {
            plan = DungeonFloor.of(this, set);
        }
        return plan;
    }

    boolean isBuilt() {
        return design != null;
    }

    boolean isRough() {
        return design != null && design.isRough();
    }

    boolean isEnd() {
        return end;
    }

    /** Whether its only door is walled up. */
    boolean isSecret() {
        return secret;
    }

    void hide() {
        secret = true;
    }

    IrisDungeonRoom design() {
        return design;
    }

    PieceDraw.Option object() {
        return object;
    }

    /** The columns it takes, its walls included. */
    LayoutBounds walls() {
        return walls;
    }

    int originX() {
        return originX;
    }

    int originZ() {
        return originZ;
    }

    /** The world height of its floor blocks; one stands one higher. */
    int floor() {
        return floor;
    }

    int height() {
        return height;
    }

    /** How many blocks its basin may be deep; 0 when it has none. */
    int depth() {
        return depth;
    }

    BlockFace ahead() {
        return ahead;
    }

    /** How deep into the dungeon it is, from the entrance (0) to the end room (1). */
    double zone() {
        return zone;
    }

    /** Seeds what is uneven about it: the same for the same place in the same site. */
    long seed(long site) {
        return PartNoise.mix(PartNoise.mix(site + walls.minX() * SEED_X) + walls.minZ() * SEED_Z) + floor;
    }

    /** How high the highest of its doors is. */
    int doorHeight() {
        return doors.values().stream().mapToInt(link -> Math.min(link.height(), height)).max().orElse(0);
    }

    /** Whether a corridor may start or end at the side: a raised or rounded far end has none. */
    boolean takesDoor(BlockFace side) {
        return design == null || side != ahead || design.getShape() != DungeonRoomShape.APSE && (design.getDais() == null || design.getDais() == 0);
    }

    Map<BlockFace, DungeonLink> doors() {
        return doors;
    }

    void door(BlockFace side, DungeonLink link) {
        doors.put(side, link);
        ways.put(side, link.spread());
    }

    /** Keeps the floor before a side free that has no door but may be opened once the caves are known. */
    void mayOpen(BlockFace side, Spread spread) {
        ways.put(side, spread);
    }

    Map<BlockFace, Spread> ways() {
        return ways;
    }
}
