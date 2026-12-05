package art.arcane.iris.probe;

import art.arcane.iris.probe.GenerationProbe.ChunkCoordinate;
import art.arcane.iris.probe.GenerationProbe.ProbeConfiguration;
import art.arcane.iris.generation.hydrology.plan.WindowKey;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Which chunks a probe run generates, in which order, and the hydrology regions they cover. */
final class ProbeChunkSchedule {
    private ProbeChunkSchedule() {
    }

    static List<ChunkCoordinate> scheduleCoordinates(int count, int centerChunkX, int centerChunkZ) {
        if (count < 1) {
            throw new IllegalArgumentException("Chunk count must be at least 1.");
        }
        int width = (int) Math.ceil(Math.sqrt(count));
        int height = (count + width - 1) / width;
        int startX = centerChunkX - (width / 2);
        int startZ = centerChunkZ - (height / 2);
        List<ChunkCoordinate> coordinates = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            coordinates.add(new ChunkCoordinate(startX + (index % width), startZ + (index / width)));
        }
        return coordinates;
    }

    static int[] scheduledChunkBounds(ProbeConfiguration configuration) {
        List<ChunkCoordinate> coordinates = scheduleCoordinates(
                configuration.warmupChunks() + configuration.measuredChunks(),
                configuration.centerChunkX(), configuration.centerChunkZ());
        int minimumX = Integer.MAX_VALUE;
        int minimumZ = Integer.MAX_VALUE;
        int maximumX = Integer.MIN_VALUE;
        int maximumZ = Integer.MIN_VALUE;
        for (ChunkCoordinate coordinate : coordinates) {
            minimumX = Math.min(minimumX, coordinate.x());
            minimumZ = Math.min(minimumZ, coordinate.z());
            maximumX = Math.max(maximumX, coordinate.x());
            maximumZ = Math.max(maximumZ, coordinate.z());
        }
        return new int[]{minimumX, minimumZ, maximumX, maximumZ};
    }

    static List<long[]> hydrologyRegions(ProbeConfiguration configuration) {
        int[] bounds = scheduledChunkBounds(configuration);
        int chunks = WindowKey.SIZE >> 4;
        int minimumX = Math.floorDiv(bounds[0], chunks);
        int minimumZ = Math.floorDiv(bounds[1], chunks);
        int maximumX = Math.floorDiv(bounds[2], chunks);
        int maximumZ = Math.floorDiv(bounds[3], chunks);
        int centerX = Math.floorDiv(configuration.centerChunkX(), chunks);
        int centerZ = Math.floorDiv(configuration.centerChunkZ(), chunks);
        List<long[]> regions = new ArrayList<>();
        for (int regionZ = minimumZ; regionZ <= maximumZ; regionZ++) {
            for (int regionX = minimumX; regionX <= maximumX; regionX++) {
                regions.add(new long[]{regionX, regionZ});
            }
        }
        regions.sort(Comparator.comparingLong((long[] region) -> Math.max(Math.abs(region[0] - centerX), Math.abs(region[1] - centerZ))));
        return regions;
    }

    static List<Integer> spiralOrder(List<ChunkCoordinate> coordinates, int fromIndex, int centerChunkX,
                                     int centerChunkZ) {
        List<Integer> order = new ArrayList<>(coordinates.size() - fromIndex);
        for (int index = fromIndex; index < coordinates.size(); index++) {
            order.add(index);
        }
        order.sort(Comparator
                .comparingInt((Integer index) -> ringOf(coordinates.get(index), centerChunkX, centerChunkZ))
                .thenComparingDouble(index -> angleOf(coordinates.get(index), centerChunkX, centerChunkZ)));
        return order;
    }

    private static int ringOf(ChunkCoordinate coordinate, int centerChunkX, int centerChunkZ) {
        return Math.max(Math.abs(coordinate.x() - centerChunkX), Math.abs(coordinate.z() - centerChunkZ));
    }

    private static double angleOf(ChunkCoordinate coordinate, int centerChunkX, int centerChunkZ) {
        return Math.atan2(coordinate.z() - centerChunkZ, coordinate.x() - centerChunkX);
    }
}
