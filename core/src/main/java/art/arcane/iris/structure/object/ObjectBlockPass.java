package art.arcane.iris.structure.object;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.block.BlockDataMergeSupport;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.decoration.IrisProceduralBlocks;

import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.block.BlockStates;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.math.BlockPosition;
import art.arcane.volmlib.util.matter.MatterMarker;

import java.util.Optional;
import java.util.function.BiConsumer;

final class ObjectBlockPass {

    private final BiConsumer<BlockPosition, NativeBlockState> listener;

    private final PlacementContext context;
    private final PlacementState state;
    private final ObjectPlacementBake bake;
    private final PlacementPalette palette;
    private final String[] markers;
    private final PlacementLifecycle lifecycle;
    private final boolean warped;
    private final boolean hasEdits;
    private final CNG surfaceWarp;
    private final double warpHalf;
    private final boolean waterlogCandidate;
    private final double[] exact;
    private final int[] tileBlocks;
    private final TileData[] tileValues;
    private int tileCursor;

    ObjectBlockPass(
            PlacementContext context,
            PlacementState state,
            PlacementLifecycle lifecycle,
            BiConsumer<BlockPosition, NativeBlockState> listener
    ) {
        this.context = context;
        this.state = state;
        this.lifecycle = lifecycle;
        this.listener = listener;
        this.bake = state.bake;
        this.palette = state.palette;
        this.markers = state.config.getMarkers().isNotEmpty() && state.placer.getEngine() != null
                ? ObjectMarkerPlacement.resolve(context, state.config, bake) : null;
        this.warped = !state.config.getWarp().isFlat();
        this.hasEdits = !state.config.getEdit().isEmpty();
        this.surfaceWarp = warped ? state.config.getSurfaceWarp(context.rng, context.runtime.scopeFor(context.self.getLoader())) : null;
        this.warpHalf = warped ? state.config.getWarp().getMultiplier() / 2D : 0D;
        this.waterlogCandidate = state.config.isWaterloggable() || state.config.isUnderwater();
        this.exact = warped || hasEdits ? bake.exact(context.self, state.spin) : null;
        this.tileBlocks = bake.tileBlocks();
        this.tileValues = bake.tileValues();
    }

    /** Places every baked block in order, stopping as soon as a block-written hook rejects the placement. */
    void process() {
        int count = bake.count();
        for (int index = 0; index < count; index++) {
            TileData tile = nextTile(index);
            if (!placeBlock(index, tile)) {
                return;
            }
        }
    }

    private TileData nextTile(int index) {
        if (tileBlocks != null && tileCursor < tileBlocks.length && tileBlocks[tileCursor] == index) {
            return tileValues[tileCursor++];
        }
        return null;
    }

    /** Returns false once the placement was rejected; skipped blocks keep the pass going. */
    private boolean placeBlock(int index, TileData bakedTile) {
        int entry = bake.paletteIndex(index);
        NativeBlockState data = palette.decayed(entry);
        TileData tile = bakedTile;
        boolean edited = false;
        if (hasEdits) {
            EditResult result = applyEdits(exact, index, data, tile);
            data = result.data();
            tile = result.tile();
            edited = result.edited();
        }

        PlacementPalette.Facts facts = edited ? palette.factsOf(data) : palette.facts(entry);
        NativeBlockState rotated = facts.rotated();
        if (rotated == null) {
            return true;
        }
        int xx = context.x + bake.offsetX(index);
        int yy = state.y + bake.offsetY(index);
        int zz = context.z + bake.offsetZ(index);
        if (warped) {
            double exactX = exact[index * 3];
            double exactY = exact[index * 3 + 1];
            double exactZ = exact[index * 3 + 2];
            xx = (int) (xx + surfaceWarp.fitDouble(-warpHalf, warpHalf, exactX + context.x, exactY + state.y, exactZ + context.z));
            zz = (int) (zz + surfaceWarp.fitDouble(-warpHalf, warpHalf, exactZ + context.z, exactY + state.y, exactX + context.x));
        }

        if (state.paintProjection != null) {
            int surface = state.paintProjection.surfaceY(xx, zz);
            if (surface == IrisPaintSurfaceProjection.MISSING) {
                return true;
            }
            if (!BlockStates.isVineBlock(rotated)) {
                yy = bake.offsetY(index) + Math.floorDiv(context.self.h, 2) + surface + state.yrand;
            }
        }

        if (state.config.isMeld() && !is(ObjectPlaceMode.STRUCTURE_PIECE) && !state.placer.isSolid(xx, yy, zz)) {
            return true;
        }

        boolean canopy = bake.canopy(index);
        if (canopy && !state.placer.beginTreeCanopy(new BlockPosition(xx, yy, zz))) {
            return true;
        }
        try {
            return writeBlock(index, facts, tile, xx, yy, zz);
        } finally {
            if (canopy) {
                state.placer.endTreeCanopy();
            }
        }
    }

    private boolean writeBlock(int index, PlacementPalette.Facts facts, TileData tile, int xx, int yy, int zz) {
        NativeBlockState data = facts.rotated();
        if (facts.waterloggable()) {
            data = waterlogCandidate || facts.authoredWaterlogged()
                    ? IrisProceduralBlocks.normalizeWaterlogging(data, state.placer.get(xx, yy, zz), waterlogCandidate)
                    : facts.dry();
        }

        if (!is(ObjectPlaceMode.STRUCTURE_PIECE) && BlockStates.isVineBlock(data)) {
            data = attachVineFaces(state.placer, data, xx, yy, zz);
        }

        String marker = markers == null ? null : markers[index];
        if (handleCustomData(data, facts.air(), tile, marker, xx, yy, zz)) {
            lifecycle.run(PlacementStage.BLOCK_WRITTEN, context, state, new PlacementBlockWrite(xx, yy, zz, data));
            return !state.isRejected();
        }
        return true;
    }

    private boolean is(ObjectPlaceMode mode) {
        return state.config.getMode() == mode;
    }

    static boolean shouldPlaceObjectBlock(boolean rawStructurePiece, boolean air, boolean wouldReplace) {
        return !wouldReplace && (rawStructurePiece || !air);
    }

    private boolean handleCustomData(NativeBlockState data, boolean air, TileData tile, String marker, int xx, int yy, int zz) {
        // Short-circuit order matters for cost only: the mantle read is paid solely
        // for vine blocks and leaves. Both operands are pure, so the value is unchanged.
        boolean wouldReplace = !is(ObjectPlaceMode.STRUCTURE_PIECE) && readsExistingBlock(data)
                && keepsExisting(data, state.placer.get(xx, yy, zz));
        boolean place = shouldPlaceObjectBlock(is(ObjectPlaceMode.STRUCTURE_PIECE), air, wouldReplace);
        if (data.isCustom() || place) {
            state.placer.set(xx, yy, zz, data);
            if (tile != null) {
                state.placer.setTile(xx, yy, zz, tile);
            }
            if (marker != null) {
                state.placer.setData(xx, yy, zz, new MatterMarker(marker));
            }
            if (listener != null) {
                listener.accept(new BlockPosition(xx, yy, zz), data);
            }
            return true;
        }
        return false;
    }

    private static boolean readsExistingBlock(NativeBlockState data) {
        return BlockStates.isVineBlock(data) || BlockStates.isLeaves(data);
    }

    /** Vines never replace solid blocks, and leaves never cut a log: the trunk above the cut would float. */
    static boolean keepsExisting(NativeBlockState data, NativeBlockState existing) {
        return BlockStates.isVineBlock(data) ? BlockStates.isSolid(existing) : BlockStates.isLeaves(data) && BlockStates.isLog(existing);
    }

    private EditResult applyEdits(double[] exact, int index, NativeBlockState data, TileData tile) {
        double exactX = exact[index * 3];
        double exactY = exact[index * 3 + 1];
        double exactZ = exact[index * 3 + 2];
        boolean edited = false;
        for (IrisObjectReplace j : state.config.getEdit()) {
            if (context.rng.chance(j.getChance())) {
                for (NativeBlockState k : j.getFind(context.rdata)) {
                    if (j.isExact() ? k.matches(data) : IrisObjectShaping.materialKey(k).equals(IrisObjectShaping.materialKey(data))) {
                        NativeBlockState newData = j.getReplace(context.rng, exactX + context.x, exactY + state.y, exactZ + context.z, context.runtime);

                        boolean sameMaterial = IrisObjectShaping.materialKey(newData).equals(IrisObjectShaping.materialKey(data));
                        if (sameMaterial && !(newData.isCustom() || data.isCustom()))
                            data = BlockDataMergeSupport.merge(data, newData);
                        else
                            data = newData;
                        edited = true;

                        Optional<TileData> t = j.getReplace().getTile(context.rng, context.x, state.y, context.z, context.rdata);
                        if (t.isPresent()) {
                            tile = t.get();
                        } else if (!sameMaterial) {
                            tile = null;
                        }
                    }
                }
            }
        }
        return new EditResult(data, tile, edited);
    }

    static NativeBlockState normalizePlacedWaterlogging(NativeBlockState state, IObjectPlacer placer,
                                                        int x, int y, int z, boolean enabled) {
        if (state == null || !IrisProceduralBlocks.hasProperty(state, "waterlogged")) {
            return state;
        }
        if (!enabled && !"true".equals(IrisProceduralBlocks.propertyValue(state, "waterlogged"))) {
            return IrisProceduralBlocks.normalizeWaterlogging(state, null, false);
        }
        return IrisProceduralBlocks.normalizeWaterlogging(state, placer.get(x, y, z), enabled);
    }

    static NativeBlockState attachVineFaces(IObjectPlacer placer, NativeBlockState data, int x, int y, int z) {
        NativeBlockState result = data;
        for (String face : IrisProceduralBlocks.FACE_PROPERTIES) {
            if (!IrisProceduralBlocks.hasProperty(data, face)) {
                continue;
            }
            int[] mod = IrisProceduralBlocks.faceOffset(face);
            NativeBlockState facing = placer.get(x + mod[0], y + mod[1], z + mod[2]);
            if (BlockStates.isSolid(facing) && !BlockStates.isVineBlock(facing)) {
                result = result.withProperty(face, "true");
            }
        }
        return result;
    }

    private record EditResult(NativeBlockState data, TileData tile, boolean edited) {}
}
