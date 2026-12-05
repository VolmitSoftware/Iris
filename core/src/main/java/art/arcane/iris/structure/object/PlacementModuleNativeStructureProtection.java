package art.arcane.iris.structure.object;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.block.BlockStates;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.volmlib.nativelib.terrain.structure.NativeStructureVolume;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.geometry.VectorMap;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.noise.CNG;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;

/** Native structures remain protected even when forcePlace bypasses optional placement checks. */
final class PlacementModuleNativeStructureProtection implements PlacementModule {
    static final PlacementLifecycleDependency CHECK = new PlacementLifecycleDependency("validate.native-structures");

    @Override
    public void install(PlacementLifecycleBuilder lifecycle) {
        lifecycle.add(CHECK, PlacementStage.VALIDATE, (context, state, ignored) -> {
            if (state.config.getMode() != ObjectPlaceMode.STRUCTURE_PIECE && vetoes(context, state)) {
                state.reject("native-structure");
            }
        }, PlacementModuleLimits.CHECK);
    }

    private static boolean vetoes(PlacementContext context, PlacementState state) {
        IrisObject self = context.self;
        IrisObjectPlacement config = state.config;
        CNG surfaceWarp = config.getWarp().isFlat() ? null : config.getSurfaceWarp(context.rng, context.runtime.scopeFor(self.getLoader()));
        Engine engine = state.placer.getEngine();
        if (engine == null) {
            return false;
        }

        int x = context.x;
        int y = state.y + state.yrand;
        int z = context.z;
        PlacementContext.TransformedBounds bounds = state.bounds;
        int minX = x + bounds.minX();
        int maxX = x + bounds.maxX();
        int minZ = z + bounds.minZ();
        int maxZ = z + bounds.maxZ();
        KList<NativeStructureVolume> volumes = engine.getNativeStructureVolumes(minX, minZ, maxX, maxZ);
        if (volumes == null || volumes.isEmpty()) {
            return false;
        }

        IrisPaintSurfaceProjection projection = state.paintProjection;
        int worldY = y + engine.getMinHeight();
        int envelopeMinY = projection != null ? Integer.MIN_VALUE : worldY + bounds.minY() - state.warpMargin;
        int envelopeMaxY = projection != null ? Integer.MAX_VALUE : worldY + bounds.maxY() + state.warpMargin;
        EnvelopeContact contact = envelopeContact(volumes, minX, envelopeMinY, minZ, maxX, envelopeMaxY, maxZ);
        if (contact == EnvelopeContact.NONE) {
            return false;
        }

        SurfaceCuts surfaceCuts = contact == EnvelopeContact.PIECES_AND_SURFACE_CUTS ? new SurfaceCuts(engine, volumes) : null;
        double warpHalf = config.getWarp().isFlat() ? 0 : config.getWarp().getMultiplier() / 2D;
        PieceScan scan = new PieceScan(state, x, y, z, surfaceWarp, warpHalf, self.h, engine.getMinHeight(),
                projection == null ? state.warpMargin : 0, volumes, surfaceCuts);
        return scan.anyBlockInside(self);
    }

    private static EnvelopeContact envelopeContact(KList<NativeStructureVolume> volumes, int minX, int minY, int minZ,
                                                   int maxX, int maxY, int maxZ) {
        boolean meetsPiece = false;
        boolean includesSurfaceCuts = false;
        for (NativeStructureVolume volume : volumes) {
            if (volume.intersects(minX, minY, minZ, maxX, maxY, maxZ)) {
                meetsPiece = true;
            }
            if (volume.surfaceAdjustment() != null && volume.intersectsInfluenceRect(minX, minZ, maxX, maxZ)) {
                meetsPiece = true;
                includesSurfaceCuts = true;
            }
        }
        if (includesSurfaceCuts) {
            return EnvelopeContact.PIECES_AND_SURFACE_CUTS;
        }
        return meetsPiece ? EnvelopeContact.PIECES : EnvelopeContact.NONE;
    }

    private enum EnvelopeContact {
        NONE,
        PIECES,
        PIECES_AND_SURFACE_CUTS
    }

    /** Walks the object's blocks to their placed world positions and reports the first one a piece protects. */
    private static final class PieceScan {
        private final SpinKernel spin;
        private final boolean ceilingHang;
        private final IrisBlockVector translateOffset;
        private final IrisPaintSurfaceProjection projection;
        private final int x;
        private final int y;
        private final int z;
        private final CNG surfaceWarp;
        private final double warpHalf;
        private final int randomY;
        private final int objectHeight;
        private final int minHeight;
        private final int margin;
        private final KList<NativeStructureVolume> volumes;
        private final SurfaceCuts surfaceCuts;

        private PieceScan(PlacementState state, int x, int y, int z, CNG surfaceWarp, double warpHalf, int objectHeight,
                          int minHeight, int margin, KList<NativeStructureVolume> volumes, SurfaceCuts surfaceCuts) {
            this.spin = state.spin;
            this.ceilingHang = state.ceilingHang;
            this.translateOffset = state.translateOffset;
            this.projection = state.paintProjection;
            this.randomY = state.yrand;
            this.x = x;
            this.y = y;
            this.z = z;
            this.surfaceWarp = surfaceWarp;
            this.warpHalf = warpHalf;
            this.objectHeight = objectHeight;
            this.minHeight = minHeight;
            this.margin = margin;
            this.volumes = volumes;
            this.surfaceCuts = surfaceCuts;
        }

        private boolean anyBlockInside(IrisObject self) {
            self.readLock.lock();
            try {
                VectorMap<NativeBlockState>.Cursor cursor = self.blocks.cursor();
                while (cursor.next()) {
                    NativeBlockState source = cursor.value();
                    if (source != null && !isAirBlock(source) && placedInside(cursor.key(), source)) {
                        return true;
                    }
                }
            } finally {
                self.readLock.unlock();
            }
            return false;
        }

        private boolean placedInside(IrisBlockVector key, NativeBlockState source) {
            IrisBlockVector i = placedOffset(key);
            int xx = x + (int) Math.round(i.getX());
            int zz = z + (int) Math.round(i.getZ());
            int yy = y + (int) Math.round(i.getY());
            if (projection != null) {
                if (surfaceWarp != null) {
                    xx = (int) (xx + surfaceWarp.fitDouble(-warpHalf, warpHalf, i.getX() + x, i.getY() + y, i.getZ() + z));
                    zz = (int) (zz + surfaceWarp.fitDouble(-warpHalf, warpHalf, i.getZ() + z, i.getY() + y, i.getX() + x));
                }
                int surface = projection.surfaceY(xx, zz);
                if (surface == IrisPaintSurfaceProjection.MISSING) {
                    return false;
                }
                if (!BlockStates.isVineBlock(source)) {
                    yy = (int) Math.round(i.getY()) + Math.floorDiv(objectHeight, 2) + surface + randomY;
                }
            }
            return protectedBy(xx, yy + minHeight, zz);
        }

        private IrisBlockVector placedOffset(IrisBlockVector key) {
            IrisBlockVector i = key.clone();
            spin.rotate(i);
            if (ceilingHang) {
                i.setY(-i.getBlockY());
            }
            if (translateOffset != null) {
                i.add(translateOffset);
            }
            return i;
        }

        private boolean protectedBy(int worldX, int worldY, int worldZ) {
            for (NativeStructureVolume volume : volumes) {
                if (volume.containsWithin(worldX, worldY, worldZ, margin)) {
                    return true;
                }
            }
            return surfaceCuts != null && surfaceCuts.reaches(worldX, worldY, worldZ, margin);
        }
    }

    /** Terrain a native structure lowers is protected between the cut floor and the original surface. */
    private static final class SurfaceCuts {
        private final Engine engine;
        private final KList<NativeStructureVolume> volumes;
        private final Long2LongOpenHashMap columns = new Long2LongOpenHashMap();

        private SurfaceCuts(Engine engine, KList<NativeStructureVolume> volumes) {
            this.engine = engine;
            this.volumes = volumes;
            columns.defaultReturnValue(Long.MIN_VALUE);
        }

        private boolean reaches(int x, int worldY, int z, int margin) {
            long cut = cutOf(x, z);
            int surfaceY = (int) (cut >> 32);
            int targetY = (int) cut;
            return targetY < surfaceY && worldY > (long) targetY - margin && worldY <= (long) surfaceY + 1 + margin;
        }

        private long cutOf(int x, int z) {
            long column = ((long) x << 32) ^ (z & 0xffffffffL);
            long cut = columns.get(column);
            if (cut == Long.MIN_VALUE) {
                int surfaceY = Engine.hostHeight(engine, x, z, true) + engine.getMinHeight();
                int targetY = NativeStructureVolume.surfaceCutY(volumes, x, z, surfaceY);
                cut = ((long) surfaceY << 32) ^ (targetY & 0xffffffffL);
                columns.put(column, cut);
            }
            return cut;
        }
    }

    private static boolean isAirBlock(NativeBlockState state) {
        String material = IrisObjectShaping.materialKey(state);
        return material.equals("minecraft:air") || material.equals("minecraft:cave_air");
    }

}
