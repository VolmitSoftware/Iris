package art.arcane.iris.studio.jigsaw;

import art.arcane.iris.generation.block.BlockStates;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Turns a seed preview's placed pieces into explicit block states and works out which blocks a re-render changes. */
public final class JigsawStudioPreviewPlanner {
    private static final int MAX_BLOCKS = 250_000;
    static final String AIR = "minecraft:air";
    private static final String STRUCTURE_VOID = "minecraft:structure_void";

    private JigsawStudioPreviewPlanner() {
    }

    public static PreviewPlan plan(List<PlacedStructurePiece> pieces) throws IOException {
        List<PlacedStructurePiece> source = List.copyOf(Objects.requireNonNull(
                pieces,
                "Jigsaw Studio preview pieces"));
        if (source.isEmpty()) {
            return PreviewPlan.empty();
        }
        Map<BlockPosition, String> blocks = new LinkedHashMap<>();
        int minimumX = Integer.MAX_VALUE;
        int minimumY = Integer.MAX_VALUE;
        int minimumZ = Integer.MAX_VALUE;
        int maximumX = Integer.MIN_VALUE;
        int maximumY = Integer.MIN_VALUE;
        int maximumZ = Integer.MIN_VALUE;
        for (PlacedStructurePiece piece : source) {
            if (piece == null || piece.getObject() == null || piece.getPiece() == null
                    || piece.getRotation() == null) {
                throw new IOException("Jigsaw Studio preview contains an incomplete placed piece");
            }
            minimumX = Math.min(minimumX, piece.getMinX());
            minimumY = Math.min(minimumY, piece.getMinY());
            minimumZ = Math.min(minimumZ, piece.getMinZ());
            maximumX = Math.max(maximumX, piece.getMaxX());
            maximumY = Math.max(maximumY, piece.getMaxY());
            maximumZ = Math.max(maximumZ, piece.getMaxZ());
            appendObject(blocks, piece);
            appendFinalStates(blocks, piece);
            if (blocks.size() > MAX_BLOCKS) {
                throw new IOException("The seed-1337 preview exceeds the Studio render limit of "
                        + MAX_BLOCKS + " explicit blocks");
            }
        }
        return new PreviewPlan(
                Map.copyOf(blocks),
                new PreviewBounds(minimumX, minimumY, minimumZ, maximumX, maximumY, maximumZ));
    }
    private static void appendObject(
            Map<BlockPosition, String> blocks,
            PlacedStructurePiece piece
    ) throws IOException {
        IrisObject object = piece.getObject();
        IrisObjectRotation rotation = piece.getRotation();
        for (Map.Entry<IrisBlockVector, NativeBlockState> entry : object.getBlocks()) {
            IrisBlockVector rotated = rotation.rotate(entry.getKey());
            NativeBlockState state = rotation.rotate(entry.getValue(), 0, 0, 0);
            putState(
                    blocks,
                    new BlockPosition(
                            piece.getX() + rotated.getBlockX(),
                            piece.getY() + rotated.getBlockY(),
                            piece.getZ() + rotated.getBlockZ()),
                    state,
                    "object block");
        }
    }

    private static void appendFinalStates(
            Map<BlockPosition, String> blocks,
            PlacedStructurePiece piece
    ) throws IOException {
        IrisObject object = piece.getObject();
        IrisObjectRotation rotation = piece.getRotation();
        if (piece.getPiece().getConnectors() == null) {
            return;
        }
        for (IrisJigsawConnector connector : piece.getPiece().getConnectors()) {
            if (connector == null || connector.getPosition() == null) {
                throw new IOException("Jigsaw Studio preview contains an incomplete connector");
            }
            IrisBlockVector signed = new IrisBlockVector(
                    connector.getPosition().getX() - object.getCenter().getBlockX(),
                    connector.getPosition().getY() - object.getCenter().getBlockY(),
                    connector.getPosition().getZ() - object.getCenter().getBlockZ());
            IrisBlockVector rotated = rotation.rotate(signed);
            NativeBlockState source = BlockStates.getStateOrNull(connector.getFinalState(), false);
            NativeBlockState state = source == null ? null : rotation.rotate(source, 0, 0, 0);
            putState(
                    blocks,
                    new BlockPosition(
                            piece.getX() + rotated.getBlockX(),
                            piece.getY() + rotated.getBlockY(),
                            piece.getZ() + rotated.getBlockZ()),
                    state,
                    "connector final state");
        }
    }

    private static void putState(
            Map<BlockPosition, String> blocks,
            BlockPosition position,
            NativeBlockState state,
            String source
    ) throws IOException {
        if (state == null || state.key() == null || state.key().isBlank()) {
            throw new IOException("Jigsaw Studio preview could not resolve a " + source);
        }
        String key = state.key();
        if (AIR.equals(key) || STRUCTURE_VOID.equals(key)) {
            blocks.remove(position);
            return;
        }
        blocks.put(position, key);
    }
    static Map<Long, List<BlockUpdate>> updates(
            Map<BlockPosition, String> previous,
            Map<BlockPosition, String> next,
            Set<BlockPosition> uncertain
    ) {
        Set<BlockPosition> positions = new HashSet<>(previous.keySet());
        positions.addAll(next.keySet());
        positions.addAll(uncertain);
        Map<Long, List<BlockUpdate>> updates = new HashMap<>();
        for (BlockPosition position : positions) {
            String nextState = next.getOrDefault(position, AIR);
            if (!requiresUpdate(position, previous, next, uncertain)) {
                continue;
            }
            updates.computeIfAbsent(
                    JigsawStudioCapture.chunkKey(position.x() >> 4, position.z() >> 4),
                    ignored -> new ArrayList<>()).add(new BlockUpdate(position, nextState));
        }
        return updates;
    }

    static boolean requiresUpdate(
            BlockPosition position,
            Map<BlockPosition, String> previous,
            Map<BlockPosition, String> next,
            Set<BlockPosition> uncertain
    ) {
        return uncertain.contains(position)
                || !next.getOrDefault(position, AIR).equals(previous.get(position));
    }
    static int chunkX(long chunkKey) {
        return (int) (chunkKey >> 32);
    }

    static int chunkZ(long chunkKey) {
        return (int) chunkKey;
    }

    public record PreviewPlan(Map<BlockPosition, String> blocks, PreviewBounds bounds) {
        public PreviewPlan {
            blocks = Map.copyOf(Objects.requireNonNull(blocks, "Jigsaw Studio preview blocks"));
            bounds = Objects.requireNonNull(bounds, "Jigsaw Studio preview bounds");
        }

        static PreviewPlan empty() {
            return new PreviewPlan(Map.of(), PreviewBounds.empty());
        }
    }

    public record PreviewBounds(
            int minimumX,
            int minimumY,
            int minimumZ,
            int maximumX,
            int maximumY,
            int maximumZ
    ) {
        static PreviewBounds empty() {
            return new PreviewBounds(0, 0, 0, -1, -1, -1);
        }

        public boolean isEmpty() {
            return maximumX < minimumX || maximumY < minimumY || maximumZ < minimumZ;
        }

        public int centerX() {
            return isEmpty() ? 0 : minimumX + (maximumX - minimumX) / 2;
        }

        public int centerZ() {
            return isEmpty() ? 0 : minimumZ + (maximumZ - minimumZ) / 2;
        }

        public boolean contains(int x, int y, int z) {
            return !isEmpty()
                    && x >= minimumX && x <= maximumX
                    && y >= minimumY && y <= maximumY
                    && z >= minimumZ && z <= maximumZ;
        }
    }

    public record BlockPosition(int x, int y, int z) {
    }
    record BlockUpdate(BlockPosition position, String stateKey) {
    }
}
