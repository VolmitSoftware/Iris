/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.block.BlockStates;
import art.arcane.iris.generation.decoration.tree.TreeBlockMaterial;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.structure.object.IObjectPlacer;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.math.BlockPosition;
import art.arcane.volmlib.util.matter.MatterStructurePOI;

import java.io.File;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * What a placed object leaves in the mantle besides its blocks: the {@code key@id} marker that lets a reloaded
 * chunk find its object again, the tree material that keeps leaves attached, and the buried-treasure point of
 * interest for dolphin-target chests.
 */
final class ObjectPlacementMarkers {
    private static final String MISSING_LOAD_KEY_KIND = "marker-missing-load-key";
    private static final int MAXIMUM_TREE_MATERIALS = 8192;
    private static final Map<NativeBlockState, TreeBlockMaterial> TREE_MATERIALS = new ConcurrentHashMap<>();

    private ObjectPlacementMarkers() {
    }

    static String placementMarker(IrisObject object, int id, String context) {
        String key = object == null ? null : object.getLoadKey();
        if (key == null || key.isEmpty() || key.equals("null")) {
            warnMissingLoadKeyOnce(object, context);
            return null;
        }
        return key + "@" + id;
    }

    static boolean isTreePlacement(IrisObject object, IrisObjectPlacement placement) {
        String key = object == null ? null : object.getLoadKey();
        return (key != null && key.startsWith("trees/"))
                || (placement != null && placement.getTrees() != null && placement.getTrees().isNotEmpty());
    }

    /** Writes the marker and tree material of every placed block into {@code target}. */
    static BiConsumer<BlockPosition, NativeBlockState> marking(IObjectPlacer target, String marker, boolean treePlacement) {
        return (block, data) -> markBlock(target, marker, treePlacement, block, data);
    }

    /** {@link #marking} plus the buried-treasure point of interest on chests of an underwater dolphin target. */
    static BiConsumer<BlockPosition, NativeBlockState> markingWithTreasure(
            IObjectPlacer target,
            String marker,
            boolean treePlacement,
            IrisObjectPlacement placement
    ) {
        return (block, data) -> {
            markBlock(target, marker, treePlacement, block, data);
            if (placement.isDolphinTarget() && placement.isUnderwater() && BlockStates.isStorageChest(data)) {
                target.setData(block.getX(), block.getY(), block.getZ(), MatterStructurePOI.BURIED_TREASURE);
            }
        };
    }

    private static void markBlock(
            IObjectPlacer target,
            String marker,
            boolean treePlacement,
            BlockPosition block,
            NativeBlockState data
    ) {
        if (marker == null) {
            return;
        }
        target.setData(block.getX(), block.getY(), block.getZ(), marker);
        if (treePlacement) {
            writeTreeMaterial(target, block.getX(), block.getY(), block.getZ(), data);
        }
    }

    private static void writeTreeMaterial(IObjectPlacer placer, int x, int y, int z, NativeBlockState data) {
        TreeBlockMaterial material = TREE_MATERIALS.get(data);
        if (material == null) {
            material = TreeBlockMaterial.of(data);
            if (TREE_MATERIALS.size() < MAXIMUM_TREE_MATERIALS) {
                TREE_MATERIALS.putIfAbsent(data, material);
            }
        }
        placer.setData(x, y, z, material);
    }

    /**
     * Keyed by call-site context and object class only: the file path and coordinates stay in the message,
     * never in the key, so the key space is bounded.
     */
    private static void warnMissingLoadKeyOnce(IrisObject object, String context) {
        String fingerprint = context + "|" + (object == null ? "<null>" : object.getClass().getSimpleName());
        IrisData pack = object == null ? null : object.getLoader();
        File file = object == null ? null : object.getLoadFile();
        IrisLogging.warnOnce(IrisData.onceKey(pack, MISSING_LOAD_KEY_KIND, fingerprint),
                "Skipping placement marker write: IrisObject has no loadKey (context=" + context
                        + ", file=" + (file == null ? "<unknown>" : file.getPath()) + "). "
                        + "This would previously produce 'Couldn't find Object: null' warnings on chunk reload.");
    }
}
