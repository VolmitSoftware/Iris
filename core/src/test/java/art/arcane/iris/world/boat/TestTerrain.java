package art.arcane.iris.world.boat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class TestTerrain implements BoatTerrain {
    private static final double SOURCE = 8D / 9D;
    private static final double FLOWING = 7D / 9D;

    private final Map<Cell, String> solids = new HashMap<>();
    private final Map<Cell, Double> solidHeights = new HashMap<>();
    private final Map<Cell, Boolean> water = new HashMap<>();

    TestTerrain solid(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, String block) {
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    solids.put(key(x, y, z), block);
                }
            }
        }
        return this;
    }

    TestTerrain slab(int x, int y, int z, double height) {
        solids.put(key(x, y, z), "minecraft:stone_slab");
        solidHeights.put(key(x, y, z), height);
        return this;
    }

    TestTerrain water(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, boolean source) {
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    water.put(key(x, y, z), source);
                }
            }
        }
        return this;
    }

    boolean flowing(int x, int y, int z) {
        return Boolean.FALSE.equals(water.get(key(x, y, z)));
    }

    String block(int x, int y, int z) {
        return solids.get(key(x, y, z));
    }

    @Override
    public List<Box> collision(int x, int y, int z) {
        if (block(x, y, z) == null) {
            return List.of();
        }
        return List.of(new Box(x, y, z, x + 1, y + solidHeights.getOrDefault(key(x, y, z), 1D), z + 1));
    }

    @Override
    public double waterHeight(int x, int y, int z) {
        if (!water.containsKey(key(x, y, z))) {
            return 0;
        }
        return water.containsKey(key(x, y + 1, z)) ? 1 : flowing(x, y, z) ? FLOWING : SOURCE;
    }

    @Override
    public boolean matches(int x, int y, int z, List<String> blocks) {
        String block = block(x, y, z);
        return block != null && blocks.contains(block);
    }

    private static Cell key(int x, int y, int z) {
        return new Cell(x, y, z);
    }

    private record Cell(int x, int y, int z) {
        @Override
        public int hashCode() {
            return (x * 31 + y) * 31 + z;
        }
    }
}
