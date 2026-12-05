package art.arcane.iris.studio.jigsaw;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.studio.generation.JigsawStudioGenerator;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.event.world.ChunkLoadEvent;
import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class JigsawStudioServiceHydrationTest extends JigsawStudioServiceSupport {
    @Test
    public void markerHydrationUsesValidIdentifiersAndCaptureRestoresIrisKeysAndChannels() {
        IrisJigsawConnector source = connector()
                .setPool("fort/start")
                .setName("door")
                .setTargetName("door")
                .setChannel("castle/door")
                .setSelectionPriority(-4)
                .setPlacementPriority(17);
        IrisJigsawPiece piece = new IrisJigsawPiece().setConnectors(new KList<>());
        piece.getConnectors().add(source);

        KMap<String, Object> nbt = JigsawStudioMarkerMetadata.markerNbt(source);
        assertEquals("iris:fort/start", nbt.get("pool"));
        assertEquals("iris:door", nbt.get("name"));
        assertEquals(-4, nbt.get("selection_priority"));
        assertEquals(17, nbt.get("placement_priority"));
        assertFalse(nbt.containsKey("channel"));

        IrisJigsawConnector captured = connector()
                .setPool("fort/start")
                .setName("iris:door")
                .setTargetName("iris:door");
        JigsawStudioMarkerMetadata.restoreCapturedMetadata(captured, piece);

        assertEquals("fort/start", captured.getPool());
        assertEquals("door", captured.getName());
        assertEquals("door", captured.getTargetName());
        assertEquals("castle/door", captured.getChannel());
    }

    @Test
    public void authoredBayReadinessRequiresEveryChunkToPopulateAndHydrate() {
        JigsawStudioChunkWriter.BayPopulation population = new JigsawStudioChunkWriter.BayPopulation(
                Set.of(11L, 12L), "");

        assertFalse(population.readiness().ready());
        assertTrue(population.markGenerated(11L));
        assertTrue(population.needsApplication(11L));
        population.markApplied(11L);
        assertTrue(population.needsVerification(11L));
        population.markHydrated(11L);
        assertFalse(population.readiness().ready());

        assertTrue(population.markGenerated(12L));
        population.markApplied(12L);
        population.markHydrated(12L);

        JigsawStudioSaveLifecycle.BayReadiness readiness = population.readiness();
        assertTrue(readiness.ready());
        assertEquals(2, readiness.requiredChunks());
        assertEquals(2, readiness.generatedChunks());
        assertEquals(2, readiness.hydratedChunks());
    }

    @Test
    public void chunkLoadRecoversAGenerationSignalMissedDuringStudioRegistration()
            throws ReflectiveOperationException {
        UUID worldId = UUID.fromString("55555555-5555-5555-5555-555555555555");
        JigsawStudioCellDimensions dimensions = new JigsawStudioCellDimensions(16, 16, 16);
        JigsawStudioLayout layout = JigsawStudioLayout.create(
                JigsawStudioMode.PLANAR_JIGSAW,
                dimensions,
                new JigsawStudioVariantCatalog(List.of(planarVariant(true, true))));
        JigsawStudioBay blank = layout.get("workcell/blank");
        long chunkKey = ((long) 1 << 32) ^ 1L;
        JigsawStudioChunkWriter.BayPopulation population =
                new JigsawStudioChunkWriter.BayPopulation(Set.of(chunkKey), "");
        ConcurrentHashMap<String, JigsawStudioChunkWriter.BayPopulation> populations = new ConcurrentHashMap<>();
        populations.put(blank.stableId(), population);

        World world = mock(World.class);
        when(world.getUID()).thenReturn(worldId);
        JigsawStudioGenerator generator = mock(JigsawStudioGenerator.class);
        when(generator.getLayout()).thenReturn(layout);
        JigsawStudioActivation.Request request = mock(JigsawStudioActivation.Request.class);
        when(request.requestId()).thenReturn(UUID.randomUUID());
        when(generator.getRequest()).thenReturn(request);
        when(generator.renderBay(any(JigsawStudioBay.class)))
                .thenReturn(JigsawStudioGenerator.RenderedBay.empty(dimensions));
        Class<?> studioType = Class.forName(JigsawStudioService.class.getName() + "$ActiveStudio");
        Constructor<?> studioConstructor = studioType.getDeclaredConstructor(
                UUID.class,
                World.class,
                Engine.class,
                JigsawStudioGenerator.class,
                ConcurrentHashMap.class,
                Set.class,
                AtomicLong.class);
        studioConstructor.setAccessible(true);
        Object studio = studioConstructor.newInstance(
                worldId,
                world,
                mock(Engine.class),
                generator,
                populations,
                ConcurrentHashMap.newKeySet(),
                new AtomicLong());
        JigsawStudioService service = JigsawStudioTestServices.withoutMenus();
        Field studiosField = JigsawStudioService.class.getDeclaredField("studios");
        studiosField.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<UUID, Object> studios = (Map<UUID, Object>) studiosField.get(service);
        studios.put(worldId, studio);

        Chunk chunk = mock(Chunk.class);
        when(chunk.getX()).thenReturn(1);
        when(chunk.getZ()).thenReturn(1);
        ChunkLoadEvent event = mock(ChunkLoadEvent.class);
        when(event.getWorld()).thenReturn(world);
        when(event.getChunk()).thenReturn(chunk);

        service.protectionListener.onChunkLoad(event);

        assertTrue(population.needsApplication(chunkKey));
        assertEquals(1, population.readiness().generatedChunks());
        assertEquals(0, population.readiness().hydratedChunks());
    }

    @Test
    public void hydrationFailurePermanentlyBlocksSaveReadiness() {
        JigsawStudioChunkWriter.BayPopulation population = new JigsawStudioChunkWriter.BayPopulation(
                Set.of(27L), "");
        population.markGenerated(27L);
        population.markApplied(27L);
        population.markHydrated(27L);

        assertTrue(population.readiness().ready());
        assertTrue(population.fail("tile NBT was not preserved"));
        assertFalse(population.readiness().ready());
        assertEquals("tile NBT was not preserved", population.readiness().failure());
        assertFalse(population.fail("replacement failure"));
    }

    @Test
    public void chunkIntersectionsCoverNegativeAndPositiveCoordinatesExactlyOnce() {
        JigsawStudioBounds bounds = new JigsawStudioBounds(
                -5,
                64,
                9,
                new JigsawStudioCellDimensions(25, 3, 20));

        List<JigsawStudioCapture.ChunkCaptureArea> areas = JigsawStudioCapture.chunkIntersections(bounds);

        assertEquals(List.of(
                new JigsawStudioCapture.ChunkCaptureArea(-1, 0, 0, 5, 0, 7),
                new JigsawStudioCapture.ChunkCaptureArea(-1, 1, 0, 5, 7, 20),
                new JigsawStudioCapture.ChunkCaptureArea(0, 0, 5, 21, 0, 7),
                new JigsawStudioCapture.ChunkCaptureArea(0, 1, 5, 21, 7, 20),
                new JigsawStudioCapture.ChunkCaptureArea(1, 0, 21, 25, 0, 7),
                new JigsawStudioCapture.ChunkCaptureArea(1, 1, 21, 25, 7, 20)
        ), areas);
        for (int x = 0; x < bounds.dimensions().width(); x++) {
            for (int z = 0; z < bounds.dimensions().depth(); z++) {
                int matches = 0;
                for (JigsawStudioCapture.ChunkCaptureArea area : areas) {
                    if (area.contains(x, z)) {
                        matches++;
                    }
                }
                assertEquals(1, matches);
            }
        }
    }

    @Test
    public void chunkSnapshotsAggregateDeterministicallyAndRequireEveryIntersection() throws IOException {
        JigsawStudioBounds bounds = new JigsawStudioBounds(
                8,
                64,
                0,
                new JigsawStudioCellDimensions(20, 2, 1));
        List<JigsawStudioCapture.ChunkCaptureArea> areas = JigsawStudioCapture.chunkIntersections(bounds);
        NativeBlockState stone = mock(NativeBlockState.class);
        when(stone.key()).thenReturn("minecraft:stone");
        JigsawStudioCapture.ChunkSnapshot first = new JigsawStudioCapture.ChunkSnapshot(
                areas.getFirst(),
                List.of(new JigsawStudioCapture.CapturedBlock(0, 0, 0, stone, null)),
                List.of());
        JigsawStudioCapture.ChunkSnapshot second = new JigsawStudioCapture.ChunkSnapshot(
                areas.getLast(),
                List.of(new JigsawStudioCapture.CapturedBlock(8, 1, 0, stone, null)),
                List.of());

        JigsawStudioCapture.Capture forward = JigsawStudioCapture.aggregateSnapshots(
                bounds, areas, List.of(first, second));
        JigsawStudioCapture.Capture reverse = JigsawStudioCapture.aggregateSnapshots(
                bounds, areas, List.of(second, first));

        assertArrayEquals(forward.objectContent(), reverse.objectContent());
        assertFalse(forward.hasBlockEntities());
        assertTrue(forward.connectors().isEmpty());
        assertThrows(IOException.class,
                () -> JigsawStudioCapture.aggregateSnapshots(bounds, areas, List.of(first)));
    }

    @Test
    public void saveRegistrationIsRequestScoped() {
        JigsawStudioService service = JigsawStudioTestServices.withoutMenus();
        UUID firstRequest = UUID.fromString("44444444-4444-4444-4444-444444444444");
        UUID secondRequest = UUID.fromString("55555555-5555-5555-5555-555555555555");

        assertEquals(JigsawStudioSaveLifecycle.SaveStart.STARTED, service.saveLifecycle.tryBeginSave(firstRequest));
        assertEquals(JigsawStudioSaveLifecycle.SaveStart.IN_PROGRESS, service.saveLifecycle.tryBeginSave(firstRequest));
        assertEquals(JigsawStudioSaveLifecycle.SaveStart.STARTED, service.saveLifecycle.tryBeginSave(secondRequest));

        service.saveLifecycle.finishSave(firstRequest);
        assertEquals(JigsawStudioSaveLifecycle.SaveStart.STARTED, service.saveLifecycle.tryBeginSave(firstRequest));
        service.saveLifecycle.finishSave(firstRequest);
        service.saveLifecycle.finishSave(secondRequest);
    }
}
