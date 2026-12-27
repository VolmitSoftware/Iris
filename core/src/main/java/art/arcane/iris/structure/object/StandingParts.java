package art.arcane.iris.structure.object;

import art.arcane.iris.generation.block.VectorMap;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.math.Position2;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The parts of an object that hold on to nothing else or are copies on the ground, and the feet each of them stands on.
 * What only lies on the ground around the object belongs to none.
 */
final class StandingParts {
    private static final StandingParts NONE = new StandingParts(new short[0], List.of());
    /** How far above the feet of the middle part another part may begin and still count as standing. */
    private static final int UNEVEN = 2;
    /** One column in so many along each side is looked at to see how a part lies on its ground. */
    private static final int SPREAD = 4;

    private final short[] partBySource;
    private final List<Stand> stands;

    /**
     * One part.
     *
     * @param feet    the blocks of its lowest layer
     * @param height  how many layers it has
     * @param top     its highest layer, with the loose blocks over it
     * @param blocks  how many blocks it has, with the loose ones
     * @param columns some of its columns that stand on level ground and rise out of it
     */
    record Stand(List<IrisBlockVector> feet, int height, int top, int blocks, List<Column> columns) {
    }

    /** The lowest and the highest block of a part over one position. */
    record Column(int x, int z, int bottom, int top) {
    }

    private StandingParts(short[] partBySource, List<Stand> stands) {
        this.partBySource = partBySource;
        this.stands = stands;
    }

    static StandingParts of(IrisObject object) {
        List<IrisBlockVector> blocks = new ArrayList<>();
        IntArrayList sources = new IntArrayList();
        Map<IrisBlockVector, IrisBlockVector> supports = object.getAttachmentSupports();
        int count = 0;
        object.readLock.lock();
        try {
            VectorMap<NativeBlockState>.Cursor cursor = object.blocks.cursor();
            while (cursor.next()) {
                NativeBlockState state = cursor.value();
                IrisBlockVector support = supports.get(cursor.key());
                if (state != null && !state.isAir() && (support == null || object.blocks.containsKey(support))) {
                    blocks.add(cursor.key().clone());
                    sources.add(count);
                }
                count++;
            }
        } finally {
            object.readLock.unlock();
        }
        List<Part> parts = parts(blocks, object.getStands());
        if (parts.isEmpty()) {
            return NONE;
        }
        Part middle = parts.getFirst();
        for (Part part : parts) {
            middle = part.distance < middle.distance ? part : middle;
        }
        List<Part> standing = new ArrayList<>();
        for (Part part : parts) {
            if (part.bottom <= middle.bottom + UNEVEN) {
                standing.add(part);
            }
        }
        for (int number = 0; number < standing.size(); number++) {
            standing.get(number).number = (short) number;
        }
        short[] partBySource = new short[count];
        int[] tops = new int[standing.size()];
        int[] sizes = new int[standing.size()];
        Arrays.fill(tops, Integer.MIN_VALUE);
        for (Part part : parts) {
            short number = part.closest(standing).number;
            tops[number] = Math.max(tops[number], part.top);
            sizes[number] += part.members.size();
            part.members.forEach(member -> partBySource[sources.getInt(member)] = number);
        }
        int ground = -object.getCenter().getBlockY();
        List<Stand> stands = new ArrayList<>();
        for (Part part : standing) {
            stands.add(new Stand(List.copyOf(part.feet), part.top - part.bottom + 1, tops[part.number], sizes[part.number], part.columns(ground)));
        }
        return new StandingParts(partBySource, List.copyOf(stands));
    }

    List<Stand> stands() {
        return stands;
    }

    /** The index in {@link #stands()} of the part a block of the source object belongs to. */
    int partOf(int source) {
        return partBySource[source];
    }

    private static List<Part> parts(List<IrisBlockVector> blocks, Map<IrisBlockVector, Integer> stands) {
        Long2IntOpenHashMap open = new Long2IntOpenHashMap(blocks.size());
        open.defaultReturnValue(-1);
        int[] standOf = new int[blocks.size()];
        for (int index = 0; index < blocks.size(); index++) {
            IrisBlockVector block = blocks.get(index);
            open.put(cell(block.getBlockX(), block.getBlockY(), block.getBlockZ()), index);
            standOf[index] = stands.getOrDefault(block, 0);
        }
        List<Part> parts = new ArrayList<>();
        IntArrayList next = new IntArrayList();
        for (IrisBlockVector first : blocks) {
            int start = open.remove(cell(first.getBlockX(), first.getBlockY(), first.getBlockZ()));
            if (start < 0) {
                continue;
            }
            Part part = new Part();
            next.add(start);
            while (!next.isEmpty()) {
                int member = next.popInt();
                IrisBlockVector block = blocks.get(member);
                part.add(member, block);
                for (int neighbour = 0; neighbour < 27; neighbour++) {
                    long cell = cell(block.getBlockX() + neighbour % 3 - 1, block.getBlockY() + neighbour / 3 % 3 - 1,
                            block.getBlockZ() + neighbour / 9 - 1);
                    int found = open.get(cell);
                    if (found >= 0 && standOf[found] == standOf[start]) {
                        open.remove(cell);
                        next.add(found);
                    }
                }
            }
            parts.add(part);
        }
        return parts;
    }

    private static long cell(int x, int y, int z) {
        return ((long) (x & 0x1FFFFF)) | ((long) (y & 0x1FFFFF) << 21) | ((long) (z & 0x1FFFFF) << 42);
    }

    private static final class Part {
        private final IntArrayList members = new IntArrayList();
        private final List<IrisBlockVector> feet = new ArrayList<>();
        private final Map<Position2, int[]> columns = new LinkedHashMap<>();
        private int bottom = Integer.MAX_VALUE;
        private int top = Integer.MIN_VALUE;
        private int distance = Integer.MAX_VALUE;
        private short number;

        private void add(int member, IrisBlockVector block) {
            members.add(member);
            top = Math.max(top, block.getBlockY());
            if (block.getBlockX() % SPREAD == 0 && block.getBlockZ() % SPREAD == 0) {
                int[] column = columns.computeIfAbsent(new Position2(block.getBlockX(), block.getBlockZ()),
                        ignored -> new int[]{Integer.MAX_VALUE, Integer.MIN_VALUE});
                column[0] = Math.min(column[0], block.getBlockY());
                column[1] = Math.max(column[1], block.getBlockY());
            }
            if (block.getBlockY() < bottom) {
                bottom = block.getBlockY();
                distance = Integer.MAX_VALUE;
                feet.clear();
            }
            if (block.getBlockY() == bottom) {
                feet.add(block);
                distance = Math.min(distance, block.getBlockX() * block.getBlockX() + block.getBlockZ() * block.getBlockZ());
            }
        }

        /** @param ground the layer of the ground the object is placed on */
        private List<Column> columns(int ground) {
            List<Column> standing = new ArrayList<>();
            columns.forEach((position, column) -> {
                if (column[0] <= ground + 1 && column[1] > ground + 1) {
                    standing.add(new Column(position.getX(), position.getZ(), column[0], column[1]));
                }
            });
            return List.copyOf(standing);
        }

        private Part closest(List<Part> standing) {
            Part closest = this;
            int best = Integer.MAX_VALUE;
            for (Part part : standing) {
                if (part == this) {
                    return this;
                }
                for (IrisBlockVector foot : part.feet) {
                    int x = foot.getBlockX() - feet.getFirst().getBlockX();
                    int z = foot.getBlockZ() - feet.getFirst().getBlockZ();
                    if (x * x + z * z < best) {
                        best = x * x + z * z;
                        closest = part;
                    }
                }
            }
            return closest;
        }
    }
}
