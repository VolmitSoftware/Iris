package art.arcane.iris.pack.datapack.export;

import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.pack.datapack.export.ir.ExportLimit;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.math.Vector3i;
import art.arcane.volmlib.util.nbt.io.NBTUtil;
import art.arcane.volmlib.util.nbt.io.NamedTag;
import art.arcane.volmlib.util.nbt.mca.MCABlockStateCodecSupport;
import art.arcane.volmlib.util.nbt.tag.CompoundTag;
import art.arcane.volmlib.util.nbt.tag.DoubleTag;
import art.arcane.volmlib.util.nbt.tag.IntTag;
import art.arcane.volmlib.util.nbt.tag.ListTag;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.GZIPOutputStream;

public final class StructureTemplateEncoder {
    private static final VanillaBlockState AIR = VanillaBlockState.parse("minecraft:air");
    private static final Comparator<TemplateBlock> BLOCK_ORDER = Comparator
            .comparingInt(TemplateBlock::y)
            .thenComparingInt(TemplateBlock::x)
            .thenComparingInt(TemplateBlock::z);

    public static TemplateVolume volume(IrisObject object, String resource, List<ExportDiagnostic> diagnostics) {
        List<TemplateBlock> inside = new ArrayList<>();
        int outside = 0;
        String firstOutside = null;
        for (TemplateBlock block : blocks(object, resource, diagnostics)) {
            if (block.x() < 0 || block.y() < 0 || block.z() < 0
                    || block.x() >= object.getW() || block.y() >= object.getH() || block.z() >= object.getD()) {
                outside++;
                if (firstOutside == null) {
                    firstOutside = block.x() + "," + block.y() + "," + block.z();
                }
                continue;
            }
            inside.add(block);
        }
        if (outside > 0) {
            diagnostics.add(new ExportDiagnostic(ExportDiagnostic.Severity.WARNING, ExportLimit.OBJECT_BOUNDS, resource,
                    outside + " blocks outside the " + object.getW() + "x" + object.getH() + "x" + object.getD()
                            + " object size are left out of the template, first at " + firstOutside));
        }
        List<TemplateCell> cleared = cleared(object, inside).stream()
                .filter(cell -> cell.x() >= 0 && cell.y() >= 0 && cell.z() >= 0
                        && cell.x() < object.getW() && cell.y() < object.getH() && cell.z() < object.getD())
                .toList();
        return new TemplateVolume(object.getW(), object.getH(), object.getD(), inside, cleared, List.of());
    }

    /** The cells the object has to leave empty and {@code blocks} leaves free. */
    public static List<TemplateCell> cleared(IrisObject object, List<TemplateBlock> blocks) {
        if (object.getDetails() == null || object.getDetails().cleared().isEmpty()) {
            return List.of();
        }
        Set<TemplateCell> taken = new HashSet<>(blocks.size() * 2);
        for (TemplateBlock block : blocks) {
            taken.add(new TemplateCell(block.x(), block.y(), block.z()));
        }
        Vector3i center = object.getCenter();
        return object.getDetails().cleared().stream()
                .map(signed -> new TemplateCell(signed.getBlockX() + center.getX(), signed.getBlockY() + center.getY(),
                        signed.getBlockZ() + center.getZ()))
                .filter(cell -> !taken.contains(cell))
                .toList();
    }

    public static List<TemplateBlock> blocks(IrisObject object, String resource, List<ExportDiagnostic> diagnostics) {
        List<TemplateBlock> blocks = new ArrayList<>();
        Vector3i center = object.getCenter();
        int droppedTiles = 0;
        String firstDropped = null;
        Set<String> customBlocks = new TreeSet<>();
        for (Map.Entry<IrisBlockVector, NativeBlockState> entry : object.getBlocks()) {
            IrisBlockVector signed = entry.getKey();
            int x = signed.getBlockX() + center.getX();
            int y = signed.getBlockY() + center.getY();
            int z = signed.getBlockZ() + center.getZ();
            VanillaBlockState state;
            try {
                state = VanillaBlockState.parse(entry.getValue().key());
            } catch (IllegalArgumentException exception) {
                customBlocks.add(entry.getValue().key());
                continue;
            }
            TileData tile = object.getStates().get(signed);
            CompoundTag nbt = null;
            if (tile != null) {
                Optional<CompoundTag> converted = TileEntityNbt.toNbt(tile.getMaterialKey(), tile.getProperties());
                if (converted.isPresent()) {
                    nbt = converted.get();
                } else {
                    droppedTiles++;
                    if (firstDropped == null) {
                        firstDropped = state.name() + " at " + x + "," + y + "," + z;
                    }
                }
            }
            blocks.add(new TemplateBlock(x, y, z, state, nbt));
        }
        if (!customBlocks.isEmpty()) {
            diagnostics.add(new ExportDiagnostic(ExportDiagnostic.Severity.WARNING, ExportLimit.CUSTOM_BLOCK, resource,
                    "Blocks outside Minecraft are left out of the template: " + String.join(", ", customBlocks)));
        }
        if (droppedTiles > 0) {
            diagnostics.add(new ExportDiagnostic(ExportDiagnostic.Severity.WARNING, ExportLimit.TILE_ENTITY, resource,
                    droppedTiles + " tile entities have no vanilla block entity form and export as plain blocks, first "
                            + firstDropped));
        }
        return blocks;
    }

    public byte[] encode(IrisObject object, List<TemplateBlock> extraBlocks, DataVersion target) throws IOException {
        List<ExportDiagnostic> lossy = new ArrayList<>();
        TemplateVolume volume = volume(object, object.getLoadKey(), lossy);
        if (!lossy.isEmpty()) {
            throw new IllegalArgumentException("Object '" + object.getLoadKey() + "' cannot be encoded: " + lossy.getFirst().message());
        }
        Map<BlockPosition, TemplateBlock> blocks = new LinkedHashMap<>();
        for (TemplateBlock block : volume.blocks()) {
            blocks.put(new BlockPosition(block.x(), block.y(), block.z()), block);
        }
        for (TemplateBlock extra : extraBlocks) {
            blocks.put(new BlockPosition(extra.x(), extra.y(), extra.z()), extra);
        }
        List<TemplateCell> cleared = volume.cleared().stream()
                .filter(cell -> !blocks.containsKey(new BlockPosition(cell.x(), cell.y(), cell.z())))
                .toList();
        return encode(new TemplateVolume(volume.sizeX(), volume.sizeY(), volume.sizeZ(), new ArrayList<>(blocks.values()), cleared,
                List.of()), target);
    }

    public byte[] encode(TemplateVolume volume, DataVersion target) throws IOException {
        return encode(volume, 0, target);
    }

    /**
     * @param buried how many of the volume's lowest layers lie below the template. The game measures a structure by the
     *               template's size and places every block it lists, so the land is levelled at the layer above them.
     */
    public byte[] encode(TemplateVolume volume, int buried, DataVersion target) throws IOException {
        MCABlockStateCodecSupport.Format format = paletteFormat(target);
        List<TemplateBlock> orderedBlocks = new ArrayList<>(volume.blocks());
        for (TemplateCell cell : volume.cleared()) {
            orderedBlocks.add(new TemplateBlock(cell.x(), cell.y(), cell.z(), AIR, null));
        }
        orderedBlocks.sort(BLOCK_ORDER);
        for (int index = 1; index < orderedBlocks.size(); index++) {
            if (BLOCK_ORDER.compare(orderedBlocks.get(index - 1), orderedBlocks.get(index)) == 0) {
                TemplateBlock duplicate = orderedBlocks.get(index);
                throw new IllegalArgumentException("Template has two blocks at " + duplicate.x() + "," + duplicate.y() + "," + duplicate.z());
            }
        }

        Map<String, Integer> paletteIndexes = new LinkedHashMap<>();
        List<VanillaBlockState> paletteStates = new ArrayList<>();
        for (TemplateBlock block : orderedBlocks) {
            String key = block.state().canonical();
            if (!paletteIndexes.containsKey(key)) {
                paletteIndexes.put(key, paletteStates.size());
                paletteStates.add(block.state());
            }
        }

        CompoundTag root = new CompoundTag();
        root.put("size", intList(volume.sizeX(), volume.sizeY() - buried, volume.sizeZ()));
        root.put("palette", palette(paletteStates, format));
        root.put("blocks", blocks(orderedBlocks, buried, paletteIndexes));
        root.put("entities", entities(volume.entities(), buried));
        root.putInt("DataVersion", target.getWorldDataVersion());

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(output)) {
            NBTUtil.write(new NamedTag("", root), gzip, false);
        }
        return output.toByteArray();
    }

    private static MCABlockStateCodecSupport.Format paletteFormat(DataVersion target) {
        return switch (target) {
            case V26_3, V26_4 -> MCABlockStateCodecSupport.Format.LOWERCASE;
            case V1_21_1, V26_1_2, V26_2 -> MCABlockStateCodecSupport.Format.CAPITALIZED;
            case UNSUPPORTED -> throw new IllegalArgumentException("Structure templates need a supported target version");
        };
    }

    private ListTag<CompoundTag> palette(List<VanillaBlockState> states, MCABlockStateCodecSupport.Format format) {
        ListTag<CompoundTag> palette = new ListTag<>(CompoundTag.class);
        for (VanillaBlockState state : states) {
            palette.add(state.toNbt(format));
        }
        return palette;
    }

    private ListTag<CompoundTag> entities(List<TemplateEntity> entries, int buried) {
        ListTag<CompoundTag> entities = new ListTag<>(CompoundTag.class);
        for (TemplateEntity entry : entries) {
            ListTag<DoubleTag> position = new ListTag<>(DoubleTag.class);
            position.add(new DoubleTag(entry.x() + 0.5));
            position.add(new DoubleTag(entry.y() - buried));
            position.add(new DoubleTag(entry.z() + 0.5));
            CompoundTag entity = new CompoundTag();
            entity.put("pos", position);
            entity.put("blockPos", intList(entry.x(), entry.y() - buried, entry.z()));
            entity.put("nbt", entry.nbt());
            entities.add(entity);
        }
        return entities;
    }

    private ListTag<CompoundTag> blocks(List<TemplateBlock> entries, int buried, Map<String, Integer> paletteIndexes) {
        ListTag<CompoundTag> blocks = new ListTag<>(CompoundTag.class);
        for (TemplateBlock entry : entries) {
            CompoundTag block = new CompoundTag();
            block.put("pos", intList(entry.x(), entry.y() - buried, entry.z()));
            block.putInt("state", paletteIndexes.get(entry.state().canonical()));
            if (entry.nbt() != null) {
                block.put("nbt", entry.nbt());
            }
            blocks.add(block);
        }
        return blocks;
    }

    private ListTag<IntTag> intList(int... values) {
        ListTag<IntTag> list = new ListTag<>(IntTag.class);
        for (int value : values) {
            list.add(new IntTag(value));
        }
        return list;
    }

    private record BlockPosition(int x, int y, int z) {
    }
}
