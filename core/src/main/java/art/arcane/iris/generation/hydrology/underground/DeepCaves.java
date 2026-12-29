package art.arcane.iris.generation.hydrology.underground;

import it.unimi.dsi.fastutil.bytes.ByteArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntLinkedOpenHashSet;

/**
 * The caves in a square of chunks and the lava planned into them. A block is one index, and columns count from the
 * corner of the square.
 */
final class DeepCaves {
    static final byte ROCK = (byte) CaveVoxel.SOLID.ordinal();
    static final byte AIR = (byte) CaveVoxel.AIR.ordinal();
    /** Something else holds the block: another fluid, a feature, or caves past the edge of the square. */
    static final byte FOREIGN = (byte) CaveVoxel.FOREIGN.ordinal();
    static final byte SOURCE = 3;
    /** Lava that comes down from the block above. */
    static final byte FALL = 4;
    /** Where lava leaves a source sideways and starts to fall. */
    static final byte LIP = 5;
    static final byte CLEARED = 6;
    static final byte BLOCK = 7;
    static final byte CRUST = 8;
    /** Columns along the edge of the square that nothing is planned in. */
    static final int MARGIN = 4;
    static final int[] DX = {1, 0, -1, 0};
    static final int[] DZ = {0, 1, 0, -1};
    private static final int CHUNK = 16;

    final int minX;
    final int minZ;
    final int span;
    final int height;
    final int layer;
    /** The first block of the highest layer, which nothing is planned in. */
    final int top;
    private final byte[] marks;
    private final IntArrayList changed = new IntArrayList();
    private final ByteArrayList before = new ByteArrayList();

    private DeepCaves(int minX, int minZ, int span, int height, byte[] marks) {
        this.minX = minX;
        this.minZ = minZ;
        this.span = span;
        this.height = height;
        this.layer = span * span;
        this.top = layer * (height - 1);
        this.marks = marks;
    }

    static DeepCaves read(DeepCarving carving, int chunkX, int chunkZ, int chunks, int height) {
        int span = chunks * CHUNK;
        byte[] marks = new byte[span * span * height];
        byte[][] prepared = new byte[chunks * chunks][];
        carving.prepare(chunkX, chunkZ, chunks, height, prepared);
        for (int offsetZ = 0; offsetZ < chunks; offsetZ++) {
            for (int offsetX = 0; offsetX < chunks; offsetX++) {
                byte[] chunk = prepared[offsetZ * chunks + offsetX];
                if (chunk == null) {
                    chunk = carving.chunk(chunkX + offsetX, chunkZ + offsetZ, height);
                }
                for (int y = 0; y < height; y++) {
                    for (int z = 0; z < CHUNK; z++) {
                        System.arraycopy(chunk, (y * CHUNK + z) * CHUNK, marks,
                                (y * span + offsetZ * CHUNK + z) * span + offsetX * CHUNK, CHUNK);
                    }
                }
            }
        }
        DeepCaves caves = new DeepCaves(chunkX << 4, chunkZ << 4, span, height, marks);
        caves.closeEdges();
        return caves;
    }

    private void closeEdges() {
        for (int row = 0; row < marks.length; row += span) {
            int z = row / span % span;
            if (z < MARGIN || z >= span - MARGIN) {
                close(row, row + span);
            } else {
                close(row, row + MARGIN);
                close(row + span - MARGIN, row + span);
            }
        }
    }

    private void close(int first, int end) {
        for (int index = first; index < end; index++) {
            if (marks[index] == AIR) {
                marks[index] = FOREIGN;
            }
        }
    }

    boolean roomy(int x, int z) {
        return x >= MARGIN && x < span - MARGIN && z >= MARGIN && z < span - MARGIN;
    }

    int index(int x, int y, int z) {
        return (y * span + z) * span + x;
    }

    int x(int index) {
        return index % span;
    }

    int z(int index) {
        return index / span % span;
    }

    int y(int index) {
        return index / layer;
    }

    int side(int side) {
        return DX[side] + DZ[side] * span;
    }

    byte at(int index) {
        return marks[index];
    }

    boolean open(int index) {
        return marks[index] == AIR || marks[index] == CLEARED;
    }

    boolean solid(int index) {
        return marks[index] == ROCK || marks[index] == BLOCK;
    }

    boolean flowing(int index) {
        return marks[index] == FALL || marks[index] == LIP;
    }

    /** Whether the block is the lowest open one over rock, with room for a player. */
    boolean floor(int index) {
        return index >= layer && index < top && open(index) && open(index + layer) && solid(index - layer);
    }

    void set(int index, byte mark) {
        if (marks[index] == mark) {
            return;
        }
        changed.add(index);
        before.add(marks[index]);
        marks[index] = mark;
    }

    int saved() {
        return changed.size();
    }

    int changed(int number) {
        return changed.getInt(number);
    }

    void restore(int saved) {
        for (int last = changed.size() - 1; last >= saved; last--) {
            marks[changed.getInt(last)] = before.getByte(last);
        }
        changed.size(saved);
        before.size(saved);
    }

    /** Every block that is planned to be something else than the cave left it. */
    IntArrayList planned() {
        IntLinkedOpenHashSet seen = new IntLinkedOpenHashSet(changed.size());
        IntArrayList planned = new IntArrayList();
        for (int number = 0; number < changed.size(); number++) {
            int index = changed.getInt(number);
            if (seen.add(index) && marks[index] != before.getByte(number)) {
                planned.add(index);
            }
        }
        return planned;
    }
}
