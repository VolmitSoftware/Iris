package art.arcane.iris.probe.cave;

import java.util.HashMap;
import java.util.Map;

/** Measures the caves of a generated volume, one tally per biome id. */
public final class CaveMeasure {
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private final CaveVolume volume;
    private final CaveBlocks blocks;
    private final Map<Integer, CaveTally> tallies = new HashMap<>();

    private CaveMeasure(CaveVolume volume, CaveBlocks blocks) {
        this.volume = volume;
        this.blocks = blocks;
    }

    public static Map<Integer, CaveTally> measure(CaveVolume volume, CaveBlocks blocks) {
        CaveMeasure measure = new CaveMeasure(volume, blocks);
        measure.cells();
        measure.headroom();
        measure.spans();
        return measure.tallies;
    }

    private void cells() {
        for (int z = 0; z < volume.width(); z++) {
            for (int x = 0; x < volume.width(); x++) {
                int top = Math.min(volume.surface(x, z), volume.height() - 1);
                for (int y = 0; y <= top; y++) {
                    int index = volume.index(x, y, z);
                    CaveTally tally = tally(index);
                    tally.cell();
                    if (volume.source(index) == 0) {
                        continue;
                    }
                    CaveBlocks.Block block = blocks.block(volume.block(index));
                    tally.carved(block, volume.source(index));
                    if (block.kind().open()) {
                        surfaces(tally, x, y, z);
                    }
                }
            }
        }
    }

    private void surfaces(CaveTally tally, int x, int y, int z) {
        surface(tally, tally.floors(), x, y - 1, z);
        surface(tally, tally.ceilings(), x, y + 1, z);
        for (int[] side : SIDES) {
            surface(tally, tally.walls(), x + side[0], y, z + side[1]);
        }
    }

    private void surface(CaveTally tally, CaveCounter counter, int x, int y, int z) {
        if (!volume.inside(x, y, z)) {
            return;
        }
        CaveBlocks.Block block = blocks.block(volume.block(volume.index(x, y, z)));
        if (block.kind() == CaveBlocks.Kind.SOLID) {
            counter.add(block.id(), 1L);
            tally.light(block);
        }
    }

    private void headroom() {
        int[] column = new int[volume.height()];
        for (int z = 0; z < volume.width(); z++) {
            for (int x = 0; x < volume.width(); x++) {
                for (int y = 0; y < column.length; y++) {
                    column[y] = open(x, y, z);
                }
                int columnX = x;
                int columnZ = z;
                CaveRuns.scan(column, column.length, (int open, int start, int length, boolean cut) -> {
                    if (open == 1) {
                        tally(volume.index(columnX, start + length / 2, columnZ)).headroom().add(length);
                    }
                });
            }
        }
    }

    private void spans() {
        int[] line = new int[volume.width()];
        for (int y = 0; y < volume.height(); y++) {
            for (int fixed = 0; fixed < line.length; fixed++) {
                for (int axis = 0; axis < 2; axis++) {
                    boolean alongX = axis == 0;
                    for (int moving = 0; moving < line.length; moving++) {
                        line[moving] = open(alongX ? moving : fixed, y, alongX ? fixed : moving);
                    }
                    int row = fixed;
                    int level = y;
                    CaveRuns.scan(line, line.length, (int open, int start, int length, boolean cut) -> {
                        if (open == 1) {
                            int middle = start + length / 2;
                            tally(volume.index(alongX ? middle : row, level, alongX ? row : middle)).span(length, cut);
                        }
                    });
                }
            }
        }
    }

    private int open(int x, int y, int z) {
        int index = volume.index(x, y, z);
        return volume.source(index) != 0 && blocks.block(volume.block(index)).kind().open() ? 1 : 0;
    }

    private CaveTally tally(int index) {
        return tallies.computeIfAbsent(volume.biome(index), (Integer ignored) -> new CaveTally());
    }
}
