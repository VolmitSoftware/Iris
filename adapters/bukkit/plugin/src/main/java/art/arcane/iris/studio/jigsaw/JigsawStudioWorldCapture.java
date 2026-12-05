package art.arcane.iris.studio.jigsaw;

import art.arcane.iris.generation.block.BukkitTiles;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.platform.bukkit.BukkitBlockState;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.studio.jigsaw.JigsawStudioCapture.CapturedBlock;
import art.arcane.iris.studio.jigsaw.JigsawStudioCapture.CapturedConnector;
import art.arcane.iris.studio.jigsaw.JigsawStudioCapture.ChunkCaptureArea;
import art.arcane.iris.studio.jigsaw.JigsawStudioCapture.ChunkSnapshot;
import art.arcane.iris.studio.jigsaw.JigsawStudioCapture.LocalPosition;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KMap;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Jigsaw;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import static art.arcane.iris.studio.jigsaw.JigsawStudioCapture.displayedSourceConnectors;
import static art.arcane.iris.studio.jigsaw.JigsawStudioCapture.inversePosition;
import static art.arcane.iris.studio.jigsaw.JigsawStudioMarkerMetadata.restoreCapturedMetadataForDisplay;
import static art.arcane.iris.studio.jigsaw.JigsawStudioService.failureMessage;

/** Reads a bay's blocks, tile entities and jigsaw markers from the Bukkit world into capture snapshots. */
final class JigsawStudioWorldCapture {
    private JigsawStudioWorldCapture() {
    }

    static ChunkSnapshot captureChunkIntersection(
            World world,
            JigsawStudioBounds bounds,
            IrisJigsawPiece sourcePiece,
            IrisObject sourceObject,
            ChunkCaptureArea area
    ) throws IOException {
        return captureChunkIntersection(world, bounds, sourcePiece, sourceObject, area, 0);
    }

    static ChunkSnapshot captureChunkIntersection(
            World world,
            JigsawStudioBounds bounds,
            IrisJigsawPiece sourcePiece,
            IrisObject sourceObject,
            ChunkCaptureArea area,
            int displayRotationQuarterTurns
    ) throws IOException {
        return captureChunkIntersection(
                world,
                bounds,
                sourcePiece,
                sourceObject,
                area,
                displayRotationQuarterTurns,
                true);
    }

    static ChunkSnapshot captureChunkIntersection(
            World world,
            JigsawStudioBounds bounds,
            IrisJigsawPiece sourcePiece,
            IrisObject sourceObject,
            ChunkCaptureArea area,
            int displayRotationQuarterTurns,
            boolean connectorsVisible
    ) throws IOException {
        World captureWorld = Objects.requireNonNull(world, "Jigsaw Studio capture world");
        JigsawStudioBounds captureBounds = Objects.requireNonNull(bounds, "Jigsaw Studio capture bounds");
        IrisObject captureSource = Objects.requireNonNull(sourceObject, "Jigsaw Studio source object");
        ChunkCaptureArea captureArea = Objects.requireNonNull(area, "Jigsaw Studio chunk capture area");
        int quarterTurns = Math.floorMod(displayRotationQuarterTurns, 4);
        int sourceWidth = (quarterTurns & 1) == 0
                ? captureBounds.dimensions().width()
                : captureBounds.dimensions().depth();
        int sourceDepth = (quarterTurns & 1) == 0
                ? captureBounds.dimensions().depth()
                : captureBounds.dimensions().width();
        List<CapturedBlock> blocks = new ArrayList<>();
        List<CapturedConnector> connectors = new ArrayList<>();
        Map<LocalPosition, IrisJigsawConnector> hiddenConnectors = connectorsVisible
                ? Map.of()
                : displayedSourceConnectors(sourcePiece, captureBounds.dimensions(), quarterTurns);
        for (int x = captureArea.minimumX(); x < captureArea.maximumX(); x++) {
            for (int y = 0; y < bounds.dimensions().height(); y++) {
                for (int z = captureArea.minimumZ(); z < captureArea.maximumZ(); z++) {
                    Block block = captureWorld.getBlockAt(
                            captureBounds.originX() + x,
                            captureBounds.originY() + y,
                            captureBounds.originZ() + z);
                    BlockData blockData = block.getBlockData();
                    IrisJigsawConnector hiddenConnector = hiddenConnectors.get(new LocalPosition(x, y, z));
                    if (hiddenConnector != null) {
                        hiddenConnector.setFinalState(blockData.getAsString());
                        connectors.add(CapturedConnector.from(hiddenConnector));
                        if (isAir(blockData.getMaterial())) {
                            blocks.add(new CapturedBlock(x, y, z, BukkitBlockState.of(blockData), null));
                            continue;
                        }
                    }
                    if (hiddenConnector == null && blockData instanceof Jigsaw jigsaw) {
                        KMap<String, Object> nbt = BukkitPlatform.serializeTile(block.getLocation());
                        if (nbt == null) {
                            throw new IOException("Cannot read jigsaw marker NBT at "
                                    + block.getX() + "," + block.getY() + "," + block.getZ()
                                    + ". The active NMS binding must support tile serialization.");
                        }
                        IrisJigsawConnector connector;
                        try {
                            connector = JigsawStudioMarkerParser.parse(
                                    nbt, jigsaw.getOrientation().name().toLowerCase(Locale.ROOT), x, y, z);
                        } catch (IllegalArgumentException exception) {
                            throw new IOException("Invalid jigsaw marker at "
                                    + block.getX() + "," + block.getY() + "," + block.getZ()
                                    + ": " + failureMessage(exception), exception);
                        }
                        restoreCapturedMetadataForDisplay(
                                connector,
                                sourcePiece,
                                captureBounds.dimensions(),
                                quarterTurns);
                        BlockData finalData;
                        try {
                            finalData = Bukkit.createBlockData(connector.getFinalState());
                        } catch (IllegalArgumentException exception) {
                            throw new IOException("Invalid final_state '" + connector.getFinalState()
                                    + "' at " + block.getX() + "," + block.getY() + "," + block.getZ(), exception);
                        }
                        connector.setFinalState(finalData.getAsString());
                        connectors.add(CapturedConnector.from(connector));
                        if (finalData.getMaterial() != Material.STRUCTURE_VOID) {
                            blocks.add(new CapturedBlock(
                                    x,
                                    y,
                                    z,
                                    BukkitBlockState.of(finalData),
                                    null));
                        }
                        continue;
                    }
                    if (isAir(blockData.getMaterial())) {
                        LocalPosition sourcePosition = inversePosition(
                                x,
                                y,
                                z,
                                sourceWidth,
                                sourceDepth,
                                quarterTurns);
                        NativeBlockState retainedAir = retainedSourceAir(
                                captureSource,
                                sourcePosition.x(),
                                sourcePosition.y(),
                                sourcePosition.z(),
                                blockData);
                        if (retainedAir != null) {
                            blocks.add(new CapturedBlock(x, y, z, retainedAir, null));
                        }
                        continue;
                    }
                    if (blockData.getMaterial() == Material.STRUCTURE_VOID) {
                        continue;
                    }
                    blocks.add(new CapturedBlock(
                            x,
                            y,
                            z,
                            BukkitBlockState.of(blockData),
                            BukkitTiles.capture(block, false)));
                }
            }
        }
        return new ChunkSnapshot(captureArea, blocks, connectors);
    }

    static NativeBlockState retainedSourceAir(
            IrisObject sourceObject,
            int x,
            int y,
            int z,
            BlockData current
    ) {
        IrisObject source = Objects.requireNonNull(sourceObject, "Jigsaw Studio source object");
        BlockData currentState = Objects.requireNonNull(current, "Jigsaw Studio current block state");
        if (!isAir(currentState.getMaterial())
                || x < 0
                || y < 0
                || z < 0
                || x >= source.getW()
                || y >= source.getH()
                || z >= source.getD()) {
            return null;
        }
        NativeBlockState original = source.getBlocks().get(source.getSigned(x, y, z));
        return original != null && original.isAir() ? original : null;
    }

    private static boolean isAir(Material material) {
        return material == Material.AIR || material == Material.CAVE_AIR || material == Material.VOID_AIR;
    }

    static void storeConnectorFinalState(
            IrisObject object,
            int x,
            int y,
            int z,
            BlockData finalData
    ) {
        Objects.requireNonNull(object, "Jigsaw Studio captured object");
        BlockData activeFinalData = Objects.requireNonNull(finalData, "Jigsaw connector final state");
        if (activeFinalData.getMaterial() != Material.STRUCTURE_VOID) {
            object.setUnsigned(x, y, z, BukkitBlockState.of(activeFinalData));
        }
    }
}
