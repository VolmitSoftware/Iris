package art.arcane.iris.generation.block;

import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.platform.bukkit.nms.BukkitTileWriteScheduler;
import art.arcane.iris.platform.reflect.KeyedType;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KMap;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;

import java.io.DataInputStream;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reads, captures and applies object tile data against Bukkit blocks, including the pre-key {@link LegacyTileData}
 * records only Bukkit servers ever wrote.
 */
public final class BukkitTiles {
    /**
     * Memoized {@link #resolveMaterial(TileData)}. Pasting one tile resolves its material at least twice
     * ({@link #isApplicable(TileData, BlockData)} then {@link #apply(TileData, Block)}), and matchMaterial normalizes
     * the string and then hits the Bukkit registry - an object with thousands of tiles paid for that thousands of
     * times. Keyed by the stored key because distinct tiles overwhelmingly repeat a handful of keys; bounded by the
     * number of distinct material keys a pack can name.
     */
    private static final Map<String, Material> RESOLVED_MATERIALS = new ConcurrentHashMap<>();

    private BukkitTiles() {
    }

    public static TileData read(DataInputStream in) throws IOException {
        if (!in.markSupported())
            throw new IOException("Mark not supported");
        in.mark(Integer.MAX_VALUE);
        try {
            // Resolving the material is the modern/legacy stream discriminator: an unresolvable
            // first UTF means these bytes are a LegacyTileData record, not a modern one.
            Material resolved = Material.matchMaterial(in.readUTF());
            if (resolved == null)
                throw new IOException("Not a modern tile record");
            return new TileData(materialKey(resolved), TileData.parseProperties(in.readUTF()));
        } catch (Exception | LinkageError e) {
            in.reset();
            return new LegacyTileData(in);
        } finally {
            in.mark(0);
        }
    }

    public static TileData of(NativeBlockState state, KMap<String, Object> properties) {
        if (!(state.nativeHandle() instanceof BlockData blockData)) {
            return null;
        }
        return new TileData(materialKey(blockData.getMaterial()), properties);
    }

    public static TileData capture(Block block, boolean useLegacy) {
        if (!BukkitPlatform.hasTile(block.getType()))
            return null;
        if (useLegacy) {
            LegacyTileData legacy = LegacyTileData.fromBukkit(block.getState());
            if (legacy != null)
                return legacy;
        }

        return new TileData(materialKey(block.getType()), BukkitPlatform.serializeTile(block.getLocation()));
    }

    public static boolean applyToTileState(Block block, TileData tile) {
        if (block.getState() instanceof TileState && isApplicable(tile, block.getBlockData()))
            return tryApply(tile, block);
        return false;
    }

    /**
     * Canonicalizes a Material to the namespaced key form that {@link TileData#toBinary} has always written, falling
     * back to the enum name.
     */
    public static String materialKey(Material material) {
        if (material == null) {
            return "";
        }
        NamespacedKey key = KeyedType.getKey(material);
        return key == null ? material.name() : key.toString();
    }

    /**
     * Accepts both persisted forms: the legacy uppercase enum name ("CHEST") and the namespaced key
     * ("minecraft:chest") - matchMaterial handles both.
     */
    public static Material resolveMaterial(TileData tile) {
        if (tile instanceof LegacyTileData legacy) {
            return legacy.resolveMaterial();
        }
        String material = tile.getMaterialKey();
        if (material == null || material.isEmpty()) {
            return null;
        }

        Material cached = RESOLVED_MATERIALS.get(material);
        if (cached != null) {
            return cached;
        }

        Material resolved = Material.matchMaterial(material);
        if (resolved != null) {
            RESOLVED_MATERIALS.put(material, resolved);
        }
        return resolved;
    }

    public static boolean isApplicable(TileData tile, BlockData data) {
        if (tile instanceof LegacyTileData legacy) {
            return legacy.isApplicable(data);
        }
        Material resolved = resolveMaterial(tile);
        return resolved != null && data.getMaterial() == resolved;
    }

    public static void apply(TileData tile, Block block) {
        if (tile instanceof LegacyTileData legacy) {
            legacy.toBukkit(block);
            return;
        }
        Material resolved = resolveMaterial(tile);
        if (resolved == null) throw new IllegalStateException("Material not set: " + tile.getMaterialKey());
        if (block.getType() != resolved)
            throw new IllegalStateException("Material mismatch: " + block.getType() + " vs " + resolved);
        BukkitPlatform.deserializeTile(tile.getProperties(), block.getLocation(), BukkitTileWriteScheduler.INSTANCE);
    }

    public static boolean tryApply(TileData tile, Block block) {
        try {
            apply(tile, block);
            return true;
        } catch (Exception e) {
            IrisLogging.reportError(e);
        }

        return false;
    }
}
