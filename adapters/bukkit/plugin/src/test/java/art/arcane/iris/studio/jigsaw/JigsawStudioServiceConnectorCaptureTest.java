package art.arcane.iris.studio.jigsaw;

import art.arcane.iris.generation.block.BukkitTiles;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.pack.value.IrisDirection;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.platform.bukkit.BukkitBlockState;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.jigsaw.JigsawJoint;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.studio.generation.JigsawStudioGenerator;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public class JigsawStudioServiceConnectorCaptureTest extends JigsawStudioServiceSupport {

    @Test
    public void rotatedConnectorFinalStatesReturnToStoredOrientation() throws IOException {
        JigsawStudioBounds bounds = new JigsawStudioBounds(
                0,
                64,
                0,
                new JigsawStudioCellDimensions(3, 1, 3));
        List<JigsawStudioCapture.ChunkCaptureArea> areas = JigsawStudioCapture.chunkIntersections(bounds);
        NativeBlockState sourceState = BukkitBlockState.of(directionalBlockData(BlockFace.NORTH));
        for (int quarterTurns = 1; quarterTurns <= 3; quarterTurns++) {
            IrisObjectRotation displayRotation = IrisObjectRotation.of(0, -90.0D * quarterTurns, 0);
            NativeBlockState displayedState = displayRotation.rotate(sourceState, 0, 0, 0);
            IrisDirection displayedDirection = displayRotation.rotate(IrisDirection.NORTH_NEGATIVE_Z);
            JigsawStudioCapture.CapturedConnector connector = new JigsawStudioCapture.CapturedConnector(
                    1,
                    0,
                    1,
                    displayedDirection,
                    IrisDirection.UP_POSITIVE_Y,
                    "test/pool",
                    "door",
                    "door",
                    "",
                    JigsawJoint.ALIGNED,
                    displayedState.key(),
                    -3,
                    7);
            JigsawStudioCapture.ChunkSnapshot snapshot = new JigsawStudioCapture.ChunkSnapshot(
                    areas.getFirst(),
                    List.of(),
                    List.of(connector));
            try (PlatformBinding binding = PlatformBinding.open()) {
                when(binding.registries().blockOrNull(
                        displayedState.key(), false)).thenReturn(displayedState);
                JigsawStudioCapture.Capture capture = JigsawStudioCapture.aggregateSnapshots(
                        bounds,
                        areas,
                        List.of(snapshot),
                        quarterTurns);

                assertEquals(sourceState.key(), capture.connectors().getFirst().getFinalState());
                assertEquals(-3, capture.connectors().getFirst().getSelectionPriority());
                assertEquals(7, capture.connectors().getFirst().getPlacementPriority());
            }
        }
    }

    @Test
    public void hiddenConnectorCapturesExactBlockStateTilePayloadAndMetadata() throws Throwable {
        JigsawStudioBounds bounds = new JigsawStudioBounds(
                0,
                64,
                0,
                new JigsawStudioCellDimensions(1, 1, 1));
        IrisJigsawConnector connector = connector()
                .setChannel("gate/owned")
                .setSelectionPriority(-7)
                .setPlacementPriority(11);
        IrisJigsawPiece piece = new IrisJigsawPiece().setConnectors(new KList<>());
        piece.getConnectors().add(connector);
        BlockData chestData = directionalBlockData(Material.CHEST, BlockFace.EAST);
        NativeBlockState chestState = BukkitBlockState.of(chestData);
        IrisObject sourceObject = new IrisObject(1, 1, 1);
        sourceObject.setUnsigned(0, 0, 0, chestState);
        KMap<String, Object> properties = new KMap<>();
        properties.put("CustomName", "Hidden Connector Chest");
        properties.put("Lock", "iris:hidden");
        TileData tileData = new TileData("minecraft:chest", properties);
        Block block = mock(Block.class);
        when(block.getBlockData()).thenReturn(chestData);
        World world = mock(World.class);
        when(world.getBlockAt(0, 64, 0)).thenReturn(block);
        JigsawStudioCapture.ChunkCaptureArea area = JigsawStudioCapture.chunkIntersections(bounds).getFirst();

        JigsawStudioCapture.ChunkSnapshot snapshot;
        try (MockedStatic<BukkitTiles> tiles = mockStatic(BukkitTiles.class)) {
            tiles.when(() -> BukkitTiles.capture(block, false)).thenReturn(tileData);
            snapshot = JigsawStudioWorldCapture.captureChunkIntersection(
                    world,
                    bounds,
                    piece,
                    sourceObject,
                    area,
                    0,
                    false);
        }
        JigsawStudioCapture.Capture capture = JigsawStudioCapture.aggregateSnapshots(
                bounds,
                List.of(area),
                List.of(snapshot));
        IrisObject restored = readCapturedObject(capture.objectContent(), chestState);
        IrisJigsawConnector captured = capture.connectors().getFirst();

        assertEquals(chestData.getAsString(), captured.getFinalState());
        assertEquals("gate/owned", captured.getChannel());
        assertEquals(-7, captured.getSelectionPriority());
        assertEquals(11, captured.getPlacementPriority());
        assertEquals(tileData, restored.getStates().get(restored.getSigned(0, 0, 0)));
        assertTrue(capture.hasBlockEntities());
    }

    @Test
    public void rotatedCapturesMatchAuthoredOrderByInverseSourcePosition() throws IOException {
        JigsawStudioBounds bounds = new JigsawStudioBounds(
                0,
                64,
                0,
                new JigsawStudioCellDimensions(5, 1, 3));
        List<JigsawStudioCapture.ChunkCaptureArea> areas = JigsawStudioCapture.chunkIntersections(bounds);
        IrisJigsawConnector sourceFirst = connectorAt(0, 0, 1)
                .setDirection(IrisDirection.NORTH_NEGATIVE_Z);
        IrisJigsawConnector sourceSecond = connectorAt(2, 0, 2)
                .setDirection(IrisDirection.EAST_POSITIVE_X);
        IrisJigsawPiece source = new IrisJigsawPiece().setConnectors(new KList<>());
        source.getConnectors().add(sourceFirst);
        source.getConnectors().add(sourceSecond);
        NativeBlockState sourceState = BukkitBlockState.of(
                directionalBlockData(Material.OBSERVER, BlockFace.NORTH));

        for (int quarterTurns = 1; quarterTurns <= 3; quarterTurns++) {
            IrisObjectRotation displayRotation = IrisObjectRotation.of(0, -90.0D * quarterTurns, 0);
            NativeBlockState displayedState = displayRotation.rotate(sourceState, 0, 0, 0);
            JigsawStudioCapture.CapturedConnector displayedFirst = displayedConnector(
                    sourceFirst,
                    bounds.dimensions(),
                    quarterTurns,
                    displayRotation,
                    displayedState.key());
            JigsawStudioCapture.CapturedConnector displayedSecond = displayedConnector(
                    sourceSecond,
                    bounds.dimensions(),
                    quarterTurns,
                    displayRotation,
                    displayedState.key());
            JigsawStudioCapture.ChunkSnapshot snapshot = new JigsawStudioCapture.ChunkSnapshot(
                    areas.getFirst(),
                    List.of(),
                    List.of(displayedSecond, displayedFirst));

            try (PlatformBinding binding = PlatformBinding.open()) {
                when(binding.registries().blockOrNull(displayedState.key(), false)).thenReturn(displayedState);
                JigsawStudioCapture.Capture capture = JigsawStudioCapture.aggregateSnapshots(
                        bounds,
                        areas,
                        List.of(snapshot),
                        quarterTurns);
                List<IrisJigsawConnector> ordered = JigsawStudioCapture.preserveCapturedConnectorOrder(
                        source,
                        capture.connectors());

                assertEquals(sourceFirst.getPosition(), ordered.getFirst().getPosition());
                assertEquals(sourceSecond.getPosition(), ordered.getLast().getPosition());
            }
        }
    }

    @Test
    public void rotatedBlockEntityPayloadReturnsToItsStoredCoordinateUnchanged() throws Throwable {
        JigsawStudioBounds bounds = new JigsawStudioBounds(
                0,
                64,
                0,
                new JigsawStudioCellDimensions(5, 2, 3));
        List<JigsawStudioCapture.ChunkCaptureArea> areas = JigsawStudioCapture.chunkIntersections(bounds);
        KMap<String, Object> properties = new KMap<>();
        properties.put("CustomName", "QA Chest");
        properties.put("Lock", "iris:test");
        TileData tileData = new TileData("minecraft:chest", properties);
        int[][] expectedPositions = {
                {0, 0, 0},
                {1, 1, 3},
                {3, 1, 1},
                {1, 1, 1}
        };
        for (int quarterTurns = 1; quarterTurns <= 3; quarterTurns++) {
            BlockData displayedData = directionalBlockData(Material.CHEST, BlockFace.EAST);
            NativeBlockState displayedState = BukkitBlockState.of(displayedData);
            JigsawStudioCapture.CapturedBlock capturedBlock = new JigsawStudioCapture.CapturedBlock(
                    1,
                    1,
                    1,
                    displayedState,
                    tileData);
            JigsawStudioCapture.ChunkSnapshot snapshot = new JigsawStudioCapture.ChunkSnapshot(
                    areas.getFirst(),
                    List.of(capturedBlock),
                    List.of());

            JigsawStudioCapture.Capture capture = JigsawStudioCapture.aggregateSnapshots(
                    bounds,
                    areas,
                    List.of(snapshot),
                    quarterTurns);
            IrisObject restored = readCapturedObject(capture.objectContent(), displayedState);
            int[] expected = expectedPositions[quarterTurns];
            TileData restoredTile = restored.getStates().get(restored.getSigned(
                    expected[0], expected[1], expected[2]));

            assertTrue(capture.hasBlockEntities());
            assertNotNull(restoredTile);
            assertEquals(tileData, restoredTile);
        }
    }

    @Test
    public void rotatedTilePayloadDoesNotBlockMaterialization() {
        KMap<String, Object> properties = new KMap<>();
        properties.put("CustomName", "QA Chest");
        TileData tileData = new TileData("minecraft:chest", properties);
        NativeBlockState state = BukkitBlockState.of(
                directionalBlockData(Material.CHEST, BlockFace.NORTH));
        JigsawStudioGenerator.RenderedBay rendered = JigsawStudioGenerator.RenderedBay.valid(
                new JigsawStudioCellDimensions(3, 2, 5),
                List.of(new JigsawStudioGenerator.RenderedBlock(0, 0, 0, state, tileData)),
                List.of());

        assertEquals("", JigsawStudioChunkWriter.validateMaterialization(rendered));
    }

    @Test
    public void explicitAirFinalStateRemainsInTheCapturedObject() throws Throwable {
        IrisObject object = new IrisObject(2, 2, 2);
        BlockData air = blockData(Material.AIR, "minecraft:air");
        BlockData structureVoid = blockData(Material.STRUCTURE_VOID, "minecraft:structure_void");

        JigsawStudioWorldCapture.storeConnectorFinalState(object, 0, 0, 0, air);
        JigsawStudioWorldCapture.storeConnectorFinalState(object, 1, 0, 0, structureVoid);

        IrisBlockVector airPosition = object.getSigned(0, 0, 0);
        IrisBlockVector structureVoidPosition = object.getSigned(1, 0, 0);
        assertTrue(object.getBlocks().containsKey(airPosition));
        assertEquals("minecraft:air", object.getBlocks().get(airPosition).key());
        assertFalse(object.getBlocks().containsKey(structureVoidPosition));

        assertAirRoundTrip(object);
    }

    @Test
    public void originalExplicitAirOutsideAConnectorSurvivesWhileNewAirRemainsAbsent() throws Throwable {
        IrisObject source = new IrisObject(2, 2, 2);
        BlockData air = blockData(Material.AIR, "minecraft:air");
        BlockData structureVoid = blockData(Material.STRUCTURE_VOID, "minecraft:structure_void");
        NativeBlockState sourceAir = mock(NativeBlockState.class);
        when(sourceAir.isAir()).thenReturn(true);
        when(sourceAir.key()).thenReturn("minecraft:air");
        source.setUnsigned(0, 0, 0, sourceAir);

        NativeBlockState retained = JigsawStudioWorldCapture.retainedSourceAir(source, 0, 0, 0, air);
        assertNotNull(retained);
        assertNull(JigsawStudioWorldCapture.retainedSourceAir(source, 1, 0, 0, air));
        assertNull(JigsawStudioWorldCapture.retainedSourceAir(source, 0, 0, 0, structureVoid));

        IrisObject captured = new IrisObject(2, 2, 2);
        captured.setUnsigned(0, 0, 0, retained);
        assertAirRoundTrip(captured);
    }

    private static void assertAirRoundTrip(IrisObject object) throws Throwable {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        object.write(output);
        NativeBlockState restoredAir = mock(NativeBlockState.class);
        when(restoredAir.key()).thenReturn("minecraft:air");
        PlatformRegistries registries = mock(PlatformRegistries.class);
        when(registries.block(anyString())).thenReturn(restoredAir);
        IrisPlatform platform = mock(IrisPlatform.class);
        when(platform.registries()).thenReturn(registries);
        IrisPlatforms.unbind();
        IrisPlatforms.bind(platform);
        try {
            IrisObject restored = new IrisObject();
            restored.read(new ByteArrayInputStream(output.toByteArray()));

            assertTrue(restored.getBlocks().containsKey(restored.getSigned(0, 0, 0)));
            assertEquals("minecraft:air", restored.getBlocks().get(restored.getSigned(0, 0, 0)).key());
            assertFalse(restored.getBlocks().containsKey(restored.getSigned(1, 0, 0)));
        } finally {
            IrisPlatforms.unbind();
        }
    }

    private static JigsawStudioCapture.CapturedConnector displayedConnector(
            IrisJigsawConnector source,
            JigsawStudioCellDimensions displayDimensions,
            int displayRotationQuarterTurns,
            IrisObjectRotation displayRotation,
            String finalState
    ) {
        IrisPosition displayedPosition = displayedPosition(
                source.getPosition(),
                displayDimensions,
                displayRotationQuarterTurns);
        return new JigsawStudioCapture.CapturedConnector(
                displayedPosition.getX(),
                displayedPosition.getY(),
                displayedPosition.getZ(),
                displayRotation.rotate(source.getDirection()),
                displayRotation.rotate(source.getTop()),
                source.getPool(),
                source.getName(),
                source.getTargetName(),
                source.getChannel(),
                source.getJoint(),
                finalState,
                source.getSelectionPriority(),
                source.getPlacementPriority());
    }

    private static IrisPosition displayedPosition(
            IrisPosition source,
            JigsawStudioCellDimensions displayDimensions,
            int displayRotationQuarterTurns
    ) {
        int quarterTurns = Math.floorMod(displayRotationQuarterTurns, 4);
        int sourceWidth = (quarterTurns & 1) == 0
                ? displayDimensions.width()
                : displayDimensions.depth();
        int sourceDepth = (quarterTurns & 1) == 0
                ? displayDimensions.depth()
                : displayDimensions.width();
        return switch (quarterTurns) {
            case 0 -> source;
            case 1 -> new IrisPosition(sourceDepth - 1 - source.getZ(), source.getY(), source.getX());
            case 2 -> new IrisPosition(
                    sourceWidth - 1 - source.getX(),
                    source.getY(),
                    sourceDepth - 1 - source.getZ());
            case 3 -> new IrisPosition(source.getZ(), source.getY(), sourceWidth - 1 - source.getX());
            default -> throw new IllegalStateException("Unreachable Jigsaw Studio test rotation");
        };
    }

    private static Directional directionalBlockData(BlockFace initialFacing) {
        return directionalBlockData(Material.OBSERVER, initialFacing);
    }

    private static Directional directionalBlockData(Material material, BlockFace initialFacing) {
        AtomicReference<BlockFace> facing = new AtomicReference<>(initialFacing);
        Directional data = mock(Directional.class);
        when(data.getFacing()).thenAnswer(invocation -> facing.get());
        when(data.getFaces()).thenReturn(Set.of(
                BlockFace.NORTH,
                BlockFace.EAST,
                BlockFace.SOUTH,
                BlockFace.WEST));
        doAnswer(invocation -> {
            facing.set(invocation.getArgument(0, BlockFace.class));
            return null;
        }).when(data).setFacing(any(BlockFace.class));
        when(data.getMaterial()).thenReturn(material);
        when(data.getAsString()).thenAnswer(invocation ->
                "minecraft:" + material.name().toLowerCase(Locale.ROOT) + "[facing="
                        + facing.get().name().toLowerCase(Locale.ROOT) + "]");
        when(data.clone()).thenAnswer(invocation -> directionalBlockData(material, facing.get()));
        return data;
    }

    private static IrisObject readCapturedObject(
            byte[] content,
            NativeBlockState restoredState
    ) throws Throwable {
        PlatformRegistries registries = mock(PlatformRegistries.class);
        when(registries.block(anyString())).thenReturn(restoredState);
        IrisPlatform platform = mock(IrisPlatform.class);
        when(platform.registries()).thenReturn(registries);
        IrisPlatforms.unbind();
        IrisPlatforms.bind(platform);
        try {
            IrisObject restored = new IrisObject();
            restored.read(new ByteArrayInputStream(content));
            return restored;
        } finally {
            IrisPlatforms.unbind();
        }
    }
}
