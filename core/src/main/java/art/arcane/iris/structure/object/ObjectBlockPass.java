package art.arcane.iris.structure.object;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.block.BlockDataMergeSupport;
import art.arcane.iris.generation.block.BoundBlockState;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.iris.world.loot.LootDraw;

import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.block.B;
import art.arcane.volmlib.util.math.BlockPosition;
import art.arcane.volmlib.util.matter.MatterMarker;
import art.arcane.volmlib.util.matter.slices.UpdateMatter;

import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;

final class ObjectBlockPass {
    private static final long LOOT_SALT = 0x5F1D_36C5L;
    /** How far below or above the object petals and the like may still end up on a slope. */
    private static final int LITTER_FALL = 8;
    private static final BoundBlockState AIR = BoundBlockState.of("AIR");
    private static final BoundBlockState WATER = BoundBlockState.of("WATER");

    private final BiConsumer<BlockPosition, NativeBlockState> listener;

    private final PlacementContext context;
    private final PlacementState state;
    private final ObjectPlacementBake bake;
    private final PlacementPalette palette;
    private final String[] markers;
    private final PlacementLifecycle lifecycle;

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
    }

    void process() {
        PlacementWarp warp = PlacementWarp.of(context, state);
        boolean warped = warp != null;
        boolean hasEdits = !state.config.getEdit().isEmpty();
        boolean waterlogCandidate = state.config.isWaterloggable() || state.config.isUnderwater();
        double[] exact = warped || hasEdits ? bake.exact(context.self, state.spin) : null;
        int count = bake.count();
        PlacementContents contents = bake.contents();
        clear(contents, warp, waterlogCandidate);

        var attachments = bake.attachments();
        var delayed = attachments.isEmpty() ? null : attachments.keySet().iterator();
        var written = attachments.isEmpty() ? null : new java.util.HashSet<BlockPosition>();
        for (int pass = 0; pass < count + attachments.size(); pass++) {
            int index = pass < count ? pass : delayed.next();
            if (pass < count && delayed != null && attachments.containsKey(index)) continue;
            int entry = bake.paletteIndex(index);
            ObjectFixture fixture = contents.fixtures().get(index);
            TileData tile = fixture == null || !fixture.single() ? bake.tile(index) : null;

            NativeBlockState data = palette.decayed(entry);
            boolean edited = false;
            if (hasEdits) {
                EditResult result = applyEdits(exact, index, data, tile);
                data = result.data();
                tile = result.tile();
                edited = result.edited();
                if (fixture != null && edited && !IrisObjectShaping.materialKey(data).equals(IrisObjectShaping.materialKey(palette.decayed(entry)))) {
                    fixture = ObjectFixture.of(List.of(), null, fixture.marker(), List.of());
                }
            }

            PlacementPalette.Facts facts = edited ? palette.factsOf(data) : palette.facts(entry);
            NativeBlockState rotated = facts.rotated();
            if (rotated == null) {
                continue;
            }
            int xx = context.x + bake.offsetX(index);
            int yy = state.y + bake.offsetY(index);
            int zz = context.z + bake.offsetZ(index);
            ObjectPlacementBake.Attachment attachment = pass < count ? null : attachments.get(index);
            boolean litter = attachment != null && attachment.liesOnGround() && context.automatic && context.caveResult == null
                    && state.paintProjection == null;
            if (state.settled != null && !litter) {
                int rise = state.settled.rise(bake.source(index));
                if (rise == SettledParts.LEFT_OUT) {
                    continue;
                }
                yy += rise;
            }

            if (warped) {
                double exactX = exact[index * 3];
                double exactY = exact[index * 3 + 1];
                double exactZ = exact[index * 3 + 2];
                xx = warp.x(xx, exactX, exactY, exactZ, context.x, state.y, context.z);
                zz = warp.z(zz, exactX, exactY, exactZ, context.x, state.y, context.z);
            }

            if (state.paintProjection != null) {
                int surface = state.paintProjection.surfaceY(xx, zz);
                if (surface == IrisPaintSurfaceProjection.MISSING) {
                    continue;
                }
                if (!B.isVineBlock(rotated)) {
                    yy = bake.offsetY(index) + Math.floorDiv(context.self.h, 2) + surface + state.yrand;
                }
            }

            if (litter) {
                int ground = state.placer.getHighest(xx, zz, context.self.getLoader(), state.config.isUnderwater());
                if (Math.abs(ground + 1 - yy) > LITTER_FALL || state.placer.isCarved(xx, ground, zz)
                        || !state.config.isUnderwater() && state.placer.isUnderwater(xx, zz)) {
                    continue;
                }
                yy = ground + 1;
            }

            if (state.config.isMeld() && !is(ObjectPlaceMode.STRUCTURE_PIECE) && !state.placer.isSolid(xx, yy, zz)) {
                continue;
            }

            if (attachment != null) {
                if (!attachment.adjacent()) continue;
                NativeBlockState target = state.placer.get(xx, yy, zz);
                boolean canSubmerge = facts.waterloggable() && (waterlogCandidate || facts.authoredWaterlogged());
                if (target != null && !B.isAir(target) && !(canSubmerge && B.isWater(target))) continue;
                int sx = xx + attachment.dx(), sy = yy + attachment.dy(), sz = zz + attachment.dz();
                if (attachment.ground() ? !state.placer.isSurfaceSolid(sx, sy, sz)
                        : !written.contains(new BlockPosition(sx, sy, sz))) continue;
            }

            boolean canopy = bake.canopy(index);
            boolean covered = canopy && !state.placer.beginTreeCanopy(new BlockPosition(xx, yy, zz));
            if (covered && !state.placer.beginCovered(new BlockPosition(xx, yy, zz))) {
                continue;
            }

            try {
                data = rotated;
                if (facts.waterloggable()) {
                    data = waterlogCandidate || facts.authoredWaterlogged()
                            ? IrisProceduralBlocks.normalizeWaterlogging(data, state.placer.get(xx, yy, zz), waterlogCandidate)
                            : facts.dry();
                }

                if (!is(ObjectPlaceMode.STRUCTURE_PIECE) && B.isVineBlock(data)) {
                    data = attachVineFaces(state.placer, data, xx, yy, zz);
                }
                if (covered) {
                    writeCovered(data, xx, yy, zz);
                    continue;
                }

                String marker = markers == null ? null : markers[index];
                String table = null;
                if (fixture != null) {
                    marker = fixture.marker() == null ? marker : fixture.marker();
                    table = rolledTable(fixture, xx, yy, zz);
                    if (tile == null) {
                        tile = FixtureTiles.of(data, fixture, B.isStorageChest(data) ? null : table, lootSeed(xx, yy, zz));
                    }
                }
                if (handleCustomData(data, facts.air(), tile, marker, xx, yy, zz)) {
                    if (table != null && B.isStorageChest(data)) {
                        state.placer.setLoot(xx, yy, zz, context.self.getLoadKey(), table, context.rdata);
                    }
                    // Setting the block again when the chunk loads would empty a saved tile.
                    if (facts.villagePoint() && tile == null) {
                        state.placer.setData(xx, yy, zz, UpdateMatter.ON);
                    }
                    if (written != null && !facts.air()) written.add(new BlockPosition(xx, yy, zz));
                    lifecycle.run(PlacementStage.BLOCK_WRITTEN, context, state, new PlacementBlockWrite(xx, yy, zz, data));
                    if (state.isRejected()) {
                        return;
                    }
                }
            } finally {
                if (covered) {
                    state.placer.endCovered();
                } else if (canopy) {
                    state.placer.endTreeCanopy();
                }
            }
        }
    }

    /** Empties the object's cleared positions, before its blocks so a warped wall still closes. */
    private void clear(PlacementContents contents, PlacementWarp warp, boolean keepsWater) {
        int[] cleared = contents.cleared();
        for (int index = 0; index < cleared.length; index += 3) {
            int offsetX = cleared[index];
            int offsetY = cleared[index + 1];
            int offsetZ = cleared[index + 2];
            int x = context.x + offsetX;
            int y = state.y + offsetY;
            int z = context.z + offsetZ;
            if (warp != null) {
                x = warp.x(x, offsetX, offsetY, offsetZ, context.x, state.y, context.z);
                z = warp.z(z, offsetX, offsetY, offsetZ, context.x, state.y, context.z);
            }
            if (state.paintProjection != null) {
                int surface = state.paintProjection.surfaceY(x, z);
                if (surface == IrisPaintSurfaceProjection.MISSING) {
                    continue;
                }
                y = offsetY + Math.floorDiv(context.self.h, 2) + surface + state.yrand;
            }
            NativeBlockState emptied = keepsWater && isFlooded(x, y, z) ? WATER.get() : AIR.get();
            state.placer.set(x, y, z, emptied);
            context.report(x, y, z, emptied);
        }
    }

    private boolean isFlooded(int x, int y, int z) {
        return B.isWater(state.placer.get(x, y, z))
                || state.placer.isUnderwater(x, z) && y <= state.placer.getFluidHeight(x, z);
    }

    /** The one table a container is filled from, the same one every time it is placed there. */
    private String rolledTable(ObjectFixture fixture, int x, int y, int z) {
        List<String> tables = fixture.loot();
        return tables.isEmpty() ? null : tables.get((int) Math.floorMod(lootSeed(x, y, z), (long) tables.size()));
    }

    private long lootSeed(int x, int y, int z) {
        Engine engine = state.placer.getEngine();
        long world = engine == null ? 0 : engine.getSeedManager().getLoot();
        return LootDraw.containerSeed(world ^ LOOT_SALT, x, y, z);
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
        if (wouldReplace && state.placer.beginCovered(new BlockPosition(xx, yy, zz))) {
            try {
                writeCovered(data, xx, yy, zz);
            } finally {
                state.placer.endCovered();
            }
        }
        return false;
    }

    private void writeCovered(NativeBlockState data, int x, int y, int z) {
        state.placer.set(x, y, z, data);
        if (listener != null) {
            listener.accept(new BlockPosition(x, y, z), data);
        }
    }

    private static boolean readsExistingBlock(NativeBlockState data) {
        return B.isVineBlock(data) || B.isLeaves(data);
    }

    /** Vines never replace solid blocks, and leaves never cut a log: the trunk above the cut would float. */
    static boolean keepsExisting(NativeBlockState data, NativeBlockState existing) {
        return B.isVineBlock(data) ? B.isSolid(existing) : B.isLeaves(data) && B.isLog(existing);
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
            if (B.isSolid(facing) && !B.isVineBlock(facing)) {
                result = result.withProperty(face, "true");
            }
        }
        return result;
    }

    private record EditResult(NativeBlockState data, TileData tile, boolean edited) {}
}
