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

package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineAssignedModifier;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveStorage;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.terrain.IrisSlopeClip;
import art.arcane.iris.generation.block.BoundBlockState;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.block.BlockStates;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.scheduling.PrecisionStopwatch;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

public final class IrisPostModifier extends EngineAssignedModifier<NativeBlockState> {
    private static final BoundBlockState AIR = BoundBlockState.of("AIR");

    private final RNG rng;

    public IrisPostModifier(Engine engine) {
        super(engine, "Post");
        rng = new RNG(getEngine().getSeedManager().getPost());
    }

    @Override
    public void onModify(int x, int z, Hunk<NativeBlockState> output, boolean multicore, ChunkContext context) {
        PrecisionStopwatch stopwatch = PrecisionStopwatch.start();
        // The post stage runs sequentially on production (multicore false); an uncontended
        // monitor per probe is still a monitor times ~10k probes per chunk.
        Hunk<NativeBlockState> sync = multicore ? output.synchronize() : output;
        int width = output.getWidth();
        int depth = output.getDepth();
        int planeWidth = width + 2;
        int[] heights = heightPlane(x, z, width, depth, planeWidth);
        boolean[] rivers = waterPlane(getComplex().getWaterRoleStream(), x, z, width, depth);
        IrisDimension dimension = getDimension();
        PostColumn column = new PostColumn(new PostChunk(sync, context, heights, rivers, planeWidth,
                dimension.isPostProcessingWalls(), dimension.isPostProcessingSlabs()));
        for (int i = 0; i < width; i++) {
            for (int j = 0; j < depth; j++) {
                try {
                    post(column.moveTo(i, j, i + x, j + z));
                } catch (Exception e) {
                    GenerationFailures.skipPlacement(e, "post", "column", i + x, -1, j + z, "none");
                }
            }
        }

        getEngine().getMetrics().getPost().put(stopwatch.getMilliseconds());
    }

    static boolean[] waterPlane(ProceduralStream<WaterRole> roles, int x, int z, int width, int depth) {
        int planeWidth = width + 2;
        boolean[] rivers = new boolean[planeWidth * (depth + 2)];
        for (int j = -1; j <= depth; j++) {
            boolean edge = j == -1 || j == depth;
            int from = edge ? 0 : -1;
            int to = edge ? width - 1 : width;
            int row = (j + 1) * planeWidth;
            for (int i = from; i <= to; i++) {
                rivers[row + i + 1] = roles.get(x + i, z + j) != WaterRole.NONE;
            }
        }
        return rivers;
    }

    static boolean skipsHydrologyColumn(boolean[] rivers, int center, int planeWidth) {
        return rivers[center] || rivers[center + 1] || rivers[center - 1]
                || rivers[center + planeWidth] || rivers[center - planeWidth];
    }

    /**
     * Every column reads its own height plus its four neighbours, so adjacent columns would otherwise
     * resolve the same height stream entry up to five times. Resolve the padded plane once instead. The
     * four diagonal corners are never read, so they are left unresolved.
     */
    private int[] heightPlane(int x, int z, int width, int depth, int planeWidth) {
        int[] heights = new int[planeWidth * (depth + 2)];
        EngineMantle mantle = getEngine().getMantle();

        for (int j = -1; j <= depth; j++) {
            boolean edge = j == -1 || j == depth;
            int from = edge ? 0 : -1;
            int to = edge ? width - 1 : width;
            int row = (j + 1) * planeWidth;

            for (int i = from; i <= to; i++) {
                heights[row + i + 1] = mantle.trueHeight(x + i, z + j);
            }
        }

        return heights;
    }

    void post(PostChunk chunk, int localX, int localZ, int x, int z) {
        post(new PostColumn(chunk).moveTo(localX, localZ, x, z));
    }

    private void post(PostColumn column) {
        if (column.surfaceY < 1) {
            return;
        }

        removeFloatingNib(column);
        if (column.countNeighboursAt(column.surfaceY - 1) >= 4 && !column.river) {
            flattenNib(column);
        } else if (!column.river) {
            fillPothole(column);
        }

        PostChunk chunk = column.chunk;
        IrisBiome biome = chunk.context().getBiome().get(column.localX, column.localZ);
        // Neighbour heights come from trueHeight, which excludes fluid, so every coastal column reads a
        // seaward drop and would have its beach surface replaced with the wall palette.
        if (chunk.walls() && !column.river && !biome.isShore() && !biome.getWall().getPalette().isEmpty()) {
            patchWall(column, biome);
        }
        if (chunk.slabs() && !column.river && isSolid(column.x, column.surfaceY, column.z, column.originX, column.originZ, column.data)) {
            placeSlab(column, biome);
        }
        updateWaterlogging(column);
        settleFoliage(column);
    }

    private void removeFloatingNib(PostColumn column) {
        if (column.river || column.countNeighboursBelow(column.surfaceY - 1) != 4 || !column.isAir(column.surfaceY - 1)) {
            return;
        }

        column.set(column.surfaceY, AIR.get());
        for (int y = column.surfaceY - 1; y > 0; y--) {
            if (!column.isAir(y)) {
                column.surfaceY = y;
                return;
            }
        }
    }

    private static void flattenNib(PostColumn column) {
        NativeBlockState surface = column.block(column.surfaceY);
        NativeBlockState above = column.block(column.surfaceY + 1);
        if (above.isOccluding() && above.isSolid() && surface.isSolid()) {
            column.set(column.surfaceY, above);
            column.surfaceY--;
        }
    }

    private static void fillPothole(PostColumn column) {
        if (column.countNeighboursAt(column.surfaceY + 1) < 4) {
            return;
        }

        int solid = column.solidAt(column.eastHeight) + column.solidAt(column.southHeight)
                + column.solidAt(column.westHeight) + column.solidAt(column.northHeight);
        if (solid >= 3) {
            column.set(column.surfaceY + 1, column.block(column.surfaceY));
            column.surfaceY++;
        }
    }

    private void patchWall(PostColumn column, IrisBiome biome) {
        int surfaceY = column.surfaceY;
        if (column.eastHeight >= surfaceY - 2 && column.southHeight >= surfaceY - 2
                && column.westHeight >= surfaceY - 2 && column.northHeight >= surfaceY - 2) {
            return;
        }

        boolean brokeGround = false;
        int depth = Math.abs(Math.max(surfaceY - column.eastHeight, Math.max(surfaceY - column.southHeight,
                Math.max(surfaceY - column.westHeight, surfaceY - column.northHeight))));
        for (int y = surfaceY; y > surfaceY - depth; y--) {
            NativeBlockState wall = biome.getWall().get(rng, column.x + y, y + surfaceY, column.z + y, getComplex().getPackRuntime());
            if (wall == null) {
                continue;
            }
            if (isAirOrWater(column.x, y, column.z, column.originX, column.originZ, column.data)) {
                if (brokeGround) {
                    return;
                }
                continue;
            }
            column.set(y, wall);
            brokeGround = true;
        }
    }

    private void placeSlab(PostColumn column, IrisBiome biome) {
        if (!column.hasSolidStepUp()) {
            return;
        }

        IrisSlopeClip slope = biome.getSlab().getSlopeCondition();
        NativeBlockState slab = slope.isValid(getComplex().getSlopeStream().get(column.x, column.z))
                ? biome.getSlab().get(rng, column.x, column.surfaceY, column.z, getComplex().getPackRuntime())
                : null;
        if (slab == null || BlockStates.isAir(slab)) {
            return;
        }
        if (IrisProceduralBlocks.materialKey(slab).equals("minecraft:snow") && column.surfaceY + 1 <= column.fluidHeight) {
            return;
        }
        if (isSnowLayer(column.x, column.surfaceY, column.z, column.originX, column.originZ, column.data)) {
            return;
        }
        if (isAirOrWater(column.x, column.surfaceY + 1, column.z, column.originX, column.originZ, column.data)) {
            column.set(column.surfaceY + 1, slab);
            column.surfaceY++;
        }
    }

    private void updateWaterlogging(PostColumn column) {
        NativeBlockState surface = column.block(column.surfaceY);
        if (!IrisProceduralBlocks.hasProperty(surface, "waterlogged")) {
            return;
        }

        boolean waterlogged = column.surfaceY <= column.fluidHeight + 1 && touchesWater(column);
        if (waterlogged != "true".equals(IrisProceduralBlocks.propertyValue(surface, "waterlogged"))) {
            column.set(column.surfaceY, surface.withProperty("waterlogged", String.valueOf(waterlogged)));
        }
    }

    private boolean touchesWater(PostColumn column) {
        int x = column.x;
        int surfaceY = column.surfaceY;
        int z = column.z;
        return isWaterOrWaterlogged(x, surfaceY + 1, z, column.originX, column.originZ, column.data)
                || isWaterOrWaterlogged(x + 1, surfaceY, z, column.originX, column.originZ, column.data)
                || isWaterOrWaterlogged(x - 1, surfaceY, z, column.originX, column.originZ, column.data)
                || isWaterOrWaterlogged(x, surfaceY, z + 1, column.originX, column.originZ, column.data)
                || isWaterOrWaterlogged(x, surfaceY, z - 1, column.originX, column.originZ, column.data);
    }

    private static void settleFoliage(PostColumn column) {
        NativeBlockState plant = column.block(column.surfaceY + 1);
        if (BlockStates.isVineBlock(plant)) {
            attachVine(column, plant);
        }
        if (!BlockStates.isFoliage(plant) && !IrisProceduralBlocks.materialKey(plant).equals("minecraft:dead_bush")) {
            return;
        }
        NativeBlockState onto = column.block(column.surfaceY);
        if (!BlockStates.canPlaceOnto(plant, onto) && !BlockStates.isDecorant(plant)) {
            column.set(column.surfaceY + 1, AIR.get());
        }
    }

    private static void attachVine(PostColumn column, NativeBlockState vine) {
        NativeBlockState attached = vine;
        int vineY = column.surfaceY + 1;
        for (String face : IrisProceduralBlocks.FACE_PROPERTIES) {
            if (!IrisProceduralBlocks.hasProperty(vine, face)) {
                continue;
            }
            int[] offset = IrisProceduralBlocks.faceOffset(face);
            NativeBlockState support = column.block(column.x + offset[0], vineY + offset[1], column.z + offset[2]);
            attached = attached.withProperty(face, String.valueOf(!BlockStates.isAir(support) && !BlockStates.isVineBlock(support)));
        }
        if (!attached.equals(vine)) {
            column.set(vineY, attached);
        }
    }

    public boolean isAir(int x, int y, int z, int originX, int originZ, Hunk<NativeBlockState> currentData) {
        String material = IrisProceduralBlocks.materialKey(getPostBlock(x, y, z, originX, originZ, currentData));
        return material.equals("minecraft:air") || material.equals("minecraft:cave_air");
    }

    public boolean hasGravity(int x, int y, int z, int originX, int originZ, Hunk<NativeBlockState> currentData) {
        String material = IrisProceduralBlocks.materialKey(getPostBlock(x, y, z, originX, originZ, currentData));
        return material.equals("minecraft:sand") || material.equals("minecraft:red_sand") || material.endsWith("_concrete_powder");
    }

    public boolean isSolid(int x, int y, int z, int originX, int originZ, Hunk<NativeBlockState> currentData) {
        NativeBlockState state = getPostBlock(x, y, z, originX, originZ, currentData);
        return BlockStates.isSolid(state) && !BlockStates.isVineBlock(state);
    }

    public boolean isSolidNonSlab(int x, int y, int z, int originX, int originZ, Hunk<NativeBlockState> currentData) {
        NativeBlockState state = getPostBlock(x, y, z, originX, originZ, currentData);
        return BlockStates.isSolid(state) && !IrisProceduralBlocks.materialKey(state).endsWith("_slab");
    }

    public boolean isAirOrWater(int x, int y, int z, int originX, int originZ, Hunk<NativeBlockState> currentData) {
        String material = IrisProceduralBlocks.materialKey(getPostBlock(x, y, z, originX, originZ, currentData));
        return material.equals("minecraft:water") || material.equals("minecraft:air") || material.equals("minecraft:cave_air");
    }

    public boolean isSlab(int x, int y, int z, int originX, int originZ, Hunk<NativeBlockState> currentData) {
        return IrisProceduralBlocks.materialKey(getPostBlock(x, y, z, originX, originZ, currentData)).endsWith("_slab");
    }

    public boolean isSnowLayer(int x, int y, int z, int originX, int originZ, Hunk<NativeBlockState> currentData) {
        return IrisProceduralBlocks.materialKey(getPostBlock(x, y, z, originX, originZ, currentData)).equals("minecraft:snow");
    }

    public boolean isWater(int x, int y, int z, int originX, int originZ, Hunk<NativeBlockState> currentData) {
        return IrisProceduralBlocks.materialKey(getPostBlock(x, y, z, originX, originZ, currentData)).equals("minecraft:water");
    }

    public boolean isWaterOrWaterlogged(int x, int y, int z, int originX, int originZ, Hunk<NativeBlockState> currentData) {
        NativeBlockState state = getPostBlock(x, y, z, originX, originZ, currentData);
        return IrisProceduralBlocks.materialKey(state).equals("minecraft:water") || "true".equals(IrisProceduralBlocks.propertyValue(state, "waterlogged"));
    }

    public boolean isLiquid(int x, int y, int z, int originX, int originZ, Hunk<NativeBlockState> currentData) {
        return IrisProceduralBlocks.hasProperty(getPostBlock(x, y, z, originX, originZ, currentData), "level");
    }

    private boolean protectedHydrology(int x, int y, int z) {
        Engine engine = getEngine();
        EngineMantle mantle = engine == null ? null : engine.getMantle();
        if (mantle == null) {
            return false;
        }
        return HydrologyCaveStorage.getIfPresent(mantle.getMantle(), x, y, z) != null;
    }

    public void setPostBlock(int x, int y, int z, NativeBlockState state, int originX, int originZ, Hunk<NativeBlockState> currentData) {
        int localX = x - originX;
        int localZ = z - originZ;

        if (localX < 0 || localZ < 0 || localX >= currentData.getWidth() || localZ >= currentData.getDepth() || y < 0 || y >= currentData.getHeight()
                || protectedHydrology(x, y, z)) {
            return;
        }

        currentData.set(localX, y, localZ, state);
    }

    /**
     * Neighbour columns can sit one block outside this chunk, and the blocks of an adjacent chunk are not
     * available while generating this one. Resolve the hunk index relative to the chunk origin and let
     * getClosest clamp to the nearest in-chunk column instead of wrapping to the opposite chunk edge.
     */
    public NativeBlockState getPostBlock(int x, int y, int z, int originX, int originZ, Hunk<NativeBlockState> output) {
        NativeBlockState state = output.getClosest(x - originX, y, z - originZ);

        return state == null ? AIR.get() : state;
    }

    /**
     * The chunk-wide inputs of the post pass: the hunk being edited, the height plane padded by one column on
     * every side (see {@link #heightPlane}), the matching hydrology plane, and the dimension's wall and slab toggles.
     */
    record PostChunk(Hunk<NativeBlockState> data, ChunkContext context, int[] heights, boolean[] rivers, int planeWidth,
                     boolean walls, boolean slabs) {
    }

    /**
     * The column being post-processed: its world position, the hunk origin, the heights of its four
     * neighbours, and its surface height {@code surfaceY}, which each step may move. One instance walks a
     * whole chunk so the pass allocates nothing per column.
     */
    private final class PostColumn {
        private final PostChunk chunk;
        private final Hunk<NativeBlockState> data;
        private int localX;
        private int localZ;
        private int x;
        private int z;
        private int originX;
        private int originZ;
        private int eastHeight;
        private int southHeight;
        private int westHeight;
        private int northHeight;
        private int fluidHeight;
        private boolean river;
        private int surfaceY;

        private PostColumn(PostChunk chunk) {
            this.chunk = chunk;
            this.data = chunk.data();
        }

        private PostColumn moveTo(int localX, int localZ, int x, int z) {
            this.localX = localX;
            this.localZ = localZ;
            this.x = x;
            this.z = z;
            this.originX = x - localX;
            this.originZ = z - localZ;
            int planeWidth = chunk.planeWidth();
            int center = (localZ + 1) * planeWidth + localX + 1;
            int[] heights = chunk.heights();
            this.surfaceY = heights[center];
            this.eastHeight = heights[center + 1];
            this.southHeight = heights[center + planeWidth];
            this.westHeight = heights[center - 1];
            this.northHeight = heights[center - planeWidth];
            this.fluidHeight = (int) Math.round(getComplex().getWaterHeadStream().get(x, z));
            this.river = skipsHydrologyColumn(chunk.rivers(), center, planeWidth);
            return this;
        }

        private int solidAt(int y) {
            return BlockStates.isSolid(block(y)) ? 1 : 0;
        }

        private int countNeighboursAt(int height) {
            return (eastHeight == height ? 1 : 0) + (southHeight == height ? 1 : 0) + (westHeight == height ? 1 : 0) + (northHeight == height ? 1 : 0);
        }

        private int countNeighboursBelow(int height) {
            return (eastHeight < height ? 1 : 0) + (southHeight < height ? 1 : 0) + (westHeight < height ? 1 : 0) + (northHeight < height ? 1 : 0);
        }

        private boolean hasSolidStepUp() {
            int step = surfaceY + 1;
            return (eastHeight == step && isSolidNonSlab(x + 1, eastHeight, z, originX, originZ, data))
                    || (southHeight == step && isSolidNonSlab(x, southHeight, z + 1, originX, originZ, data))
                    || (westHeight == step && isSolidNonSlab(x - 1, westHeight, z, originX, originZ, data))
                    || (northHeight == step && isSolidNonSlab(x, northHeight, z - 1, originX, originZ, data));
        }

        private boolean isAir(int y) {
            return IrisPostModifier.this.isAir(x, y, z, originX, originZ, data);
        }

        private NativeBlockState block(int y) {
            return block(x, y, z);
        }

        private NativeBlockState block(int blockX, int y, int blockZ) {
            return getPostBlock(blockX, y, blockZ, originX, originZ, data);
        }

        private void set(int y, NativeBlockState state) {
            setPostBlock(x, y, z, state, originX, originZ, data);
        }
    }
}
