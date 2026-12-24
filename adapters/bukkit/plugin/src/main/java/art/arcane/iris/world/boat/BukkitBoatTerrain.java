package art.arcane.iris.world.boat;

import art.arcane.iris.world.task.J;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

final class BukkitBoatTerrain implements BoatTerrain {
    private static final double SOURCE_LEVEL = 8;

    private final World world;
    private int chunkX = Integer.MIN_VALUE;
    private int chunkZ = Integer.MIN_VALUE;
    private boolean readable;

    BukkitBoatTerrain(World world) {
        this.world = world;
    }

    @Override
    public List<Box> collision(int x, int y, int z) {
        Block block = blockAt(x, y, z);
        if (block == null) {
            return List.of();
        }
        Material type = block.getType();
        // Boats break lily pads instead of stopping at them.
        if (type.isAir() || type == Material.WATER || type == Material.LILY_PAD) {
            return List.of();
        }
        Collection<BoundingBox> shape = block.getCollisionShape().getBoundingBoxes();
        List<Box> boxes = new ArrayList<>(shape.size());
        for (BoundingBox box : shape) {
            boxes.add(new Box(x + box.getMinX(), y + box.getMinY(), z + box.getMinZ(),
                    x + box.getMaxX(), y + box.getMaxY(), z + box.getMaxZ()));
        }
        return boxes;
    }

    @Override
    public double waterHeight(int x, int y, int z) {
        double height = ownWaterHeight(blockAt(x, y, z));
        return height > 0 && ownWaterHeight(blockAt(x, y + 1, z)) > 0 ? 1 : height;
    }

    @Override
    public boolean matches(int x, int y, int z, List<String> blocks) {
        Block block = blockAt(x, y, z);
        if (block == null) {
            return false;
        }
        Material type = block.getType();
        for (String entry : blocks) {
            boolean tagged = entry.startsWith("#");
            NamespacedKey key = NamespacedKey.fromString((tagged ? entry.substring(1) : entry).toLowerCase(Locale.ROOT));
            if (key == null) {
                continue;
            }
            if (!tagged) {
                if (key.equals(type.getKey())) {
                    return true;
                }
                continue;
            }
            Tag<Material> tag = Bukkit.getTag(Tag.REGISTRY_BLOCKS, key, Material.class);
            if (tag != null && tag.isTagged(type)) {
                return true;
            }
        }
        return false;
    }

    private Block blockAt(int x, int y, int z) {
        if (y < world.getMinHeight() || y >= world.getMaxHeight()) {
            return null;
        }
        if (x >> 4 != chunkX || z >> 4 != chunkZ) {
            chunkX = x >> 4;
            chunkZ = z >> 4;
            readable = J.isOwnedByCurrentRegion(world, chunkX, chunkZ) && world.isChunkLoaded(chunkX, chunkZ);
        }
        return readable ? world.getBlockAt(x, y, z) : null;
    }

    private static double ownWaterHeight(Block block) {
        if (block == null) {
            return 0;
        }
        return switch (block.getType()) {
            case WATER -> {
                int level = ((Levelled) block.getBlockData()).getLevel();
                yield (level >= SOURCE_LEVEL ? SOURCE_LEVEL : SOURCE_LEVEL - level) / 9;
            }
            case BUBBLE_COLUMN, KELP, KELP_PLANT, SEAGRASS, TALL_SEAGRASS -> SOURCE_LEVEL / 9;
            default -> {
                BlockData data = block.getBlockData();
                yield data instanceof Waterlogged waterlogged && waterlogged.isWaterlogged() ? SOURCE_LEVEL / 9 : 0;
            }
        };
    }
}
