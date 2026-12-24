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
import art.arcane.iris.generation.block.B;
import art.arcane.iris.structure.layout.ShapedGround;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.scheduling.PrecisionStopwatch;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

public class IrisPostModifier extends EngineAssignedModifier<NativeBlockState> {
    private static final BoundBlockState AIR = BoundBlockState.of("AIR");

    private final RNG rng;

    public IrisPostModifier(Engine engine) {
        super(engine, "Post");
        rng = new RNG(getEngine().getSeedManager().getPost());
    }

    @Override
    public void onModify(int x, int z, Hunk<NativeBlockState> output, boolean multicore, ChunkContext context) {
        PrecisionStopwatch p = PrecisionStopwatch.start();
        // The post stage runs sequentially on production (multicore false); an uncontended
        // monitor per probe is still a monitor times ~10k probes per chunk.
        Hunk<NativeBlockState> sync = multicore ? output.synchronize() : output;
        int width = output.getWidth();
        int depth = output.getDepth();
        int planeWidth = width + 2;
        int[] heights = heightPlane(x, z, width, depth, planeWidth);
        boolean[] rivers = waterPlane(getComplex().getWaterRoleStream(), x, z, width, depth);
        IrisDimension dimension = getDimension();
        boolean walls = dimension.isPostProcessingWalls();
        boolean slabs = dimension.isPostProcessingSlabs();
        PostChanges changes = new PostChanges();
        context.setPostChanges(changes);
        for (int i = 0; i < width; i++) {
            for (int j = 0; j < depth; j++) {
                try {
                    post(i, j, sync, i + x, j + z, context, heights, rivers, planeWidth, walls, slabs, changes);
                } catch (Throwable e) {
                    GenerationFailures.skipPlacement(e, "post", "column", i + x, -1, j + z, "none");
                }
            }
        }

        getEngine().getMetrics().getPost().put(p.getMilliseconds());
    }

    /** Takes back what the stage did to ground a structure shaped: it ran before the chunk's structures were known. */
    public void leaveShapedGround(int x, int z, Hunk<NativeBlockState> output, ChunkContext context) {
        PostChanges changes = context.getPostChanges();
        if (changes != null) {
            changes.undo(ShapedGround.of(getEngine().getMantle().getMantle(), x >> 4, z >> 4), output);
        }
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

    private void post(int currentPostX, int currentPostZ, Hunk<NativeBlockState> currentData, int x, int z, ChunkContext context, int[] heights, boolean[] rivers, int planeWidth, boolean walls, boolean slabs, PostChanges changes) {
        // x/z are world coordinates, the hunk is indexed relative to this chunk origin.
        int originX = x - currentPostX;
        int originZ = z - currentPostZ;
        int center = (currentPostZ + 1) * planeWidth + currentPostX + 1;
        int h = heights[center];
        int ha = heights[center + 1];
        int hb = heights[center + planeWidth];
        int hc = heights[center - 1];
        int hd = heights[center - planeWidth];
        int fluidHeight = (int) Math.round(getComplex().getWaterHeadStream().get(x, z));
        boolean river = skipsHydrologyColumn(rivers, center, planeWidth);

        // Floating Nibs
        int g = 0;

        if (h < 1) {
            return;
        }

        g += ha < h - 1 ? 1 : 0;
        g += hb < h - 1 ? 1 : 0;
        g += hc < h - 1 ? 1 : 0;
        g += hd < h - 1 ? 1 : 0;

        if (!river && g == 4 && isAir(x, h - 1, z, originX, originZ, currentData)) {
            setPostBlock(x, h, z, AIR.get(), originX, originZ, currentData, changes);

            for (int i = h - 1; i > 0; i--) {
                if (!isAir(x, i, z, originX, originZ, currentData)) {
                    h = i;
                    break;
                }
            }
        }

        // Nibs
        g = 0;
        g += ha == h - 1 ? 1 : 0;
        g += hb == h - 1 ? 1 : 0;
        g += hc == h - 1 ? 1 : 0;
        g += hd == h - 1 ? 1 : 0;

        if (river) {
            g = -1;
        }

        if (g >= 4) {
            NativeBlockState bcState = getPostBlock(x, h, z, originX, originZ, currentData);
            NativeBlockState bState = getPostBlock(x, h + 1, z, originX, originZ, currentData);

            if (bState.isOccluding() && bState.isSolid()) {
                if (bcState.isSolid()) {
                    setPostBlock(x, h, z, bState, originX, originZ, currentData, changes);
                    h--;
                }
            }
        } else if (!river) {
            // Potholes
            g = 0;
            g += ha == h + 1 ? 1 : 0;
            g += hb == h + 1 ? 1 : 0;
            g += hc == h + 1 ? 1 : 0;
            g += hd == h + 1 ? 1 : 0;

            if (g >= 4) {
                NativeBlockState ba = getPostBlock(x, ha, z, originX, originZ, currentData);
                NativeBlockState bb = getPostBlock(x, hb, z, originX, originZ, currentData);
                NativeBlockState bc = getPostBlock(x, hc, z, originX, originZ, currentData);
                NativeBlockState bd = getPostBlock(x, hd, z, originX, originZ, currentData);
                g = 0;
                g = B.isSolid(ba) ? g + 1 : g;
                g = B.isSolid(bb) ? g + 1 : g;
                g = B.isSolid(bc) ? g + 1 : g;
                g = B.isSolid(bd) ? g + 1 : g;

                if (g >= 3) {
                    setPostBlock(x, h + 1, z, getPostBlock(x, h, z, originX, originZ, currentData), originX, originZ, currentData, changes);
                    h++;
                }
            }
        }

        // Wall Patcher
        IrisBiome biome = context.getBiome().get(currentPostX, currentPostZ);

        // Neighbour heights come from trueHeight, which excludes fluid, so every coastal column reads a
        // seaward drop and would have its beach surface replaced with the wall palette.
        if (walls && !river && !biome.isShore()) {
            if (!biome.getWall().getPalette().isEmpty()) {
                if (ha < h - 2 || hb < h - 2 || hc < h - 2 || hd < h - 2) {
                    boolean brokeGround = false;
                    int max = Math.abs(Math.max(h - ha, Math.max(h - hb, Math.max(h - hc, h - hd))));

                    for (int i = h; i > h - max; i--) {
                        NativeBlockState d = biome.getWall().get(rng, x + i, i + h, z + i, getComplex().getPackRuntime());

                        if (d != null) {
                            if (isAirOrWater(x, i, z, originX, originZ, currentData)) {
                                if (brokeGround) {
                                    break;
                                }

                                continue;
                            }

                            setPostBlock(x, i, z, d, originX, originZ, currentData, changes);
                            brokeGround = true;
                        }
                    }
                }
            }
        }

        // Slab
        if (slabs && !river && isSolid(x, h, z, originX, originZ, currentData)) {
            //@builder
            if ((ha == h + 1 && isSolidNonSlab(x + 1, ha, z, originX, originZ, currentData))
                    || (hb == h + 1 && isSolidNonSlab(x, hb, z + 1, originX, originZ, currentData))
                    || (hc == h + 1 && isSolidNonSlab(x - 1, hc, z, originX, originZ, currentData))
                    || (hd == h + 1 && isSolidNonSlab(x, hd, z - 1, originX, originZ, currentData)))
            //@done
            {
                IrisSlopeClip sc = biome.getSlab().getSlopeCondition();
                NativeBlockState d = sc.isValid(getComplex().getSlopeStream().get(x, z)) ? biome.getSlab().get(rng, x, h, z, getComplex().getPackRuntime()) : null;

                if (d != null) {
                    boolean cancel = B.isAir(d);

                    if (IrisProceduralBlocks.materialKey(d).equals("minecraft:snow") && h + 1 <= fluidHeight) {
                        cancel = true;
                    }

                    if (isSnowLayer(x, h, z, originX, originZ, currentData)) {
                        cancel = true;
                    }

                    if (!cancel && isAirOrWater(x, h + 1, z, originX, originZ, currentData)) {
                        setPostBlock(x, h + 1, z, d, originX, originZ, currentData, changes);
                        h++;
                    }
                }
            }
        }

        // Waterlogging
        NativeBlockState b = getPostBlock(x, h, z, originX, originZ, currentData);

        if (IrisProceduralBlocks.hasProperty(b, "waterlogged")) {
            boolean w = false;

            if (h <= fluidHeight + 1) {
                if (isWaterOrWaterlogged(x, h + 1, z, originX, originZ, currentData)) {
                    w = true;
                } else if ((isWaterOrWaterlogged(x + 1, h, z, originX, originZ, currentData) || isWaterOrWaterlogged(x - 1, h, z, originX, originZ, currentData) || isWaterOrWaterlogged(x, h, z + 1, originX, originZ, currentData) || isWaterOrWaterlogged(x, h, z - 1, originX, originZ, currentData))) {
                    w = true;
                }
            }

            if (w != "true".equals(IrisProceduralBlocks.propertyValue(b, "waterlogged"))) {
                setPostBlock(x, h, z, b.withProperty("waterlogged", String.valueOf(w)), originX, originZ, currentData, changes);
            }
        }

        // Foliage
        b = getPostBlock(x, h + 1, z, originX, originZ, currentData);

        if (B.isVineBlock(b)) {
            NativeBlockState result = b;
            int finalH = h + 1;

            for (String face : IrisProceduralBlocks.FACE_PROPERTIES) {
                if (!IrisProceduralBlocks.hasProperty(b, face)) {
                    continue;
                }
                int[] mod = IrisProceduralBlocks.faceOffset(face);
                NativeBlockState d = getPostBlock(x + mod[0], finalH + mod[1], z + mod[2], originX, originZ, currentData);
                result = result.withProperty(face, String.valueOf(!B.isAir(d) && !B.isVineBlock(d)));
            }
            if (!result.equals(b)) {
                setPostBlock(x, h + 1, z, result, originX, originZ, currentData, changes);
            }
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
        NativeBlockState d = getPostBlock(x, y, z, originX, originZ, currentData);
        return B.isSolid(d) && !B.isVineBlock(d);
    }

    public boolean isSolidNonSlab(int x, int y, int z, int originX, int originZ, Hunk<NativeBlockState> currentData) {
        NativeBlockState d = getPostBlock(x, y, z, originX, originZ, currentData);
        return B.isSolid(d) && !IrisProceduralBlocks.materialKey(d).endsWith("_slab");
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
        NativeBlockState d = getPostBlock(x, y, z, originX, originZ, currentData);
        return IrisProceduralBlocks.materialKey(d).equals("minecraft:water") || "true".equals(IrisProceduralBlocks.propertyValue(d, "waterlogged"));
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

    private void setPostBlock(int x, int y, int z, NativeBlockState d, int originX, int originZ, Hunk<NativeBlockState> currentData, PostChanges changes) {
        int lx = x - originX;
        int lz = z - originZ;

        if (lx < 0 || lz < 0 || lx >= currentData.getWidth() || lz >= currentData.getDepth() || y < 0 || y >= currentData.getHeight()
                || protectedHydrology(x, y, z)) {
            return;
        }

        changes.add(lx, y, lz, currentData.get(lx, y, lz), d);
        currentData.set(lx, y, lz, d);
    }

    /**
     * Neighbour columns can sit one block outside this chunk, and the blocks of an adjacent chunk are not
     * available while generating this one. Resolve the hunk index relative to the chunk origin and let
     * getClosest clamp to the nearest in-chunk column instead of wrapping to the opposite chunk edge.
     */
    public NativeBlockState getPostBlock(int x, int y, int z, int originX, int originZ, Hunk<NativeBlockState> h) {
        NativeBlockState b = h.getClosest(x - originX, y, z - originZ);

        return b == null ? AIR.get() : b;
    }
}
