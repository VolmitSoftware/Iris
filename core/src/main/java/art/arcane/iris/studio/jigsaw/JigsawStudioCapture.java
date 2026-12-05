package art.arcane.iris.studio.jigsaw;

import art.arcane.iris.pack.value.IrisDirection;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.jigsaw.JigsawJoint;
import art.arcane.iris.generation.block.TileData;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.block.BlockStates;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

final class JigsawStudioCapture {
    private static final Comparator<IrisJigsawConnector> NEW_CONNECTOR_SOURCE_POSITION_ORDER = Comparator
            .comparingInt((IrisJigsawConnector connector) -> connector.getPosition().getX())
            .thenComparingInt(connector -> connector.getPosition().getY())
            .thenComparingInt(connector -> connector.getPosition().getZ());

    private JigsawStudioCapture() {
    }

    static long chunkKey(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) ^ (chunkZ & 0xffffffffL);
    }

    static List<ChunkCaptureArea> chunkIntersections(JigsawStudioBounds bounds) {
        JigsawStudioBounds captureBounds = Objects.requireNonNull(bounds, "Jigsaw Studio capture bounds");
        List<ChunkCaptureArea> areas = new ArrayList<>();
        int minimumChunkX = captureBounds.originX() >> 4;
        int maximumChunkX = captureBounds.maxX() >> 4;
        int minimumChunkZ = captureBounds.originZ() >> 4;
        int maximumChunkZ = captureBounds.maxZ() >> 4;
        for (int chunkX = minimumChunkX; chunkX <= maximumChunkX; chunkX++) {
            int chunkOriginX = chunkX << 4;
            int minimumX = Math.max(0, chunkOriginX - captureBounds.originX());
            int maximumX = Math.min(
                    captureBounds.dimensions().width(),
                    chunkOriginX + 16 - captureBounds.originX());
            for (int chunkZ = minimumChunkZ; chunkZ <= maximumChunkZ; chunkZ++) {
                int chunkOriginZ = chunkZ << 4;
                int minimumZ = Math.max(0, chunkOriginZ - captureBounds.originZ());
                int maximumZ = Math.min(
                        captureBounds.dimensions().depth(),
                        chunkOriginZ + 16 - captureBounds.originZ());
                areas.add(new ChunkCaptureArea(
                        chunkX,
                        chunkZ,
                        minimumX,
                        maximumX,
                        minimumZ,
                        maximumZ));
            }
        }
        return List.copyOf(areas);
    }

    static Map<LocalPosition, IrisJigsawConnector> displayedSourceConnectors(
            IrisJigsawPiece sourcePiece,
            JigsawStudioCellDimensions displayDimensions,
            int displayRotationQuarterTurns
    ) throws IOException {
        IrisJigsawPiece source = Objects.requireNonNull(sourcePiece, "Jigsaw Studio source piece");
        if (source.getConnectors() == null) {
            throw new IOException("Jigsaw Studio source piece has no connector list");
        }
        int quarterTurns = Math.floorMod(displayRotationQuarterTurns, 4);
        int sourceWidth = (quarterTurns & 1) == 0
                ? displayDimensions.width()
                : displayDimensions.depth();
        int sourceDepth = (quarterTurns & 1) == 0
                ? displayDimensions.depth()
                : displayDimensions.width();
        IrisObjectRotation rotation = IrisObjectRotation.of(0, -90.0D * quarterTurns, 0);
        Map<LocalPosition, IrisJigsawConnector> displayed = new HashMap<>(source.getConnectors().size());
        for (IrisJigsawConnector sourceConnector : source.getConnectors()) {
            LocalPosition sourcePosition = connectorPosition(sourceConnector, "source piece");
            LocalPosition position = forwardPosition(
                    sourcePosition.x(),
                    sourcePosition.y(),
                    sourcePosition.z(),
                    sourceWidth,
                    sourceDepth,
                    quarterTurns);
            IrisJigsawConnector connector = CapturedConnector.from(sourceConnector).toConnector()
                    .setPosition(new IrisPosition(position.x(), position.y(), position.z()))
                    .setDirection(rotation.rotate(sourceConnector.getDirection()))
                    .setTop(rotation.rotate(sourceConnector.getTop()));
            if (displayed.put(position, connector) != null) {
                throw new IOException("Jigsaw Studio source piece has duplicate displayed connector position "
                        + connectorLocation(position));
            }
        }
        return Map.copyOf(displayed);
    }

    static Capture aggregateSnapshots(
            JigsawStudioBounds bounds,
            List<ChunkCaptureArea> expectedAreas,
            List<ChunkSnapshot> snapshots
    ) throws IOException {
        return aggregateSnapshots(bounds, expectedAreas, snapshots, 0);
    }

    static Capture aggregateSnapshots(
            JigsawStudioBounds bounds,
            List<ChunkCaptureArea> expectedAreas,
            List<ChunkSnapshot> snapshots,
            int displayRotationQuarterTurns
    ) throws IOException {
        JigsawStudioBounds captureBounds = Objects.requireNonNull(bounds, "Jigsaw Studio capture bounds");
        int quarterTurns = Math.floorMod(displayRotationQuarterTurns, 4);
        List<ChunkSnapshot> ordered = orderedSnapshots(expectedAreas, snapshots);
        SnapshotAssembly assembly = new SnapshotAssembly(captureBounds, quarterTurns);
        for (ChunkSnapshot snapshot : ordered) {
            ChunkCaptureArea area = snapshot.area();
            for (CapturedBlock block : snapshot.blocks()) {
                assembly.addBlock(area, block);
            }
            for (CapturedConnector capturedConnector : snapshot.connectors()) {
                assembly.addConnector(area, capturedConnector);
            }
        }
        return assembly.toCapture();
    }

    /** Checks the snapshots cover exactly the required bay chunks, once each, and orders them by chunk. */
    private static List<ChunkSnapshot> orderedSnapshots(
            List<ChunkCaptureArea> expectedAreas,
            List<ChunkSnapshot> snapshots
    ) throws IOException {
        List<ChunkCaptureArea> requiredAreas = List.copyOf(expectedAreas);
        List<ChunkSnapshot> capturedSnapshots = List.copyOf(snapshots);
        Map<Long, ChunkCaptureArea> requiredByChunk = new HashMap<>();
        for (ChunkCaptureArea area : requiredAreas) {
            if (requiredByChunk.put(chunkKey(area.chunkX(), area.chunkZ()), area) != null) {
                throw new IOException("Duplicate required bay chunk " + area.chunkX() + "," + area.chunkZ());
            }
        }
        if (capturedSnapshots.size() != requiredByChunk.size()) {
            throw new IOException("Expected " + requiredByChunk.size() + " bay chunk snapshot(s), received "
                    + capturedSnapshots.size());
        }
        Map<Long, ChunkSnapshot> capturedByChunk = new HashMap<>();
        for (ChunkSnapshot snapshot : capturedSnapshots) {
            ChunkCaptureArea area = snapshot.area();
            long key = chunkKey(area.chunkX(), area.chunkZ());
            ChunkCaptureArea required = requiredByChunk.get(key);
            if (!area.equals(required)) {
                throw new IOException("Unexpected bay chunk intersection for "
                        + area.chunkX() + "," + area.chunkZ());
            }
            if (capturedByChunk.put(key, snapshot) != null) {
                throw new IOException("Duplicate bay chunk snapshot " + area.chunkX() + "," + area.chunkZ());
            }
        }
        if (!capturedByChunk.keySet().containsAll(requiredByChunk.keySet())) {
            throw new IOException("One or more required bay chunk snapshots are missing");
        }

        List<ChunkSnapshot> ordered = new ArrayList<>(capturedSnapshots);
        ordered.sort(Comparator
                .comparingInt((ChunkSnapshot snapshot) -> snapshot.area().chunkX())
                .thenComparingInt(snapshot -> snapshot.area().chunkZ()));
        return ordered;
    }

    /** Builds the source-orientation object and connectors from displayed bay blocks, undoing the display rotation. */
    private static final class SnapshotAssembly {
        private final int height;
        private final int quarterTurns;
        private final int sourceWidth;
        private final int sourceDepth;
        private final IrisObject object;
        private final IrisObjectRotation inverseRotation;
        private final List<IrisJigsawConnector> connectors = new ArrayList<>();
        private final Set<LocalPosition> capturedBlocks = new HashSet<>();
        private final Set<LocalPosition> capturedConnectors = new HashSet<>();
        private boolean hasBlockEntities;

        private SnapshotAssembly(JigsawStudioBounds captureBounds, int quarterTurns) {
            this.height = captureBounds.dimensions().height();
            this.quarterTurns = quarterTurns;
            boolean upright = (quarterTurns & 1) == 0;
            this.sourceWidth = upright ? captureBounds.dimensions().width() : captureBounds.dimensions().depth();
            this.sourceDepth = upright ? captureBounds.dimensions().depth() : captureBounds.dimensions().width();
            this.object = new IrisObject(sourceWidth, height, sourceDepth);
            this.inverseRotation = IrisObjectRotation.of(0, 90.0D * quarterTurns, 0);
        }

        private void addBlock(ChunkCaptureArea area, CapturedBlock block) throws IOException {
            if (!area.contains(block.x(), block.z()) || block.y() < 0 || block.y() >= height) {
                throw new IOException("Captured block falls outside bay chunk "
                        + area.chunkX() + "," + area.chunkZ());
            }
            LocalPosition position = inversePosition(
                    block.x(), block.y(), block.z(), sourceWidth, sourceDepth, quarterTurns);
            if (!capturedBlocks.add(position)) {
                throw new IOException("Duplicate captured block at "
                        + block.x() + "," + block.y() + "," + block.z());
            }
            NativeBlockState sourceState = quarterTurns == 0
                    ? block.state()
                    : inverseRotation.rotate(block.state(), 0, 0, 0);
            if (sourceState == null) {
                throw new IOException("Captured block state cannot be inverse-rotated at "
                        + block.x() + "," + block.y() + "," + block.z());
            }
            object.setUnsigned(position.x(), position.y(), position.z(), sourceState);
            TileData tileData = block.tileData();
            if (tileData != null) {
                object.setUnsignedTile(position.x(), position.y(), position.z(), tileData.clone());
                hasBlockEntities = true;
            }
        }

        private void addConnector(ChunkCaptureArea area, CapturedConnector capturedConnector) throws IOException {
            if (!area.contains(capturedConnector.x(), capturedConnector.z())
                    || capturedConnector.y() < 0
                    || capturedConnector.y() >= height) {
                throw new IOException("Captured connector falls outside bay chunk "
                        + area.chunkX() + "," + area.chunkZ());
            }
            LocalPosition position = inversePosition(
                    capturedConnector.x(),
                    capturedConnector.y(),
                    capturedConnector.z(),
                    sourceWidth,
                    sourceDepth,
                    quarterTurns);
            if (!capturedConnectors.add(position)) {
                throw new IOException("Duplicate captured connector at "
                        + capturedConnector.x() + "," + capturedConnector.y() + ","
                        + capturedConnector.z());
            }
            IrisJigsawConnector connector = capturedConnector.toConnector();
            if (quarterTurns != 0) {
                unrotateConnector(connector, position, capturedConnector);
            }
            connectors.add(connector);
        }

        private void unrotateConnector(IrisJigsawConnector connector, LocalPosition position,
                                       CapturedConnector capturedConnector) throws IOException {
            connector.setPosition(new IrisPosition(position.x(), position.y(), position.z()));
            connector.setDirection(inverseRotation.rotate(connector.getDirection()));
            connector.setTop(inverseRotation.rotate(connector.getTop()));
            NativeBlockState finalState = BlockStates.getStateOrNull(connector.getFinalState(), false);
            if (finalState == null) {
                throw new IOException("Captured connector final state cannot be parsed at "
                        + capturedConnector.x() + "," + capturedConnector.y() + ","
                        + capturedConnector.z());
            }
            NativeBlockState sourceFinalState = inverseRotation.rotate(finalState, 0, 0, 0);
            if (sourceFinalState == null) {
                throw new IOException("Captured connector final state cannot be inverse-rotated at "
                        + capturedConnector.x() + "," + capturedConnector.y() + ","
                        + capturedConnector.z());
            }
            connector.setFinalState(sourceFinalState.key());
        }

        private Capture toCapture() throws IOException {
            try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                object.write(output);
                return new Capture(output.toByteArray(), connectors, hasBlockEntities);
            }
        }
    }

    static List<IrisJigsawConnector> preserveCapturedConnectorOrder(
            IrisJigsawPiece sourcePiece,
            List<IrisJigsawConnector> capturedConnectors
    ) throws IOException {
        IrisJigsawPiece source = Objects.requireNonNull(sourcePiece, "Jigsaw Studio source piece");
        List<IrisJigsawConnector> sourceConnectors = source.getConnectors();
        if (sourceConnectors == null) {
            throw new IOException("Jigsaw Studio source piece has no connector list");
        }
        List<IrisJigsawConnector> captured = new ArrayList<>(Objects.requireNonNull(
                capturedConnectors,
                "Jigsaw Studio captured connectors"));
        Map<LocalPosition, IrisJigsawConnector> capturedByPosition = new HashMap<>(captured.size());
        for (IrisJigsawConnector connector : captured) {
            LocalPosition position = connectorPosition(connector, "captured");
            if (capturedByPosition.put(position, connector) != null) {
                throw new IOException("Jigsaw Studio capture has duplicate connector position "
                        + connectorLocation(position));
            }
        }

        List<IrisJigsawConnector> ordered = new ArrayList<>(captured.size());
        Set<LocalPosition> sourcePositions = new HashSet<>(sourceConnectors.size());
        for (IrisJigsawConnector connector : sourceConnectors) {
            LocalPosition position = connectorPosition(connector, "source piece");
            if (!sourcePositions.add(position)) {
                throw new IOException("Jigsaw Studio source piece has duplicate connector position "
                        + connectorLocation(position));
            }
            IrisJigsawConnector matched = capturedByPosition.remove(position);
            if (matched != null) {
                ordered.add(matched);
            }
        }

        List<IrisJigsawConnector> appended = new ArrayList<>(capturedByPosition.values());
        appended.sort(NEW_CONNECTOR_SOURCE_POSITION_ORDER);
        ordered.addAll(appended);
        return List.copyOf(ordered);
    }

    private static LocalPosition connectorPosition(IrisJigsawConnector connector, String owner) throws IOException {
        if (connector == null || connector.getPosition() == null) {
            throw new IOException("Jigsaw Studio " + owner + " contains a connector without a position");
        }
        IrisPosition position = connector.getPosition();
        return new LocalPosition(position.getX(), position.getY(), position.getZ());
    }

    private static String connectorLocation(LocalPosition position) {
        return position.x() + "," + position.y() + "," + position.z();
    }

    static LocalPosition inversePosition(
            int x,
            int y,
            int z,
            int sourceWidth,
            int sourceDepth,
            int displayRotationQuarterTurns
    ) {
        return switch (Math.floorMod(displayRotationQuarterTurns, 4)) {
            case 0 -> new LocalPosition(x, y, z);
            case 1 -> new LocalPosition(z, y, sourceDepth - 1 - x);
            case 2 -> new LocalPosition(sourceWidth - 1 - x, y, sourceDepth - 1 - z);
            case 3 -> new LocalPosition(sourceWidth - 1 - z, y, x);
            default -> throw new IllegalStateException("Unreachable Jigsaw Studio inverse rotation");
        };
    }

    static LocalPosition forwardPosition(
            int x,
            int y,
            int z,
            int sourceWidth,
            int sourceDepth,
            int displayRotationQuarterTurns
    ) {
        return switch (Math.floorMod(displayRotationQuarterTurns, 4)) {
            case 0 -> new LocalPosition(x, y, z);
            case 1 -> new LocalPosition(sourceDepth - 1 - z, y, x);
            case 2 -> new LocalPosition(sourceWidth - 1 - x, y, sourceDepth - 1 - z);
            case 3 -> new LocalPosition(z, y, sourceWidth - 1 - x);
            default -> throw new IllegalStateException("Unreachable Jigsaw Studio display rotation");
        };
    }

    static void requireWorkcellTopology(
            JigsawStudioBay workcell,
            List<IrisJigsawConnector> connectors,
            int displayRotationQuarterTurns
    ) throws IOException {
        JigsawPlanarArchetype expected = workcell.archetype().orElse(null);
        if (expected == null) {
            return;
        }
        int mask = 0;
        for (IrisJigsawConnector connector : connectors) {
            mask |= switch (connector.getDirection()) {
                case NORTH_NEGATIVE_Z -> JigsawPlanarDirection.NORTH.bit();
                case EAST_POSITIVE_X -> JigsawPlanarDirection.EAST.bit();
                case SOUTH_POSITIVE_Z -> JigsawPlanarDirection.SOUTH.bit();
                case WEST_NEGATIVE_X -> JigsawPlanarDirection.WEST.bit();
                case UP_POSITIVE_Y, DOWN_NEGATIVE_Y -> throw new WorkcellTopologyException(
                        "Planar workcell '" + workcell.stableId()
                                + "' cannot save a vertical connector. Remove it or use Reset Connector Blocks.");
            };
        }
        JigsawPlanarTopology sourceTopology = JigsawPlanarTopology.fromMask(mask);
        JigsawPlanarTopology displayedTopology = sourceTopology.rotateClockwise(displayRotationQuarterTurns);
        if (displayedTopology != expected.canonicalTopology()) {
            throw new WorkcellTopologyException("Workcell '" + workcell.stableId() + "' requires "
                    + topologyDescription(expected.canonicalTopology())
                    + ", but the edited markers form "
                    + topologyDescription(displayedTopology)
                    + ". Use Reset Connector Blocks to restore the saved topology, or edit the markers to match the floor glyph.");
        }
    }

    private static String topologyDescription(JigsawPlanarTopology topology) {
        int connectorCount = topology.directions().size();
        return topology.name().toLowerCase(Locale.ROOT).replace('_', ' ')
                + " (" + connectorCount + " horizontal connector"
                + (connectorCount == 1 ? "" : "s") + ")";
    }

    record ChunkCaptureArea(
            int chunkX,
            int chunkZ,
            int minimumX,
            int maximumX,
            int minimumZ,
            int maximumZ
    ) {
        ChunkCaptureArea {
            if (minimumX < 0 || minimumZ < 0 || maximumX <= minimumX || maximumZ <= minimumZ) {
                throw new IllegalArgumentException("Jigsaw Studio chunk capture intersection is invalid");
            }
        }

        boolean contains(int x, int z) {
            return x >= minimumX && x < maximumX && z >= minimumZ && z < maximumZ;
        }
    }

    record CapturedBlock(
            int x,
            int y,
            int z,
            NativeBlockState state,
            TileData tileData
    ) {
        CapturedBlock {
            Objects.requireNonNull(state, "Jigsaw Studio captured block state");
            tileData = tileData == null ? null : tileData.clone();
        }

        public TileData tileData() {
            return tileData == null ? null : tileData.clone();
        }
    }

    record CapturedConnector(
            int x,
            int y,
            int z,
            IrisDirection direction,
            IrisDirection top,
            String pool,
            String name,
            String targetName,
            String channel,
            JigsawJoint joint,
            String finalState,
            int selectionPriority,
            int placementPriority
    ) {
        CapturedConnector {
            Objects.requireNonNull(direction, "Jigsaw Studio captured connector direction");
            Objects.requireNonNull(top, "Jigsaw Studio captured connector top");
            Objects.requireNonNull(pool, "Jigsaw Studio captured connector pool");
            Objects.requireNonNull(name, "Jigsaw Studio captured connector name");
            Objects.requireNonNull(targetName, "Jigsaw Studio captured connector target");
            channel = channel == null ? "" : channel;
            Objects.requireNonNull(joint, "Jigsaw Studio captured connector joint");
            Objects.requireNonNull(finalState, "Jigsaw Studio captured connector final state");
        }

        static CapturedConnector from(IrisJigsawConnector connector) {
            IrisJigsawConnector source = Objects.requireNonNull(connector, "Jigsaw Studio captured connector");
            IrisPosition position = source.getPosition();
            return new CapturedConnector(
                    position.getX(),
                    position.getY(),
                    position.getZ(),
                    source.getDirection(),
                    source.getTop(),
                    source.getPool(),
                    source.getName(),
                    source.getTargetName(),
                    source.getChannel(),
                    source.getJoint(),
                    source.getFinalState(),
                    source.getSelectionPriority(),
                    source.getPlacementPriority());
        }

        IrisJigsawConnector toConnector() {
            return new IrisJigsawConnector()
                    .setPosition(new IrisPosition(x, y, z))
                    .setDirection(direction)
                    .setTop(top)
                    .setPool(pool)
                    .setName(name)
                    .setTargetName(targetName)
                    .setChannel(channel)
                    .setJoint(joint)
                    .setFinalState(finalState)
                    .setSelectionPriority(selectionPriority)
                    .setPlacementPriority(placementPriority);
        }
    }

    record ChunkSnapshot(
            ChunkCaptureArea area,
            List<CapturedBlock> blocks,
            List<CapturedConnector> connectors
    ) {
        ChunkSnapshot {
            Objects.requireNonNull(area, "Jigsaw Studio captured chunk area");
            blocks = List.copyOf(blocks);
            connectors = List.copyOf(connectors);
        }
    }

    record LocalPosition(int x, int y, int z) {
    }

    record Capture(byte[] objectContent, List<IrisJigsawConnector> connectors, boolean hasBlockEntities) {
        Capture {
            objectContent = Objects.requireNonNull(objectContent, "Jigsaw Studio object content").clone();
            connectors = List.copyOf(connectors);
        }

        public byte[] objectContent() {
            return objectContent.clone();
        }
    }

    static final class WorkcellTopologyException extends IOException {
        WorkcellTopologyException(String message) {
            super(message);
        }
    }
}
