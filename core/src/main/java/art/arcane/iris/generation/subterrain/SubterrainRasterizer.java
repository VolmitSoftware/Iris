package art.arcane.iris.generation.subterrain;

import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.validation.ContentGate;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.matter.MatterCavern;

import java.util.List;
import java.util.Objects;

public final class SubterrainRasterizer {
    private SubterrainRasterizer() {
    }

    public static void validateMaterials(List<IrisSubterrainFeature> features, IrisData data) {
        for (IrisSubterrainFeature feature : features) {
            if (feature == null || !feature.isEnabled()) {
                continue;
            }
            String accent = feature.getAccent();
            if (accent != null && !accent.isBlank() && !isRetainedSolid(ContentGate.stateOrNull(data, accent.trim()))) {
                throw new IllegalArgumentException("Invalid gallery accent for " + feature.getId() + ": " + accent);
            }
            NativeBlockState state = ContentGate.stateOrNull(data, feature.getSolid());
            if (!isRetainedSolid(state)) {
                throw new IllegalArgumentException("Subterrain feature " + feature.getId()
                        + " requires a full, opaque, dry vanilla solid block without gravity: " + feature.getSolid());
            }
        }
    }

    public static boolean isRetainedSolid(NativeBlockState state) {
        return state != null && state.isSolid() && state.isOccluding() && !state.isFluid()
                && !state.isWaterLogged() && !state.isCustom() && !IrisProceduralBlocks.isGravityAffected(state);
    }

    public static void rasterize(SubterrainPlanner planner, int chunkX, int chunkZ, CellConsumer consumer) {
        Objects.requireNonNull(planner);
        Objects.requireNonNull(consumer);
        SubterrainPlanner.ChunkSampler rooms = planner.chunkSampler(chunkX, chunkZ);
        if (rooms.isEmpty()) {
            return;
        }
        int baseX = chunkX << 4;
        int baseZ = chunkZ << 4;
        for (int x = baseX; x < baseX + 16; x++) {
            for (int z = baseZ; z < baseZ + 16; z++) {
                int highY = rooms.maxY(x & 15, z & 15);
                for (int y = rooms.minY(x & 15, z & 15); y <= highY; y++) {
                    SubterrainCell cell = rooms.sampleCandidates(x, y, z);
                    if (cell.owned()) {
                        consumer.accept(x, y, z, cell);
                    }
                }
            }
        }
    }

    public static MatterCavern cavern(SubterrainCell cell) {
        if (!cell.carve()) {
            return null;
        }
        byte liquid = switch (cell.kind()) {
            case WATER -> 1;
            case LAVA -> 2;
            default -> 3;
        };
        return new MatterCavern(true, cell.room().biome(), liquid);
    }

    public static boolean protectsPlacement(SubterrainCell cell) {
        return cell != null && cell.owned() && (cell.room().reservedSolid() || cell.room().reservedPassage());
    }

    @FunctionalInterface
    public interface CellConsumer {
        void accept(int x, int worldY, int z, SubterrainCell cell);
    }
}
