package art.arcane.iris.studio.jigsaw;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.structure.authoring.StructureWriteResult;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.studio.generation.JigsawStudioGenerator;
import art.arcane.iris.world.task.Scheduler;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class JigsawStudioServiceAutosaveTest extends JigsawStudioServiceSupport {
    @Test
    public void persistentAutosaveFailuresLogOncePerDirtyIdentityAndUseCappedBackoff() {
        UUID requestId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        IOException validationFailure = new IOException("closure rejected an empty piece entry");
        String validationDetail = "Jigsaw Studio save failed: closure rejected an empty piece entry";
        String validationContext = JigsawStudioAutosaveScheduler.autosaveFailureContext(
                requestId,
                "qa/profile_final",
                "workcell/end",
                "qa/profile_final/end",
                validationDetail);
        JigsawStudioAutosaveScheduler.AutosaveFailureState validationState =
                new JigsawStudioAutosaveScheduler.AutosaveFailureState();
        StructureWriteResult writerResult = new StructureWriteResult(
                StructureWriteResult.Status.OWNERSHIP_CONFLICT,
                StructureWriteResult.Action.NONE,
                List.of(StructureWriteResult.Conflict.at(
                        "jigsaw-pieces/qa/profile_final/end.json",
                        StructureWriteResult.ConflictReason.MODIFIED_RESOURCE)),
                List.of(),
                "",
                Optional.empty());
        String writerDetail = JigsawStudioService.writeFailure(writerResult);
        String writerContext = JigsawStudioAutosaveScheduler.autosaveFailureContext(
                requestId,
                "qa/profile_final",
                "workcell/end",
                "qa/profile_final/end",
                writerDetail);
        JigsawStudioAutosaveScheduler.AutosaveFailureState writerState =
                new JigsawStudioAutosaveScheduler.AutosaveFailureState();

        try (MockedStatic<IrisLogging> logging = mockStatic(IrisLogging.class)) {
            JigsawStudioAutosaveScheduler.AutosaveFailureDecision firstValidation =
                    JigsawStudioAutosaveScheduler.recordPersistentAutosaveFailure(
                            validationState,
                            requestId,
                            "qa/profile_final",
                            "workcell/end",
                            "qa/profile_final/end",
                            validationDetail,
                            validationFailure);
            JigsawStudioAutosaveScheduler.AutosaveFailureDecision secondValidation =
                    JigsawStudioAutosaveScheduler.recordPersistentAutosaveFailure(
                            validationState,
                            requestId,
                            "qa/profile_final",
                            "workcell/end",
                            "qa/profile_final/end",
                            validationDetail,
                            validationFailure);
            List<Integer> writerDelays = new ArrayList<>();
            for (int attempt = 0; attempt < 7; attempt++) {
                writerDelays.add(JigsawStudioAutosaveScheduler.recordPersistentAutosaveFailure(
                        writerState,
                        requestId,
                        "qa/profile_final",
                        "workcell/end",
                        "qa/profile_final/end",
                        writerDetail,
                        null).retryTicks());
            }

            assertEquals(40, firstValidation.retryTicks());
            assertTrue(firstValidation.logFailure());
            assertEquals(80, secondValidation.retryTicks());
            assertFalse(secondValidation.logFailure());
            assertEquals(List.of(40, 80, 160, 320, 600, 600, 600), writerDelays);
            logging.verify(
                    () -> IrisLogging.reportError(validationContext, validationFailure),
                    times(1));
            logging.verify(() -> IrisLogging.warn("%s", writerContext), times(1));
        }

        JigsawStudioAutosaveScheduler.AutosaveFailureDecision newIdentity =
                new JigsawStudioAutosaveScheduler.AutosaveFailureState().recordPersistentFailure();
        assertEquals(40, newIdentity.retryTicks());
        assertTrue(newIdentity.logFailure());
    }

    @Test
    public void siblingAutosaveResolvesTheCurrentBayAfterACommittedSaveReloadsLayout()
            throws ReflectiveOperationException {
        UUID requestId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        UUID worldId = UUID.fromString("44444444-4444-4444-4444-444444444444");
        JigsawStudioCellDimensions dimensions = new JigsawStudioCellDimensions(16, 16, 16);
        JigsawStudioVariant endVariant = planarVariant(
                "test/end",
                JigsawPlanarTopology.NORTH_END,
                true,
                true);
        JigsawStudioVariant straightVariant = planarVariant(
                "test/straight",
                JigsawPlanarTopology.NORTH_SOUTH_STRAIGHT,
                true,
                true);
        JigsawStudioVariantCatalog catalog = new JigsawStudioVariantCatalog(
                List.of(endVariant, straightVariant));
        JigsawStudioLayout initialLayout = JigsawStudioLayout.create(
                JigsawStudioMode.PLANAR_JIGSAW,
                dimensions,
                catalog);
        JigsawStudioSession session = new JigsawStudioSession(
                "overworld",
                "qa/profile_final",
                initialLayout);
        JigsawStudioBay initialEnd = initialLayout.get("workcell/end");
        JigsawStudioBay initialStraight = initialLayout.get("workcell/straight");
        JigsawStudioSession.DirtyIdentity endDirty = session.markWorkcellDirty(initialEnd.stableId())
                .identity()
                .orElseThrow();
        JigsawStudioSession.DirtyIdentity straightDirty = session.markWorkcellDirty(initialStraight.stableId())
                .identity()
                .orElseThrow();
        JigsawStudioActivation.Request request = mock(JigsawStudioActivation.Request.class);
        when(request.requestId()).thenReturn(requestId);
        when(request.packKey()).thenReturn("overworld");
        when(request.structureKey()).thenReturn("qa/profile_final");
        IrisData source = mock(IrisData.class);
        @SuppressWarnings("unchecked")
        ResourceLoader<IrisJigsawPiece> pieceLoader = mock(ResourceLoader.class);
        @SuppressWarnings("unchecked")
        ResourceLoader<IrisObject> objectLoader = mock(ResourceLoader.class);
        when(request.source()).thenReturn(source);
        when(source.getJigsawPieceLoader()).thenReturn(pieceLoader);
        when(source.getObjectLoader()).thenReturn(objectLoader);
        when(pieceLoader.load("test/end", false))
                .thenReturn(new IrisJigsawPiece().setObject("test/end"));
        when(pieceLoader.load("test/straight", false))
                .thenReturn(new IrisJigsawPiece().setObject("test/straight"));
        when(objectLoader.load("test/end", false)).thenReturn(new IrisObject(16, 16, 16));
        when(objectLoader.load("test/straight", false)).thenReturn(new IrisObject(16, 16, 16));
        JigsawStudioGenerator generator = mock(JigsawStudioGenerator.class);
        when(generator.getRequest()).thenReturn(request);
        when(generator.getSession()).thenReturn(session);
        when(generator.getLayout()).thenAnswer(invocation -> session.layout());
        World world = mock(World.class);
        when(world.getUID()).thenReturn(worldId);
        ConcurrentHashMap<String, JigsawStudioChunkWriter.BayPopulation> populations = new ConcurrentHashMap<>();
        JigsawStudioChunkWriter.BayPopulation endPopulation =
                new JigsawStudioChunkWriter.BayPopulation(Set.of(0L), "");
        JigsawStudioChunkWriter.BayPopulation straightPopulation =
                new JigsawStudioChunkWriter.BayPopulation(Set.of(0L), "");
        endPopulation.markFullyReady();
        straightPopulation.markFullyReady();
        populations.put(initialEnd.stableId(), endPopulation);
        populations.put(initialStraight.stableId(), straightPopulation);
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
        Method scheduleAutosave = JigsawStudioAutosaveScheduler.class.getDeclaredMethod(
                "scheduleAutosave",
                studioType,
                JigsawStudioBay.class,
                JigsawStudioSession.DirtyIdentity.class,
                int.class);
        scheduleAutosave.setAccessible(true);
        JigsawStudioService service = JigsawStudioTestServices.withoutMenus();
        Field studiosField = JigsawStudioService.class.getDeclaredField("studios");
        studiosField.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<UUID, Object> studios = (Map<UUID, Object>) studiosField.get(service);
        studios.put(worldId, studio);
        List<Runnable> delayedAutosaves = new ArrayList<>();

        try (MockedStatic<Scheduler> scheduling = mockStatic(Scheduler.class);
             MockedStatic<JigsawStudioActivation> activation = mockStatic(JigsawStudioActivation.class)) {
            activation.when(() -> JigsawStudioActivation.getRequest("overworld")).thenReturn(request);
            scheduling.when(() -> Scheduler.runRegion(
                            any(World.class),
                            anyInt(),
                            anyInt(),
                            any(Runnable.class),
                            eq(40)))
                    .thenAnswer(invocation -> {
                        delayedAutosaves.add(invocation.getArgument(3, Runnable.class));
                        return true;
                    });
            scheduling.when(() -> Scheduler.runRegion(
                            any(World.class),
                            anyInt(),
                            anyInt(),
                            any(Runnable.class)))
                    .thenReturn(true);
            scheduleAutosave.invoke(service.autosaveScheduler, studio, initialEnd, endDirty, 40);
            scheduleAutosave.invoke(service.autosaveScheduler, studio, initialStraight, straightDirty, 40);
            assertEquals(2, delayedAutosaves.size());

            JigsawStudioSession.SaveIdentity committedEnd = session.beginSave(initialEnd.stableId())
                    .identity()
                    .orElseThrow();
            assertTrue(session.markWorkcellSaved(committedEnd));
            JigsawStudioLayout replacementLayout = JigsawStudioLayout.create(
                    JigsawStudioMode.PLANAR_JIGSAW,
                    dimensions,
                    catalog);
            assertTrue(session.replaceLayout(replacementLayout));
            JigsawStudioBay currentStraight = JigsawStudioAutosaveScheduler.resolveCurrentAutosaveBay(
                    session,
                    initialStraight.stableId());
            assertNotSame(initialStraight, currentStraight);
            assertSame(replacementLayout.get(initialStraight.stableId()), currentStraight);
            assertTrue(session.isDirtyCurrent(straightDirty));

            delayedAutosaves.get(1).run();

            assertTrue(session.workcellSnapshot(initialStraight.stableId()).saveInProgress());
        }
    }

    @Test
    public void saveNowRetainsAutosaveAcrossNotReadyInProgressAndSchedulerRejection()
            throws ReflectiveOperationException {
        UUID ownerId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID requestId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        UUID worldId = UUID.fromString("44444444-4444-4444-4444-444444444444");
        JigsawStudioCellDimensions dimensions = new JigsawStudioCellDimensions(16, 16, 16);
        JigsawStudioLayout layout = JigsawStudioLayout.create(
                JigsawStudioMode.PLANAR_JIGSAW,
                dimensions,
                new JigsawStudioVariantCatalog(List.of(planarVariant(true, true))));
        JigsawStudioBay bay = layout.get("workcell/end");
        JigsawStudioSession session = new JigsawStudioSession("overworld", "village", layout);
        JigsawStudioSession.DirtyIdentity identity = session.markWorkcellDirty(bay.stableId())
                .identity()
                .orElseThrow();
        JigsawStudioActivation.Request request = mock(JigsawStudioActivation.Request.class);
        when(request.requestId()).thenReturn(requestId);
        when(request.ownerId()).thenReturn(ownerId);
        IrisData source = mock(IrisData.class);
        @SuppressWarnings("unchecked")
        ResourceLoader<IrisJigsawPiece> pieceLoader = mock(ResourceLoader.class);
        @SuppressWarnings("unchecked")
        ResourceLoader<IrisObject> objectLoader = mock(ResourceLoader.class);
        IrisJigsawPiece piece = new IrisJigsawPiece().setObject("test/end");
        IrisObject object = new IrisObject(16, 16, 16);
        when(request.source()).thenReturn(source);
        when(source.getJigsawPieceLoader()).thenReturn(pieceLoader);
        when(source.getObjectLoader()).thenReturn(objectLoader);
        when(pieceLoader.load("test/end", false)).thenReturn(piece);
        when(objectLoader.load("test/end", false)).thenReturn(object);
        JigsawStudioGenerator generator = mock(JigsawStudioGenerator.class);
        when(generator.getRequest()).thenReturn(request);
        when(generator.getSession()).thenReturn(session);
        when(generator.getLayout()).thenReturn(layout);
        when(generator.renderBay(any(JigsawStudioBay.class)))
                .thenReturn(JigsawStudioGenerator.RenderedBay.empty(dimensions));
        World world = mock(World.class);
        when(world.getUID()).thenReturn(worldId);
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(ownerId);
        when(player.getWorld()).thenReturn(world);

        JigsawStudioService service = JigsawStudioTestServices.withoutMenus();
        ConcurrentHashMap<String, JigsawStudioChunkWriter.BayPopulation> populations = new ConcurrentHashMap<>();
        populations.put(
                bay.stableId(),
                new JigsawStudioChunkWriter.BayPopulation(Set.of(0L), "workcell hydration failed"));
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
        Field studiosField = JigsawStudioService.class.getDeclaredField("studios");
        studiosField.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<UUID, Object> studios = (Map<UUID, Object>) studiosField.get(service);
        studios.put(worldId, studio);

        Class<?> keyType = Class.forName(JigsawStudioAutosaveScheduler.class.getName() + "$AutosaveKey");
        Constructor<?> keyConstructor = keyType.getDeclaredConstructor(UUID.class, String.class);
        keyConstructor.setAccessible(true);
        Object key = keyConstructor.newInstance(requestId, bay.stableId());
        Class<?> ticketType = Class.forName(JigsawStudioAutosaveScheduler.class.getName() + "$AutosaveTicket");
        Constructor<?> ticketConstructor = ticketType.getDeclaredConstructor(
                keyType,
                studioType,
                JigsawStudioSession.DirtyIdentity.class,
                AtomicBoolean.class,
                AtomicBoolean.class);
        ticketConstructor.setAccessible(true);
        Object ticket = ticketConstructor.newInstance(
                key,
                studio,
                identity,
                new AtomicBoolean(false),
                new AtomicBoolean(false));
        Field autosavesField = JigsawStudioAutosaveScheduler.class.getDeclaredField("autosaves");
        autosavesField.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<Object, Object> autosaves = (Map<Object, Object>) autosavesField.get(service.autosaveScheduler);
        autosaves.put(key, ticket);
        Method failureStateAccessor = ticketType.getDeclaredMethod("failureState");
        failureStateAccessor.setAccessible(true);
        JigsawStudioAutosaveScheduler.AutosaveFailureState failureState =
                (JigsawStudioAutosaveScheduler.AutosaveFailureState) failureStateAccessor.invoke(ticket);
        assertEquals(40, failureState.recordPersistentFailure().retryTicks());

        try (MockedStatic<Scheduler> scheduling = mockStatic(Scheduler.class)) {
            scheduling.when(() -> Scheduler.isOwnedByCurrentRegion(player)).thenReturn(true);
            scheduling.when(() -> Scheduler.runRegion(
                    any(World.class), anyInt(), anyInt(), any(Runnable.class), anyInt()))
                    .thenReturn(false);

            assertFalse(service.flushAutosave(player, bay.stableId()));
            assertEquals(1, autosaves.size());
            assertTrue(session.isDirtyCurrent(identity));

            populations.put(
                    bay.stableId(),
                    new JigsawStudioChunkWriter.BayPopulation(Set.of(0L), ""));
            assertFalse(service.flushAutosave(player, bay.stableId()));
            assertEquals(1, autosaves.size());
            assertTrue(session.isDirtyCurrent(identity));

            JigsawStudioChunkWriter.BayPopulation ready =
                    new JigsawStudioChunkWriter.BayPopulation(Set.of(0L), "");
            ready.markFullyReady();
            populations.put(bay.stableId(), ready);
            JigsawStudioSession.SaveIdentity inProgress = session.beginSave(bay.stableId())
                    .identity()
                    .orElseThrow();
            assertFalse(service.flushAutosave(player, bay.stableId()));
            assertEquals(1, autosaves.size());
            assertTrue(session.abortSave(inProgress));
            scheduling.verify(() -> Scheduler.s(any(Runnable.class), eq(5)), times(3));
            Object retainedTicket = autosaves.values().iterator().next();
            assertSame(failureState, failureStateAccessor.invoke(retainedTicket));
            assertEquals(80, failureState.recordPersistentFailure().retryTicks());
        }
    }
}
