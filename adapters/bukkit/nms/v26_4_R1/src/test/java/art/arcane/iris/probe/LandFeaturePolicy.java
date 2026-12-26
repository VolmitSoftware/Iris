package art.arcane.iris.probe;

import art.arcane.volmlib.nativelib.terrain.NativeBlockChangeSet;
import art.arcane.volmlib.nativelib.terrain.feature.NativeImportedFeaturePolicy;
import art.arcane.volmlib.nativelib.terrain.land.NativeLandPolicy;
import net.minecraft.core.Holder;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ProtoChunk;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntBinaryOperator;
import java.util.stream.IntStream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * One land in chunks that the game made.
 *
 * @param chunks the land at its own heights
 * @param owner  0 for the land and -1 for Iris
 * @param shift  how far a column moves up beyond the offset
 */
record LandFeaturePolicy(Land land, Map<Long, ProtoChunk> chunks, IntBinaryOperator owner, IntBinaryOperator shift) implements NativeLandPolicy<Object> {
    private static final Object DIMENSION = new Object();

    @Override
    public Object dimension() {
        return DIMENSION;
    }

    @Override
    public int runtimeId() {
        return 0;
    }

    @Override
    public List<Land> lands() {
        return List.of(land);
    }

    @Override
    public int[] lands(int chunkX, int chunkZ) {
        return IntStream.range(0, 16).map(cell -> owner((chunkX << 4) + (cell >> 2 << 2), (chunkZ << 4) + ((cell & 3) << 2)))
                .filter(id -> id >= 0).distinct().toArray();
    }

    @Override
    public int owner(int blockX, int blockZ) {
        return owner.applyAsInt(blockX, blockZ);
    }

    @Override
    public int single(int blockX, int blockZ) {
        return owner(blockX, blockZ);
    }

    @Override
    public boolean isBent(int id, int blockX, int blockZ) {
        return owner(blockX, blockZ) != id || shift.applyAsInt(blockX, blockZ) != 0;
    }

    @Override
    public int worldY(int blockX, int landY, int blockZ) {
        return owner(blockX, blockZ) < 0 ? landY : landY + land.offset() + shift.applyAsInt(blockX, blockZ);
    }

    @Override
    public int landY(int blockX, int worldY, int blockZ) {
        return owner(blockX, blockZ) < 0 ? worldY : worldY - land.offset() - shift.applyAsInt(blockX, blockZ);
    }

    @Override
    public String biome(int id, int blockX, int landY, int blockZ) {
        return name(chunk(blockX >> 4, blockZ >> 4).getNoiseBiomeChunk().getNoiseBiome(blockX >> 2, landY >> 2, blockZ >> 2));
    }

    @Override
    public String[] cells(int id, int chunkX, int chunkZ) {
        String[] cells = new String[land.height() / 4 * 16];
        Arrays.setAll(cells, cell -> biome(id, (chunkX << 4) + ((cell & 3) << 2), land.minimumY() + (cell >> 4 << 2), (chunkZ << 4) + ((cell >> 2 & 3) << 2)));
        return cells;
    }

    @Override
    public Set<String> biomes(int id, int chunkX, int chunkZ) {
        return Set.copyOf(Arrays.asList(cells(id, chunkX, chunkZ)));
    }

    private ProtoChunk chunk(int chunkX, int chunkZ) {
        return chunks.get(ChunkPos.pack(chunkX, chunkZ));
    }

    static String name(Holder<Biome> biome) {
        return biome.unwrapKey().orElseThrow().identifier().toString();
    }

    @SuppressWarnings("unchecked")
    @Override
    public NativeImportedFeaturePolicy<Object> features() {
        NativeImportedFeaturePolicy<Object> features = mock(NativeImportedFeaturePolicy.class, withSettings().stubOnly());
        when(features.trackedBlockPositions(any())).thenReturn(NativeBlockChangeSet.disabled());
        when(features.placement(anyInt(), anyInt())).thenReturn(new NativeImportedFeaturePolicy.Placement(false, false, null, null, null, null, step -> true));
        return features;
    }

    @Override
    public int baseSurface(int id, int blockX, int blockZ) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int baseFloor(int id, int blockX, int blockZ) {
        throw new UnsupportedOperationException();
    }

    @Override
    public String[] baseColumn(int id, int blockX, int blockZ) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void beards(Beards beards) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int structureY(int id, int blockX, int landY, int blockZ) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void error(String message, Throwable cause) {
        throw new AssertionError(message, cause);
    }
}
