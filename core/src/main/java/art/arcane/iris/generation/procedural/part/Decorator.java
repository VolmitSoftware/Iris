/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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
import art.arcane.iris.generation.procedural.built.BlockForms;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.structure.object.ObjectFixture;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.math.RNG;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Places decorations against the painted object. A decoration attaches to the block it rests on: vines and lichen
 * grow toward it, directional blocks face away from it and lanterns hang under it.
 */
final class Decorator {
    /** The number the first overgrowth decoration goes by, past those of the recipe's own decorations. */
    static final int OVERGROWTH = 1 << 20;
    static final long DECORATION_SEED_STRIDE = 911L;
    private static final long SPOT_SEED_SALT = 0x2C1B3C6DL;
    private static final BlockFace[] SIDES = {BlockFace.EAST, BlockFace.WEST, BlockFace.SOUTH, BlockFace.NORTH};

    /** Where decorations may go. */
    interface Room {
        /** @param used whether the block holds loot, mobs or a marker */
        boolean takes(long key, NativeBlockState state, boolean used);
    }

    private final PartCanvas canvas;
    private final Long2ObjectMap<NativeBlockState> painted;
    private final ObjectBuilder blocks;
    private final long paletteSeed;
    private final int groundY;
    private final VariantLook look;
    private Room room = (key, state, used) -> true;

    /**
     * @param groundY the lowest height above the terrain; anything below it ends up buried, so nothing decorates there
     */
    Decorator(PartCanvas canvas, Long2ObjectMap<NativeBlockState> painted, ObjectBuilder blocks, long paletteSeed, int groundY,
              VariantLook look) {
        this.canvas = canvas;
        this.painted = painted;
        this.blocks = blocks;
        this.paletteSeed = paletteSeed;
        this.groundY = groundY;
        this.look = look;
    }

    /** Grows decorations over a worn object where there is room; each spot's chance is scaled by {@code decay}. */
    void overgrow(List<ProceduralDecoration> decorations, double decay, long seed, Room room) {
        this.room = room;
        decorate(decorations, seed, decay, OVERGROWTH);
    }

    void decorate(List<ProceduralDecoration> decorations, long seed) {
        decorate(decorations, seed, 1, 0);
    }

    private void decorate(List<ProceduralDecoration> decorations, long seed, double share, int firstId) {
        for (int index = 0; index < decorations.size(); index++) {
            ProceduralDecoration decoration = decorations.get(index);
            BlockChoice choice = look.choice(decoration);
            if (!choice.isSet() || !look.holds(decoration.when())) {
                continue;
            }
            long decorationSeed = seed + index * DECORATION_SEED_STRIDE;
            RNG rng = new RNG(decorationSeed);
            List<Spot> spots = spots(decoration, rng);
            int left = decoration.max() > 0 ? decoration.max() : Integer.MAX_VALUE;
            if (decoration.max() > 0) {
                Collections.shuffle(spots, new Random(decorationSeed ^ SPOT_SEED_SALT));
            }
            // A ruin may be green inside, a house may not.
            boolean outdoors = firstId < OVERGROWTH && (decoration.at() == DecorationSpot.GROUND || decoration.at() == DecorationSpot.SIDE);
            for (Spot spot : spots) {
                if (left == 0) {
                    break;
                }
                if (outdoors && canvas.isIndoors(PartCanvas.key(spot.x(), spot.y(), spot.z()))) {
                    continue;
                }
                if (spot.y() >= groundY && PartNoise.passes(decoration.pattern(), decoration.chance() * share, decoration.scale(), spot.x(), spot.y(), spot.z(), decorationSeed)
                        && place(decoration, choice, firstId + index, spot, rng)) {
                    left--;
                }
            }
        }
    }

    /** Whether the spot got any block. */
    private boolean place(ProceduralDecoration decoration, BlockChoice choice, int id, Spot spot, RNG rng) {
        ObjectFixture held = decoration.held();
        boolean beside = decoration.at() == DecorationSpot.SIDE;
        boolean hangs = beside || decoration.at() == DecorationSpot.BELOW || decoration.at() == DecorationSpot.BOTTOM;
        int strand = hangs ? Math.max(1, (int) Math.round(decoration.length().sample(rng, 0))) : 1;
        BlockFace side = null;
        for (int step = 0; step < strand; step++) {
            int y = spot.y() - step;
            long key = PartCanvas.key(spot.x(), y, spot.z());
            if (y < groundY || painted.containsKey(key)) {
                return step > 0;
            }
            NativeBlockState state = choice.at(blocks, paletteSeed, spot.x(), y, spot.z());
            if (state == null || blocks.isAir(state) || !room.takes(key, state, held != null)) {
                return step > 0;
            }
            // What is fastened to a wall, such as a ladder, needs the wall at every height; the rest hangs from the block above.
            boolean fastened = beside && step > 0 && ProceduralBlocks.hasProperty(state, "facing");
            if (fastened && !carries(spot.support(), spot.x(), y, spot.z())) return true;
            BlockFace face = step == 0 || fastened ? spot.support() : BlockFace.UP;
            long support = PartCanvas.key(spot.x() + face.stepX(), y + face.stepY(), spot.z() + face.stepZ());
            if (decoration.at() != DecorationSpot.GROUND && !painted.containsKey(support)) return step > 0;
            if (id >= OVERGROWTH && painted.containsKey(support) && step == 0 && !BlockForms.isWholeToward(painted.get(support), face.opposite())) return false;
            if ((step == 0 || fastened) && painted.containsKey(support) && !Fastening.holds(state, painted.get(support), face.opposite())) return step > 0;
            boolean climbs = strand > 1 && climbs(state);
            side = !climbs ? null : beside && step == 0 ? face : hangingSide(state, side, spot.x(), y, spot.z());
            if (climbs && step > 0 && side == null) return true;
            if (step > 0) painted.computeIfPresent(PartCanvas.key(spot.x(), y + 1, spot.z()), (above, hanging) -> goingOn(hanging, state));
            canvas.decorate(key, id, support);
            NativeBlockState hung = climbs && step > 0 ? state : attached(state, face);
            painted.put(key, side == null ? hung : attached(hung, side));
            if (held != null) {
                canvas.hold(key, held);
            }
        }
        return true;
    }

    /** The block of a strand when {@code next} hangs under it: of a plant that grows downwards, only the end is its tip. */
    private NativeBlockState goingOn(NativeBlockState hanging, NativeBlockState next) {
        String name = BlockForms.nameOf(hanging);
        if (!name.equals(BlockForms.nameOf(next))) {
            return hanging;
        }
        NativeBlockState stem = name.endsWith("_vines") ? blocks.block(name + "_plant") : null;
        if (stem == null) {
            return ProceduralBlocks.hasProperty(hanging, "tip") ? blocks.withPropertyIfAccepted(hanging, "tip", "false") : hanging;
        }
        String berries = ProceduralBlocks.propertyValue(hanging, "berries");
        return berries == null ? stem : blocks.withPropertyIfAccepted(stem, "berries", berries);
    }

    /** Whether the block grows flat on the sides of its neighbours, like vines and lichen. */
    private static boolean climbs(NativeBlockState state) {
        return "false".equals(ProceduralBlocks.propertyValue(state, "up")) && "false".equals(ProceduralBlocks.propertyValue(state, "north"));
    }

    /** The side a climbing strand holds on by here, or null where nothing carries it. {@code above} is the side one block up. */
    private BlockFace hangingSide(NativeBlockState state, BlockFace above, int x, int y, int z) {
        // Vines, which have no down side, are carried by the vine above; lichen needs a block at every height.
        boolean carriedFromAbove = !ProceduralBlocks.hasProperty(state, "down");
        if (above != null && (carriedFromAbove || carries(above, x, y, z))) {
            return above;
        }
        for (BlockFace side : SIDES) {
            if (carries(side, x, y, z)) {
                return side;
            }
        }
        return null;
    }

    private boolean carries(BlockFace side, int x, int y, int z) {
        NativeBlockState beside = painted.get(PartCanvas.key(x + side.stepX(), y, z + side.stepZ()));
        return beside != null && (BlockForms.nameOf(beside).endsWith("_leaves") || BlockForms.isWholeToward(beside, side.opposite()));
    }

    private List<Spot> spots(ProceduralDecoration decoration, RNG rng) {
        LongArrayList decorated = decoratedBlocks(decoration);
        return switch (decoration.at()) {
            case ABOVE -> besideEach(decorated, BlockFace.UP);
            case BELOW -> besideEach(decorated, BlockFace.DOWN);
            case SIDE -> besideEach(decorated, SIDES);
            case TOP -> columnEnds(decorated, true);
            case BOTTOM -> columnEnds(decorated, false);
            case TIPS -> tips(decoration);
            case GROUND -> ground(decoration.radius().sample(rng, 0));
        };
    }

    /** The painted blocks of the roles the decoration is for, in a stable order. */
    private LongArrayList decoratedBlocks(ProceduralDecoration decoration) {
        IntOpenHashSet roles = roles(decoration);
        LongArrayList decorated = new LongArrayList();
        for (LongIterator keys = painted.keySet().iterator(); keys.hasNext(); ) {
            long key = keys.nextLong();
            PartCanvas.Cell cell = canvas.get(key);
            if (cell != null && (roles.isEmpty() || roles.contains(cell.role()))) {
                decorated.add(key);
            }
        }
        decorated.unstableSort(null);
        return decorated;
    }

    private IntOpenHashSet roles(ProceduralDecoration decoration) {
        IntOpenHashSet roles = new IntOpenHashSet();
        for (String role : decoration.on()) {
            roles.add(canvas.role(role));
        }
        return roles;
    }

    private List<Spot> besideEach(LongArrayList decorated, BlockFace... faces) {
        List<Spot> spots = new ArrayList<>();
        LongOpenHashSet taken = new LongOpenHashSet();
        for (int index = 0; index < decorated.size(); index++) {
            long key = decorated.getLong(index);
            for (BlockFace face : faces) {
                int x = PartCanvas.x(key) + face.stepX();
                int y = PartCanvas.y(key) + face.stepY();
                int z = PartCanvas.z(key) + face.stepZ();
                long spotKey = PartCanvas.key(x, y, z);
                if (!painted.containsKey(spotKey) && taken.add(spotKey)) {
                    spots.add(new Spot(x, y, z, face.opposite()));
                }
            }
        }
        return spots;
    }

    private List<Spot> columnEnds(LongArrayList decorated, boolean top) {
        Long2IntOpenHashMap endByColumn = new Long2IntOpenHashMap();
        for (int index = 0; index < decorated.size(); index++) {
            long key = decorated.getLong(index);
            endByColumn.mergeInt(PartCanvas.key(PartCanvas.x(key), 0, PartCanvas.z(key)), PartCanvas.y(key), top ? Math::max : Math::min);
        }
        long[] columns = endByColumn.keySet().toLongArray();
        Arrays.sort(columns);
        List<Spot> spots = new ArrayList<>();
        for (long column : columns) {
            int x = PartCanvas.x(column);
            int z = PartCanvas.z(column);
            int y = endByColumn.get(column) + (top ? 1 : -1);
            if (!painted.containsKey(PartCanvas.key(x, y, z))) {
                spots.add(new Spot(x, y, z, top ? BlockFace.DOWN : BlockFace.UP));
            }
        }
        return spots;
    }

    private List<Spot> tips(ProceduralDecoration decoration) {
        IntOpenHashSet roles = roles(decoration);
        List<Spot> spots = new ArrayList<>();
        for (PartCanvas.Tip tip : canvas.tips()) {
            if (!roles.isEmpty() && !roles.contains(tip.role())) {
                continue;
            }
            int x = tip.x() + (int) Math.round(tip.heading()[0]);
            int y = tip.y() + (int) Math.round(tip.heading()[1]);
            int z = tip.z() + (int) Math.round(tip.heading()[2]);
            if (!painted.containsKey(PartCanvas.key(x, y, z))) {
                spots.add(new Spot(x, y, z, supportToward(tip.x() - x, tip.y() - y, tip.z() - z)));
            }
        }
        return spots;
    }

    /** Every open ground spot within the radius of where the object stands, so an arch gets plants around both feet. */
    private List<Spot> ground(double radius) {
        if (radius > PackLimits.MAX_PROCEDURAL_GROUND_RADIUS) throw new IllegalArgumentException("Ground decoration radius too large");
        int reach = (int) Math.ceil(radius);
        LongOpenHashSet nearby = new LongOpenHashSet();
        for (long foot : footprint()) {
            canvas.sample((2L * reach + 1) * (2L * reach + 1));
            int footX = PartCanvas.x(foot);
            int footZ = PartCanvas.z(foot);
            for (int x = footX - reach; x <= footX + reach; x++) {
                for (int z = footZ - reach; z <= footZ + reach; z++) {
                    if (Math.hypot(x - footX, z - footZ) <= radius) {
                        nearby.add(PartCanvas.key(x, groundY, z));
                    }
                }
            }
        }
        long[] sorted = nearby.toLongArray();
        Arrays.sort(sorted);
        List<Spot> spots = new ArrayList<>();
        for (long key : sorted) {
            int x = PartCanvas.x(key);
            int z = PartCanvas.z(key);
            if (!painted.containsKey(key) && !painted.containsKey(PartCanvas.key(x, groundY + 1, z))) {
                spots.add(new Spot(x, groundY, z, BlockFace.DOWN));
            }
        }
        return spots;
    }

    /** The columns where the object meets the ground, or its origin if it does not reach the ground. */
    private long[] footprint() {
        LongArrayList footprint = new LongArrayList();
        for (LongIterator keys = painted.keySet().iterator(); keys.hasNext(); ) {
            long key = keys.nextLong();
            if (PartCanvas.y(key) == groundY) {
                footprint.add(key);
            }
        }
        return footprint.isEmpty() ? new long[]{PartCanvas.key(0, groundY, 0)} : footprint.toLongArray();
    }

    private static BlockFace supportToward(int dx, int dy, int dz) {
        if (dy > 0) {
            return BlockFace.UP;
        }
        if (dy < 0) {
            return BlockFace.DOWN;
        }
        if (Math.abs(dx) >= Math.abs(dz)) {
            return dx >= 0 ? BlockFace.EAST : BlockFace.WEST;
        }
        return dz >= 0 ? BlockFace.SOUTH : BlockFace.NORTH;
    }

    /** {@code state} turned to rest on the block toward {@code support}. */
    private NativeBlockState attached(NativeBlockState state, BlockFace support) {
        String side = support.key();
        if ("false".equals(ProceduralBlocks.propertyValue(state, side))) {
            return blocks.withPropertyIfAccepted(state, side, "true");
        }
        if (support == BlockFace.UP && ProceduralBlocks.hasProperty(state, "hanging")) {
            return blocks.withPropertyIfAccepted(state, "hanging", "true");
        }
        if (ProceduralBlocks.hasProperty(state, "facing")) {
            return blocks.withPropertyIfAccepted(state, "facing", support.opposite().key());
        }
        return state;
    }

    /** An empty block a decoration may go in, and the side its support is on. */
    private record Spot(int x, int y, int z, BlockFace support) {
    }
}
