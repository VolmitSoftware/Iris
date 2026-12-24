package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomePaletteLayer;
import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.decoration.WallSide;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveStorage;
import art.arcane.iris.generation.mantle.ObjectTerrainSampler;
import art.arcane.iris.generation.mantle.TerrainMatterView;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.runtime.ScratchPool;
import art.arcane.iris.generation.runtime.SubterrainChunkCells;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.subterrain.SubterrainSurfaceMaterials;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;

import java.util.ArrayList;
import java.util.List;

/**
 * The wall blocks just across the border of a chunk. The neighbour may not be painted yet, so each block is worked out from
 * the neighbour's carving and terrain, the way its own cave stage paints it.
 */
final class BorderWalls {
    private static final MatterCavern[] UNKNOWN = new MatterCavern[0];
    private static final ScratchPool<TerrainMatterView.FaceBuffer> BUFFERS = new ScratchPool<>(TerrainMatterView.FaceBuffer::new);

    private final Engine engine;
    private final CavePaint paint;
    private final SubterrainChunkCells cells;
    private final int chunkX;
    private final int chunkZ;
    private final int height;
    private final RNG carve;
    private final ObjectTerrainSampler terrain;
    private final MatterCavern[][] faces = new MatterCavern[WallSide.values().length][];
    private final List<TerrainMatterView.FaceBuffer> buffers = new ArrayList<>(WallSide.values().length);
    private final SubterrainSurfaceMaterials[] galleries = new SubterrainSurfaceMaterials[WallSide.values().length];

    BorderWalls(Engine engine, CavePaint paint, SubterrainChunkCells cells, int chunkX, int chunkZ) {
        this.engine = engine;
        this.paint = paint;
        this.cells = cells;
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        this.height = engine.getHeight();
        this.carve = new RNG(engine.getSeedManager().getCarve());
        this.terrain = new ObjectTerrainSampler(engine);
    }

    /** How the cave stage picks the paint of a cave. */
    interface CavePaint {
        IrisBiome wallBiome(MatterCavern opening, int worldX, int y, int worldZ);

        KList<NativeBlockState> floorLayers(MatterCavern opening, int worldX, int y, int worldZ);

        KList<NativeBlockState> ceilingLayers(MatterCavern opening, int worldX, int y, int worldZ);

        SubterrainSurfaceMaterials galleryMaterials(int chunkX, int chunkZ);
    }

    /**
     * @param along the local block coordinate along that border
     * @return false when the neighbour is carved there or its carving is not known
     */
    boolean mayStand(WallSide side, int along, int y) {
        MatterCavern[] face = face(side);
        return face != UNKNOWN && face[y * 16 + along] == null;
    }

    /**
     * @param lowestY the lowest block this column will be asked for
     * @param opening the cavern of the open block beside the wall, null when terrain or a gallery opened it
     */
    NativeBlockState block(WallSide side, int worldX, int y, int worldZ, int lowestY, MatterCavern opening) {
        if (engine.getMantle().isCarved(worldX, y, worldZ)) {
            return null;
        }
        terrain.block(worldX, lowestY, worldZ, false, false);
        NativeBlockState natural = terrain.block(worldX, y, worldZ, false, false);
        HydrologyCaveCell hydrology = HydrologyCaveStorage.getIfPresent(engine.getMantle().getMantle(), worldX, y, worldZ);
        if (hydrology != null) {
            return IrisCarveModifier.sealGuardState(natural, engine.getComplex().getRockStream().get(worldX, worldZ));
        }
        SubterrainCell gallery = cells.cell(worldX, y, worldZ);
        if (gallery.owned() && (gallery.room().reservedSolid() || B.isSolid(natural))) {
            return galleryMaterials(side).state(worldX, y + engine.getWorld().minHeight(), worldZ, gallery);
        }
        if (!B.isSolid(natural)) {
            return null;
        }
        NativeBlockState wall = opening == null ? natural : painted(natural, worldX, y, worldZ, opening);
        NativeBlockState layer = layer(side, worldX, y, worldZ);
        if (layer == null) {
            return wall;
        }
        return B.isOre(wall) ? B.toDeepSlateOre(wall, layer) : layer;
    }

    private NativeBlockState painted(NativeBlockState natural, int worldX, int y, int worldZ, MatterCavern opening) {
        if (y >= engine.getComplex().getRoundedHeighteightStream().get(worldX, worldZ)) {
            return natural;
        }
        IrisBiome biome = paint.wallBiome(opening, worldX, y, worldZ);
        if (biome == null) {
            return natural;
        }
        IrisBiomePaletteLayer layer = biome.getWall();
        NativeBlockState wall = layer.get(carve, 0, worldX, y, worldZ, PackRuntime.of(engine, engine.getData()).paletteLayer(layer));
        return wall == null ? natural : wall;
    }

    /** The floor or ceiling layer the neighbour column lays on this block. A block between two caves belongs to the upper floor. */
    private NativeBlockState layer(WallSide side, int worldX, int y, int worldZ) {
        MatterCavern[] face = face(side);
        int along = side.offsetX() == 0 ? worldX & 15 : worldZ & 15;
        int floor = nearestOpening(face, along, y, 1);
        if (floor >= 0) {
            KList<NativeBlockState> layers = paint.floorLayers(face[floor * 16 + along], worldX, floor, worldZ);
            NativeBlockState layer = layers.hasIndex(floor - y - 1) ? layers.get(floor - y - 1) : null;
            if (layer != null && (!IrisCarveModifier.isGravityAffected(layer) || !isOpen(face, along, y - 1))) {
                return layer;
            }
        }
        int ceiling = nearestOpening(face, along, y, -1);
        if (ceiling < 0) {
            return null;
        }
        KList<NativeBlockState> layers = paint.ceilingLayers(face[ceiling * 16 + along], worldX, ceiling, worldZ);
        return layers.hasIndex(y - ceiling - 1) ? layers.get(y - ceiling - 1) : null;
    }

    /** @return the first open height above or below when a cave of at least three blocks starts there, or -1 */
    private int nearestOpening(MatterCavern[] face, int along, int y, int step) {
        for (int depth = 1; depth <= IrisCarveModifier.CAVE_LAYERS; depth++) {
            int first = y + depth * step;
            if (isOpen(face, along, first)) {
                return isOpen(face, along, first + step) && isOpen(face, along, first + 2 * step) ? first : -1;
            }
        }
        return -1;
    }

    private boolean isOpen(MatterCavern[] face, int along, int y) {
        return y >= 0 && y < height && face[y * 16 + along] != null;
    }

    private SubterrainSurfaceMaterials galleryMaterials(WallSide side) {
        SubterrainSurfaceMaterials materials = galleries[side.ordinal()];
        if (materials == null) {
            materials = paint.galleryMaterials(chunkX + side.offsetX(), chunkZ + side.offsetZ());
            galleries[side.ordinal()] = materials;
        }
        return materials;
    }

    private MatterCavern[] face(WallSide side) {
        MatterCavern[] face = faces[side.ordinal()];
        if (face == null) {
            face = readFace(side);
            faces[side.ordinal()] = face;
        }
        return face;
    }

    private MatterCavern[] readFace(WallSide side) {
        int neighbourX = chunkX + side.offsetX();
        int neighbourZ = chunkZ + side.offsetZ();
        // Only the object stage makes sure every neighbour is carved by now. Without it the answer depends on which chunk ran first.
        if (engine.getDimension().getDisabledComponents().contains(ReservedFlag.OBJECT)
                || !engine.getComplex().allowsMantleChunkWrite(neighbourX, neighbourZ)) {
            return UNKNOWN;
        }
        MantleChunk<Matter> chunk = IrisCarveModifier.useExistingChunk(engine.getMantle().getMantle(), neighbourX, neighbourZ);
        if (chunk == null) {
            return UNKNOWN;
        }
        try {
            if (!chunk.isFlagged(MantleFlag.CARVED) || chunk.isFlagged(MantleFlag.CLEANED)) {
                return UNKNOWN;
            }
            TerrainMatterView.FaceBuffer buffer = BUFFERS.borrow();
            buffers.add(buffer);
            return TerrainMatterView.getComposedFace(chunk, TerrainMatterView.Face.valueOf(side.opposite().name()), height, buffer);
        } finally {
            chunk.release();
        }
    }

    /** Gives the neighbours' faces back. No question may follow. */
    void release() {
        for (TerrainMatterView.FaceBuffer buffer : buffers) {
            buffer.clear();
            BUFFERS.release(buffer);
        }
        buffers.clear();
    }
}
