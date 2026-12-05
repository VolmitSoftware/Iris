package art.arcane.iris.studio.jigsaw;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.studio.generation.JigsawStudioGenerator;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.event.world.ChunkLoadEvent;
import org.junit.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class JigsawStudioServiceHydrationTest extends JigsawStudioServiceSupport {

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
        JigsawStudioBayPopulation population =
                new JigsawStudioBayPopulation(Set.of(chunkKey), "");
        ConcurrentHashMap<String, JigsawStudioBayPopulation> populations = new ConcurrentHashMap<>();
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
