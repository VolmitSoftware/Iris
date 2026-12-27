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
import art.arcane.iris.generation.procedural.ProceduralBlocks;
import art.arcane.iris.generation.procedural.built.BlockForms;
import art.arcane.iris.generation.procedural.built.BuildRole;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.Arrays;
import java.util.List;
import java.util.function.LongFunction;
import java.util.function.Predicate;

/** What every block of a wearing object needs besides the ground: its other half, its frame, its door or what it is fixed to. */
final class Attachments {
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
    private static final List<BlockFace> ALONG = List.of(BlockFace.EAST, BlockFace.SOUTH);
    /** Name endings of blocks that always hang. */
    private static final List<String> HANGING = List.of("hanging_roots", "hanging_moss", "spore_blossom", "weeping_vines", "weeping_vines_plant", "cave_vines", "cave_vines_plant");

    private final PartCanvas canvas;
    private final Long2ObjectMap<NativeBlockState> painted;
    private final Long2ObjectMap<RubblePile.Fallen> fallen;
    private final int groundY;
    private final Predicate<NativeBlockState> delicate;
    private final int chimney;
    private final int frame;

    /**
     * @param fallen   what has been taken away so far
     * @param delicate whether a block is glass, a door, furniture and the like, which carries nothing
     */
    Attachments(PartCanvas canvas, Long2ObjectMap<NativeBlockState> painted, Long2ObjectMap<RubblePile.Fallen> fallen, int groundY, Predicate<NativeBlockState> delicate) {
        this.canvas = canvas;
        this.painted = painted;
        this.fallen = fallen;
        this.groundY = groundY;
        this.delicate = delicate;
        chimney = canvas.role(BuildRole.CHIMNEY.key());
        frame = canvas.role(BuildRole.FRAME.key());
    }

    /** Whether a door, bed or tall plant still has its other half. */
    boolean isWhole(long key, NativeBlockState state) {
        String half = ProceduralBlocks.propertyValue(state, "half");
        String part = ProceduralBlocks.propertyValue(state, "part");
        long other;
        if ("upper".equals(half) || "lower".equals(half)) {
            other = beside(key, "upper".equals(half) ? BlockFace.DOWN : BlockFace.UP);
        } else if (part != null && facing(state) != null) {
            other = beside(key, "head".equals(part) ? facing(state).opposite() : facing(state));
        } else {
            return true;
        }
        NativeBlockState beside = painted.get(other);
        return beside != null && BlockForms.nameOf(beside).equals(BlockForms.nameOf(state));
    }

    /** Whether something that stands on, hangs from, sticks to or belongs to other blocks still has them. */
    boolean isAttached(long key, NativeBlockState state) {
        boolean besides = Arrays.stream(SIDES).anyMatch(side -> painted.containsKey(beside(key, side)));
        PartCanvas.Cell cell = canvas.get(key);
        if (!delicate.test(state)) {
            return cell == null || PartCanvas.y(key) <= groundY || painted.containsKey(beside(key, BlockFace.DOWN))
                    || (besides || cell.role() != frame) && (cell.role() != chimney || !hasLostItsFooting(key));
        }
        String name = BlockForms.nameOf(state);
        if (isHanging(state)) {
            return isHeldFrom(key, state, BlockFace.UP) && !hangsBesideAFallenDoor(key);
        }
        if (isOnWall(state)) {
            return isHeldFrom(key, state, facing(state).opposite());
        }
        if (isBellOnWall(state)) {
            return isHeldFrom(key, state, facing(state));
        }
        if (isGlass(state)) {
            return painted.containsKey(beside(key, BlockFace.UP)) && ALONG.stream().filter(along -> isFramed(key, along, this::stood)).findFirst()
                    .map(along -> isFramed(key, along, painted::get)).orElse(besides);
        }
        if (isDoor(state) && facing(state) != null) {
            return isHungIn(key, facing(state)) && ("upper".equals(ProceduralBlocks.propertyValue(state, "half")) || hasFloor(key, facing(state)));
        }
        if (name.endsWith("_bars")) {
            return besides;
        }
        if (name.endsWith("_fence") && hasLostWhatWasUnderIt(key)) {
            return false;
        }
        boolean fastened = name.endsWith("_trapdoor") || name.endsWith("_fence") || name.endsWith("_leaves");
        return fastened || "upper".equals(ProceduralBlocks.propertyValue(state, "half")) || PartCanvas.y(key) <= groundY || isHeldFrom(key, state, BlockFace.DOWN);
    }

    /** Whether the glass and whatever else is fixed to the sides of a block hold on when the block is cut down to another state. */
    boolean carriesOn(long key, NativeBlockState cut) {
        return Arrays.stream(SIDES).noneMatch(side -> {
            NativeBlockState beside = painted.get(beside(key, side));
            return beside != null && (isGlass(beside) || isOnWall(beside) && facing(beside) == side && !Fastening.holds(beside, cut, side));
        });
    }

    /** The spots before and behind doors and windows where a heap this tall would stand in the way. */
    LongOpenHashSet openings(int height) {
        LongOpenHashSet openings = new LongOpenHashSet();
        for (Long2ObjectMap.Entry<NativeBlockState> block : painted.long2ObjectEntrySet()) {
            long key = block.getLongKey();
            NativeBlockState state = block.getValue();
            boolean door = isDoor(state) && facing(state) != null;
            if (!door && !isGlass(state)) {
                continue;
            }
            for (BlockFace side : SIDES) {
                if (door ? side == facing(state) || side == facing(state).opposite() : !isFramed(key, side, painted::get)) {
                    for (int down = 0; down < height; down++) {
                        openings.add(PartCanvas.key(PartCanvas.x(key) + side.stepX(), PartCanvas.y(key) - down, PartCanvas.z(key) + side.stepZ()));
                    }
                }
            }
        }
        return openings;
    }

    private boolean isHeldFrom(long key, NativeBlockState state, BlockFace side) {
        NativeBlockState holder = painted.get(beside(key, side));
        return holder != null && Fastening.holds(state, holder, side.opposite());
    }

    /** Whether a door still has the wall on both of its sides. */
    private boolean isHungIn(long key, BlockFace facing) {
        return painted.containsKey(beside(key, facing.turned(1))) && painted.containsKey(beside(key, facing.turned(3)));
    }

    /** Whether there is floor before a door or behind it. */
    private boolean hasFloor(long key, BlockFace facing) {
        long below = beside(key, BlockFace.DOWN);
        return PartCanvas.y(key) <= groundY || painted.containsKey(beside(below, facing)) || painted.containsKey(beside(below, facing.opposite()));
    }

    /** Whether the door this lantern was a light for has fallen. */
    private boolean hangsBesideAFallenDoor(long key) {
        boolean fell = false;
        for (BlockFace side : SIDES) {
            long door = beside(beside(key, side), side.turned(1));
            if (painted.containsKey(door) && isDoor(painted.get(door))) {
                return false;
            }
            fell |= fallen.containsKey(door) && isDoor(fallen.get(door).state());
        }
        return fell;
    }

    /** Whether this is the arm in the air that a fallen lantern hung on, or the rest of a post without its foot. */
    private boolean hasLostWhatWasUnderIt(long key) {
        long below = beside(key, BlockFace.DOWN);
        return fallen.containsKey(below) && !painted.containsKey(below)
                && (isHanging(fallen.get(below).state()) || BlockForms.nameOf(fallen.get(below).state()).endsWith("_fence"));
    }

    private static boolean isHanging(NativeBlockState state) {
        return "true".equals(ProceduralBlocks.propertyValue(state, "hanging")) || "ceiling".equals(ProceduralBlocks.propertyValue(state, "attachment"))
                || "down".equals(ProceduralBlocks.propertyValue(state, "vertical_direction")) || HANGING.stream().anyMatch(BlockForms.nameOf(state)::endsWith);
    }

    /** A bell faces the wall that holds it. */
    private static boolean isBellOnWall(NativeBlockState state) {
        String attachment = ProceduralBlocks.propertyValue(state, "attachment");
        return attachment != null && attachment.endsWith("_wall") && facing(state) != null;
    }

    /** Whether a pane has glass or the end of a wall on both sides. */
    private boolean isFramed(long key, BlockFace along, LongFunction<NativeBlockState> blocks) {
        return isFrame(blocks.apply(beside(key, along))) && isFrame(blocks.apply(beside(key, along.opposite())));
    }

    private boolean isFrame(NativeBlockState state) {
        return state != null && (isGlass(state) || !delicate.test(state));
    }

    /** Whether a block of a chimney now reaches out over nothing, though something carried it before. */
    private boolean hasLostItsFooting(long key) {
        return !isFooted(key, painted::get) && isFooted(key, this::stood);
    }

    /** Whether a block stands on another, or lies in a row that does so on both sides of it. */
    private boolean isFooted(long key, LongFunction<NativeBlockState> blocks) {
        return isMasonry(blocks.apply(beside(key, BlockFace.DOWN)))
                || ALONG.stream().anyMatch(along -> isFootedToward(key, along, blocks) && isFootedToward(key, along.opposite(), blocks));
    }

    private boolean isFootedToward(long key, BlockFace side, LongFunction<NativeBlockState> blocks) {
        long next = beside(key, side);
        while (isMasonry(blocks.apply(next)) && !isMasonry(blocks.apply(beside(next, BlockFace.DOWN)))) {
            next = beside(next, side);
        }
        return isMasonry(blocks.apply(next));
    }

    private boolean isMasonry(NativeBlockState state) {
        return state != null && !delicate.test(state);
    }

    /** What was at the spot before anything fell. */
    private NativeBlockState stood(long key) {
        RubblePile.Fallen block = fallen.get(key);
        return block == null ? painted.get(key) : block.state();
    }

    private static boolean isOnWall(NativeBlockState state) {
        String name = BlockForms.nameOf(state);
        return facing(state) != null && (name.contains("wall_") || name.endsWith("ladder") || name.endsWith("tripwire_hook"));
    }

    private static boolean isDoor(NativeBlockState state) {
        return BlockForms.nameOf(state).endsWith("_door");
    }

    private static boolean isGlass(NativeBlockState state) {
        String name = BlockForms.nameOf(state);
        return name.endsWith("glass_pane") || name.endsWith("glass");
    }

    static BlockFace facing(NativeBlockState state) {
        String facing = ProceduralBlocks.propertyValue(state, "facing");
        for (BlockFace side : SIDES) {
            if (side.key().equals(facing)) {
                return side;
            }
        }
        return null;
    }

    static long beside(long key, BlockFace face) {
        return PartCanvas.key(PartCanvas.x(key) + face.stepX(), PartCanvas.y(key) + face.stepY(), PartCanvas.z(key) + face.stepZ());
    }
}
