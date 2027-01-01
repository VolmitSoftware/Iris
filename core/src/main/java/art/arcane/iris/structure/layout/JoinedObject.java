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

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.ObjectDetails;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongConsumer;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** A baked object that a wall runs into, by the positions of its blocks in the world. */
final class JoinedObject {
    /** The distance to a block where there is none. */
    static final int NOTHING = Integer.MAX_VALUE;
    /** How far beside a door the wall around it is looked for. */
    private static final int JAMB = 4;

    private final PlacedStructurePiece stands;
    private final LayoutBounds plot;
    private final Long2ObjectMap<NativeBlockState> solid = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectMap<IrisBlockVector> doors = new Long2ObjectOpenHashMap<>();
    /** What the object keeps empty, and what it has that the wall can take the place of, such as vines. */
    private final Long2ObjectMap<IrisBlockVector> cleared = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectMap<IrisBlockVector> loose = new Long2ObjectOpenHashMap<>();
    private final List<IrisBlockVector> given = new ArrayList<>();
    private final List<IrisBlockVector> filled = new ArrayList<>();
    private final Long2ObjectMap<NativeBlockState> walled = new Long2ObjectOpenHashMap<>();

    /** Whether a door has to go for what lies on one side of it. */
    interface Hidden {
        boolean test(long door, int[] side);
    }

    /** @param stands null when nothing is left of the object */
    JoinedObject(@Nullable PlacedStructurePiece stands, LayoutBounds plot) {
        this.stands = stands;
        this.plot = plot;
        if (stands == null) {
            return;
        }
        stands.getObject().getBlocks().forEach((position, block) -> {
            long key = placed(position);
            if (!block.isSolid() || block.isLeaves() || block.isVineBlock()) {
                loose.put(key, position);
                return;
            }
            solid.put(key, block);
            if (isDoor(block)) {
                doors.put(key, position);
            }
        });
        if (stands.getObject().getDetails() != null) {
            stands.getObject().getDetails().cleared().forEach(position -> cleared.put(placed(position), position));
        }
    }

    static long beside(long block, int[] side) {
        return Masonry.key(Masonry.x(block) + side[0], Masonry.y(block), Masonry.z(block) + side[1]);
    }

    boolean isSolid(long block) {
        return solid.containsKey(block);
    }

    boolean isKeptClear(long block) {
        return cleared.containsKey(block);
    }

    void forEachSolid(LongConsumer visitor) {
        solid.keySet().forEach(visitor);
    }

    /** How many steps it takes from a position to the object's next solid block on that side of it. */
    int distance(long from, int[] side) {
        int steps = 1;
        for (long at = beside(from, side); plot.contains(Masonry.x(at), Masonry.z(at)); at = beside(at, side)) {
            if (isSolid(at)) {
                return steps;
            }
            steps++;
        }
        return NOTHING;
    }

    /** Leaves these positions to the wall. */
    void giveWay(LongOpenHashSet closed) {
        for (long block : closed) {
            if (loose.containsKey(block)) {
                given.add(loose.get(block));
            }
            if (cleared.containsKey(block)) {
                filled.add(cleared.get(block));
            }
        }
    }

    /** Closes doors with what stands beside them. */
    void wallUp(Hidden hidden) {
        for (long door : doors.keySet()) {
            for (int[] side : WallDrawing.SIDES) {
                NativeBlockState wall = hidden.test(door, side) ? wallBeside(door, new int[]{side[1], side[0]}) : null;
                if (wall != null) {
                    closeDoor(door, wall);
                }
            }
        }
    }

    /** Both halves of it, also when only one is hidden. */
    private void closeDoor(long door, NativeBlockState wall) {
        for (long half = door - 1; half <= door + 1; half++) {
            if (doors.containsKey(half)) {
                walled.putIfAbsent(half, wall);
            }
        }
    }

    private NativeBlockState wallBeside(long door, int[] along) {
        for (int away = 1; away <= JAMB; away++) {
            for (int turn = -1; turn <= 1; turn += 2) {
                NativeBlockState block = solid.get(beside(door, new int[]{along[0] * turn * away, along[1] * turn * away}));
                if (block != null && block.isOccluding() && block.key().indexOf('[') < 0) {
                    return block;
                }
            }
        }
        return null;
    }

    /** The object as it is now; the very same one when the wall took nothing from it. */
    @Nullable
    PlacedStructurePiece joined() {
        if (given.isEmpty() && filled.isEmpty() && walled.isEmpty()) {
            return stands;
        }
        IrisObject object = stands.getObject().copy();
        given.forEach(object.getBlocks()::remove);
        walled.forEach((door, wall) -> object.getBlocks().put(doors.get(door.longValue()), wall));
        ObjectDetails details = object.getDetails();
        if (!filled.isEmpty()) {
            LongOpenHashSet gone = new LongOpenHashSet();
            filled.forEach(position -> gone.add(placed(position)));
            object.setDetails(ObjectDetails.baked(details.origin(), details.fixtures(), details.cleared().stream().filter(position -> !gone.contains(placed(position))).toList(),
                    details.anchors(), details.shaped()));
        }
        return new PlacedStructurePiece(object, stands.getX(), stands.getY(), stands.getZ(), stands.getRotation(), stands.getMinX(), stands.getMinY(), stands.getMinZ(),
                stands.getMaxX(), stands.getMaxY(), stands.getMaxZ());
    }

    private static boolean isDoor(NativeBlockState block) {
        return block.key().contains("_door[");
    }

    private long placed(IrisBlockVector position) {
        IrisBlockVector turned = stands.getRotation().rotate(position.clone());
        return Masonry.key(stands.getX() + turned.getBlockX(), stands.getY() + turned.getBlockY(), stands.getZ() + turned.getBlockZ());
    }
}
