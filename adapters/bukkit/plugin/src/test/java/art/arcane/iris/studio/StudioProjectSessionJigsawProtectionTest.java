package art.arcane.iris.studio;

import art.arcane.iris.studio.jigsaw.JigsawStudioService;
import art.arcane.iris.studio.jigsaw.JigsawStudioTestServices;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.studio.workspace.IrisProject;
import art.arcane.iris.studio.workspace.StudioProjectWorlds;
import art.arcane.iris.studio.object.StudioOpenCoordinator;
import art.arcane.iris.studio.jigsaw.JigsawStudioActivation;
import art.arcane.iris.studio.jigsaw.JigsawStudioCellDimensions;
import art.arcane.iris.studio.jigsaw.JigsawStudioCompatibilityTarget;
import art.arcane.iris.studio.jigsaw.JigsawStudioLayout;
import art.arcane.iris.studio.jigsaw.JigsawStudioMode;
import art.arcane.iris.studio.jigsaw.JigsawStudioVariantCatalog;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.platform.bukkit.plugin.VolmitPlugin;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class StudioProjectSessionJigsawProtectionTest {
    private static final UUID OWNER = UUID.fromString("33333333-3333-3333-3333-333333333333");

    private JigsawStudioService jigsawService;
    private MockedStatic<BukkitPlatform> bukkitPlatform;

    @Before
    public void enableJigsawService() {
        VolmitPlugin plugin = mock(VolmitPlugin.class);
        bukkitPlatform = mockStatic(BukkitPlatform.class);
        bukkitPlatform.when(BukkitPlatform::volmitPlugin).thenReturn(plugin);
        jigsawService = JigsawStudioTestServices.withoutMenus();
        jigsawService.onEnable();
    }

    @After
    public void clearLifecycle() {
        jigsawService.onDisable();
        JigsawStudioActivation.finishOpen(OWNER);
        JigsawStudioActivation.deactivate("overworld");
        bukkitPlatform.close();
    }

    @Test
    public void directStudioCloseRequiresJigsawCloseAuthorization() {
        JigsawStudioActivation.Request request = activateOwnedStudio();
        IrisProject project = mock(IrisProject.class);
        when(project.getName()).thenReturn("overworld");
        StudioProjectSession session = new StudioProjectSession(File::new);
        session.adopt(project);

        try (MockedStatic<StudioProjectWorlds> projectWorlds = mockStatic(StudioProjectWorlds.class)) {
            CompletionException blocked = assertThrows(CompletionException.class, () -> session.close().join());

            assertTrue(blocked.getCause().getMessage().contains("owner-controlled"));
            projectWorlds.verify(() -> StudioProjectWorlds.close(project), never());

            assertEquals(
                    JigsawStudioService.CloseStart.STARTED,
                    jigsawService.tryBeginClose(request.requestId(), OWNER, false));
            StudioOpenCoordinator.StudioCloseResult closeResult = successfulClose();
            projectWorlds.when(() -> StudioProjectWorlds.close(project))
                    .thenReturn(CompletableFuture.completedFuture(closeResult));

            assertEquals(closeResult, session.close().join());
            assertNull(session.activeProject());
            projectWorlds.verify(() -> StudioProjectWorlds.close(project));
        }
    }

    @Test
    public void ordinaryStudioCloseBehaviorIsUnchanged() {
        IrisProject project = mock(IrisProject.class);
        when(project.getName()).thenReturn("ordinary");
        StudioOpenCoordinator.StudioCloseResult closeResult = successfulClose();
        StudioProjectSession session = new StudioProjectSession(File::new);
        session.adopt(project);

        try (MockedStatic<StudioProjectWorlds> projectWorlds = mockStatic(StudioProjectWorlds.class)) {
            projectWorlds.when(() -> StudioProjectWorlds.close(project))
                    .thenReturn(CompletableFuture.completedFuture(closeResult));

            assertEquals(closeResult, session.close().join());
            assertNull(session.activeProject());
            projectWorlds.verify(() -> StudioProjectWorlds.close(project));
        }
    }

    @Test
    public void ownerCanReplaceJigsawStudioThroughOrdinaryStudioOpen() {
        activateOwnedStudio();
        IrisProject project = mock(IrisProject.class);
        when(project.getName()).thenReturn("overworld");
        StudioOpenCoordinator.StudioCloseResult closeResult = successfulClose();
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(OWNER);
        VolmitSender sender = mock(VolmitSender.class);
        when(sender.isPlayer()).thenReturn(true);
        when(sender.player()).thenReturn(player);
        StudioProjectSession session = new StudioProjectSession(File::new);
        session.adopt(project);

        try (MockedStatic<StudioProjectWorlds> projectWorlds = mockStatic(StudioProjectWorlds.class)) {
            projectWorlds.when(() -> StudioProjectWorlds.close(project))
                    .thenReturn(CompletableFuture.completedFuture(closeResult));

            assertEquals(closeResult, session.closeForReplacement(sender).join());
            assertNull(session.activeProject());
            projectWorlds.verify(() -> StudioProjectWorlds.close(project));
        }
    }

    private static JigsawStudioActivation.Request activateOwnedStudio() {
        assertTrue(JigsawStudioActivation.tryBeginOpen(OWNER));
        JigsawStudioCellDimensions dimensions = new JigsawStudioCellDimensions(16, 16, 16);
        JigsawStudioActivation.Request request = JigsawStudioActivation.activate(
                "overworld",
                "stronghold",
                JigsawStudioMode.SPATIAL_JIGSAW,
                JigsawStudioCompatibilityTarget.IRIS_EXTENDED,
                dimensions,
                mock(IrisData.class),
        JigsawStudioLayout.create(
                JigsawStudioMode.SPATIAL_JIGSAW,
                dimensions,
                JigsawStudioVariantCatalog.empty()),
                OWNER);
        JigsawStudioActivation.finishOpen(OWNER);
        return request;
    }

    private static StudioOpenCoordinator.StudioCloseResult successfulClose() {
        return new StudioOpenCoordinator.StudioCloseResult(null, true, true, false, null);
    }
}
