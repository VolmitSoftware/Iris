package art.arcane.iris.structure;

import art.arcane.iris.generation.block.LegacyTileData;
import art.arcane.iris.platform.bukkit.BukkitBlockState;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.structure.authoring.StructureCapability;
import art.arcane.iris.structure.authoring.StructureLoss;
import art.arcane.iris.structure.object.IrisObject;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.structure.Palette;
import org.bukkit.structure.Structure;
import org.bukkit.util.BlockVector;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Reads structure templates from the server's structure manager and captures palette 0 of each as an Iris object,
 * resolving jigsaw blocks to their final states.
 */
public final class BukkitStructureTemplates implements StructureTemplates {
    @Override
    public boolean isTemplateKey(String templateLocation) {
        return templateKey(templateLocation) != null;
    }

    @Override
    public TemplateLoad load(String templateLocation) {
        Structure template;
        try {
            template = Bukkit.getStructureManager().loadStructure(templateKey(templateLocation));
        } catch (Exception e) {
            return new TemplateLoad.LoadFailed(e);
        }
        if (template == null || template.getPalettes().isEmpty()) {
            return new TemplateLoad.Unregistered();
        }
        try {
            return new TemplateLoad.Captured(captureStructure(template));
        } catch (Exception e) {
            return new TemplateLoad.CaptureFailed(e);
        }
    }

    @Override
    public String sourceVersion() {
        return Bukkit.getBukkitVersion();
    }

    @Override
    public String registryKey(String keyString) {
        NamespacedKey key = NamespacedKey.fromString(keyString.toLowerCase());
        return key == null ? null : key.toString();
    }

    @Override
    public int templatePickSeed(String structureKey) {
        return NamespacedKey.fromString(structureKey).hashCode();
    }

    private static NamespacedKey templateKey(String templateLocation) {
        return NamespacedKey.fromString(templateLocation.toLowerCase());
    }

    static StructureImporter.CapturedStructure captureStructure(Structure structure) {
        Structure activeStructure = Objects.requireNonNull(structure);
        if (activeStructure.getPalettes().isEmpty()) {
            throw new IllegalArgumentException("Structure has no palettes");
        }

        BlockVector size = activeStructure.getSize();
        int w = Math.max(1, size.getBlockX());
        int h = Math.max(1, size.getBlockY());
        int d = Math.max(1, size.getBlockZ());
        IrisObject object = new IrisObject(w, h, d);
        int count = 0;
        int nonAirBlocks = 0;
        int tiles = 0;
        int structureMarkers = 0;
        int invalidFinalStates = 0;
        Palette palette = activeStructure.getPalettes().get(0);
        for (BlockState block : palette.getBlocks()) {
            Location loc = block.getLocation();
            int x = loc.getBlockX();
            int y = loc.getBlockY();
            int z = loc.getBlockZ();
            if (x < 0 || y < 0 || z < 0 || x >= w || y >= h || z >= d) {
                continue;
            }
            BlockData blockData = block.getBlockData();
            Material mat = blockData.getMaterial();
            if (mat == Material.STRUCTURE_VOID) {
                continue;
            }
            boolean structural = mat == Material.JIGSAW || mat == Material.STRUCTURE_BLOCK;
            if (structural) {
                structureMarkers++;
            }
            if (mat == Material.JIGSAW) {
                FinalStateResult finalState = readJigsawFinalState(block);
                BlockData resolved = finalState.blockData();
                if (finalState.invalidSourceState()) {
                    invalidFinalStates++;
                }
                if (resolved == null || isAir(resolved)) {
                    continue;
                }
                blockData = resolved;
            } else if (mat == Material.STRUCTURE_BLOCK) {
                continue;
            }
            object.setUnsigned(x, y, z, BukkitBlockState.of(blockData));
            count++;
            if (!isAir(blockData)) {
                nonAirBlocks++;
            }
            if (!structural) {
                LegacyTileData tile = captureTile(block);
                if (tile != null) {
                    object.setUnsignedTile(x, y, z, tile);
                    tiles++;
                }
            }
        }

        List<StructureCapability> capabilities = new ArrayList<>();
        capabilities.add(StructureCapability.BLOCKS);
        if (tiles > 0) {
            capabilities.add(StructureCapability.BLOCK_ENTITIES);
        }
        return new StructureImporter.CapturedStructure(
                object,
                count,
                nonAirBlocks,
                tiles,
                w,
                h,
                d,
                structureMarkers,
                capabilities,
                importLosses(activeStructure, structureMarkers, invalidFinalStates)
        );
    }

    private static boolean isAir(BlockData data) {
        Material m = data.getMaterial();
        return m == Material.AIR || m == Material.CAVE_AIR || m == Material.VOID_AIR;
    }

    private static List<StructureLoss> importLosses(
            Structure structure,
            int structureMarkers,
            int invalidFinalStates
    ) {
        List<StructureLoss> losses = new ArrayList<>();
        if (structure.getPaletteCount() > 1) {
            losses.add(StructureLoss.warning(
                    StructureCapability.BLOCKS,
                    "palette_variants_not_imported",
                    "Only palette 0 was converted; " + (structure.getPaletteCount() - 1) + " additional palette(s) remain native-only."));
        }
        if (structure.getEntityCount() > 0) {
            losses.add(StructureLoss.warning(
                    StructureCapability.ENTITIES,
                    "entities_not_imported",
                    structure.getEntityCount() + " structure entit" + (structure.getEntityCount() == 1 ? "y was" : "ies were")
                            + " not converted into the Iris snapshot."));
        }
        if (structureMarkers > 0) {
            losses.add(StructureLoss.warning(
                    StructureCapability.BLOCKS,
                    "structure_markers_resolved",
                    structureMarkers + " jigsaw or structure marker(s) were resolved to final blocks or omitted from the Iris snapshot."));
        }
        if (invalidFinalStates > 0) {
            losses.add(StructureLoss.warning(
                    StructureCapability.BLOCKS,
                    "invalid_jigsaw_final_state",
                    invalidFinalStates + " jigsaw final-state value(s) were invalid and omitted from the Iris snapshot."));
        }
        return losses;
    }

    private static FinalStateResult readJigsawFinalState(BlockState block) {
        String finalState;
        try {
            Object nbt = block.getClass().getMethod("getSnapshotNBT").invoke(block);
            if (nbt == null) {
                return new FinalStateResult(null, false);
            }
            Object res = nbt.getClass().getMethod("getString", String.class).invoke(nbt, "final_state");
            finalState = null;
            if (res instanceof String s) {
                finalState = s;
            } else if (res instanceof Optional<?> o && o.isPresent()) {
                finalState = String.valueOf(o.get());
            }
            if (finalState == null || finalState.isBlank()) {
                return new FinalStateResult(null, false);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            IrisLogging.reportError(e);
            if (VillageImporter.shouldPrintFullTrace(e)) {
            }
            return new FinalStateResult(null, false);
        }
        try {
            return new FinalStateResult(Bukkit.createBlockData(StructureImporter.normalizeJigsawFinalState(finalState)), false);
        } catch (IllegalArgumentException e) {
            return new FinalStateResult(null, true);
        }
    }

    private record FinalStateResult(BlockData blockData, boolean invalidSourceState) {
    }

    private static LegacyTileData captureTile(BlockState block) {
        try {
            return LegacyTileData.fromBukkit(block);
        } catch (Exception e) {
            IrisLogging.reportError(e);
            return null;
        }
    }

}
