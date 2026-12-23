package art.arcane.iris.probe.cave.view;

import art.arcane.iris.probe.cave.CaveBlocks;
import art.arcane.iris.probe.cave.CaveVolume;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A generated volume with the look of every block, ready to be drawn. */
final class CaveScene {
    private static final Set<String> CLINGING = Set.of("glow_lichen", "sculk_vein", "resin_clump", "vine");
    private static final Set<String> WET = Set.of("water", "kelp", "kelp_plant", "seagrass", "tall_seagrass", "bubble_column");
    private static final String[] SIDES = {"down", "up", "north", "south", "west", "east"};
    static final int[][] STEPS = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};
    private static final int CROWD_REACH = 2;

    /** How one block state is drawn. */
    static final class Look {
        final CaveBlocks.Block block;
        final BlockShape[] shapes;
        final int[] weights;
        final int totalWeight;
        final boolean opaque;
        final boolean cube;
        final boolean quads;
        final boolean water;
        final boolean lava;
        final boolean empty;
        final float[] glow;

        Look(CaveBlocks.Block block, List<BlockAssets.Weighted> choices, BlockTexture lavaTexture) {
            this.block = block;
            shapes = choices.stream().map(BlockAssets.Weighted::shape).toArray(BlockShape[]::new);
            weights = choices.stream().mapToInt(BlockAssets.Weighted::weight).toArray();
            totalWeight = choices.stream().mapToInt(BlockAssets.Weighted::weight).sum();
            opaque = choices.stream().allMatch((BlockAssets.Weighted choice) -> choice.shape().opaque);
            cube = choices.stream().allMatch((BlockAssets.Weighted choice) -> choice.shape().cube);
            quads = choices.stream().anyMatch((BlockAssets.Weighted choice) -> choice.shape().quads.length > 0);
            water = WET.contains(block.name()) || "true".equals(block.properties().get("waterlogged"));
            lava = block.name().equals("lava");
            empty = !quads && !water && !lava;
            glow = block.light() == 0 ? new float[3] : glow(lavaTexture);
        }

        private float[] glow(BlockTexture lavaTexture) {
            float[] colour = lava ? lavaTexture.glow() : quads ? shapes[0].quads[0].texture().glow() : new float[]{1F, 1F, 1F};
            float white = 0.25F;
            return new float[]{colour[0] * (1F - white) + white, colour[1] * (1F - white) + white, colour[2] * (1F - white) + white};
        }

        BlockShape shape(int x, int y, int z) {
            if (shapes.length == 1) {
                return shapes[0];
            }
            // The seed Minecraft uses to pick a block's model at a position.
            long seed = x * 3129871L ^ z * 116129781L ^ y;
            seed = seed * seed * 42317861L + seed * 11L;
            int pick = (int) Math.floorMod(seed >> 16, (long) totalWeight);
            int index = 0;
            while (pick >= weights[index]) {
                pick -= weights[index++];
            }
            return shapes[index];
        }
    }

    final CaveVolume volume;
    final int width;
    final int height;
    final int[] cells;
    final Look[] looks;
    final BlockTexture waterTexture;
    final BlockTexture lavaTexture;
    final byte[] crowd;
    final CaveLight light;

    CaveScene(CaveVolume volume, CaveBlocks blocks, BlockAssets assets) {
        this.volume = volume;
        width = volume.width();
        height = volume.height();
        waterTexture = assets.texture("block/water_still");
        lavaTexture = assets.texture("block/lava_still");
        cells = new int[width * width * height];
        for (int index = 0; index < cells.length; index++) {
            cells[index] = volume.block(index);
        }
        Map<Integer, Look> known = new HashMap<>();
        List<Integer> clinging = new ArrayList<>();
        for (int index = 0; index < cells.length; index++) {
            Look look = known.computeIfAbsent(cells[index], (Integer id) -> look(blocks.block(id), assets));
            if (CLINGING.contains(look.block.name()) && look.block.properties().entrySet().stream()
                    .noneMatch((Map.Entry<String, String> side) -> side.getValue().equals("true") && !side.getKey().equals("waterlogged"))) {
                clinging.add(index);
            }
        }
        for (int index : clinging) {
            CaveBlocks.Block attached = attached(index, known, blocks);
            cells[index] = attached.id();
            known.computeIfAbsent(attached.id(), (Integer id) -> look(attached, assets));
        }
        looks = new Look[blocks.size()];
        known.forEach((Integer id, Look look) -> looks[id] = look);
        crowd = crowd();
        light = new CaveLight(this);
    }

    private Look look(CaveBlocks.Block block, BlockAssets assets) {
        return new Look(block, assets.shapes(block), lavaTexture);
    }

    /** A state without faces clings to every full block it touches. */
    private CaveBlocks.Block attached(int index, Map<Integer, Look> known, CaveBlocks blocks) {
        int x = index % width;
        int z = index / width % width;
        int y = index / (width * width);
        List<String> faces = new ArrayList<>();
        for (int side = 0; side < 6; side++) {
            int nextX = x + STEPS[side][0];
            int nextY = y + STEPS[side][1];
            int nextZ = z + STEPS[side][2];
            if (volume.inside(nextX, nextY, nextZ) && known.get(cells[volume.index(nextX, nextY, nextZ)]).opaque) {
                faces.add(SIDES[side] + "=true");
            }
        }
        CaveBlocks.Block block = known.get(cells[index]).block;
        return faces.isEmpty() ? block : blocks.of("minecraft:" + block.name() + "[" + String.join(",", faces) + "]");
    }

    boolean opaque(int index) {
        return looks[cells[index]].opaque;
    }

    /** Whether a person looking or walking is stopped here. Plants, glass and water are not walls. */
    boolean wall(int x, int y, int z) {
        return !volume.inside(x, y, z) || looks[cells[volume.index(x, y, z)]].block.kind() == CaveBlocks.Kind.SOLID;
    }

    /** The share of opaque blocks in the 5x5x5 box around every cell, scaled to 255. */
    private byte[] crowd() {
        int[] sums = new int[cells.length];
        for (int index = 0; index < cells.length; index++) {
            sums[index] = looks[cells[index]].opaque ? 1 : 0;
        }
        int[] strides = {1, width, width * width};
        int[] lengths = {width, width, height};
        for (int axis = 0; axis < 3; axis++) {
            int stride = strides[axis];
            int length = lengths[axis];
            int[] line = new int[length];
            for (int start = 0; start < sums.length; start++) {
                if (start / stride % length != 0) {
                    continue;
                }
                for (int step = 0; step < length; step++) {
                    line[step] = sums[start + step * stride];
                }
                for (int step = 0; step < length; step++) {
                    int sum = 0;
                    for (int offset = -CROWD_REACH; offset <= CROWD_REACH; offset++) {
                        sum += line[Math.clamp(step + offset, 0, length - 1)];
                    }
                    sums[start + step * stride] = sum;
                }
            }
        }
        int box = (2 * CROWD_REACH + 1) * (2 * CROWD_REACH + 1) * (2 * CROWD_REACH + 1);
        byte[] shares = new byte[sums.length];
        for (int index = 0; index < sums.length; index++) {
            shares[index] = (byte) (sums[index] * 255 / box);
        }
        return shares;
    }
}
