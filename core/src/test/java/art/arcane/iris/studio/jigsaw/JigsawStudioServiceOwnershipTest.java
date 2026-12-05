package art.arcane.iris.studio.jigsaw;

import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.platform.bukkit.plugin.VolmitPlugin;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.studio.generation.JigsawStudioGenerator;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class JigsawStudioServiceOwnershipTest extends JigsawStudioServiceSupport {
    @Test
    public void shutdownQuiesceIsIdempotentAndResetsOnEnable() throws Exception {
        JigsawStudioService service = JigsawStudioTestServices.withoutMenus();
        VolmitPlugin plugin = mock(VolmitPlugin.class);
        Field disableStartedField = JigsawStudioService.class.getDeclaredField("disableStarted");
        Field enabledField = JigsawStudioService.class.getDeclaredField("enabled");
        disableStartedField.setAccessible(true);
        enabledField.setAccessible(true);
        AtomicBoolean disableStarted = (AtomicBoolean) disableStartedField.get(service);

        try (MockedStatic<BukkitPlatform> platform = mockStatic(BukkitPlatform.class)) {
            platform.when(BukkitPlatform::volmitPlugin).thenReturn(plugin);

            service.onEnable();
            assertFalse(disableStarted.get());
            assertTrue(enabledField.getBoolean(service));

            service.quiesceForServerShutdown();
            service.quiesceForServerShutdown();
            assertTrue(disableStarted.get());
            assertFalse(enabledField.getBoolean(service));

            service.onEnable();
            assertFalse(disableStarted.get());
            assertTrue(enabledField.getBoolean(service));
            service.onDisable();
        }
    }

    @Test
    public void successfulStudioSavePlaysOneOwnerLocalBell() {
        Player player = mock(Player.class);
        Location location = mock(Location.class);
        when(player.getLocation()).thenReturn(location);

        try (MockedStatic<Scheduler> scheduling = mockStatic(Scheduler.class)) {
            scheduling.when(() -> Scheduler.runEntity(same(player), any(Runnable.class))).thenAnswer(invocation -> {
                invocation.getArgument(1, Runnable.class).run();
                return true;
            });

            JigsawStudioService.playSaveSound(player);

            verify(player).playSound(location, "minecraft:block.note_block.bell", 0.65F, 1.65F);
        }
    }

    @Test
    public void hiddenConnectorResetRestoresOnlyItsSavedOrdinaryBlock() throws Exception {
        World world = mock(World.class);
        Block target = mock(Block.class);
        BlockData blockData = mock(BlockData.class);
        NativeBlockState state = mock(NativeBlockState.class);
        JigsawStudioCellDimensions dimensions = new JigsawStudioCellDimensions(15, 15, 15);
        JigsawStudioBay workcell = new JigsawStudioBay(
                "spatial",
                JigsawStudioBayKind.SPATIAL_WORKCELL,
                Optional.empty(),
                "",
                new JigsawStudioBounds(10, 20, 30, dimensions));
        IrisJigsawConnector connector = connectorAt(1, 2, 3)
                .setFinalState("minecraft:stone");
        JigsawStudioGenerator.RenderedConnector renderedConnector =
                new JigsawStudioGenerator.RenderedConnector(
                        1,
                        2,
                        3,
                        connector,
                        "north_up");
        JigsawStudioGenerator.RenderedBlock renderedBlock =
                new JigsawStudioGenerator.RenderedBlock(1, 2, 3, state, null);

        when(world.getBlockAt(11, 22, 33)).thenReturn(target);
        when(state.isCustom()).thenReturn(false);
        when(state.nativeHandle()).thenReturn(blockData);

        JigsawStudioCapture.LocalPosition position = new JigsawStudioCapture.LocalPosition(1, 2, 3);
        JigsawStudioChunkWriter.restoreChunkPositions(
                world,
                workcell,
                Set.of(position),
                Map.of(position, renderedConnector),
                Map.of(position, renderedBlock),
                false);

        verify(world).getBlockAt(11, 22, 33);
        verify(target).setBlockData(blockData, false);
    }

    @Test
    public void liveRelayoutDetectsMovedBoundsAndIncludesCageChunks() {
        JigsawStudioCellDimensions originalDimensions = new JigsawStudioCellDimensions(16, 8, 16);
        JigsawStudioLayout original = JigsawStudioLayout.create(
                JigsawStudioMode.PLANAR_JIGSAW,
                originalDimensions,
                JigsawStudioVariantCatalog.empty());
        List<JigsawStudioWorkcellSpec> expandedSpecs = new ArrayList<>();
        for (JigsawPlanarArchetype archetype : JigsawPlanarArchetype.values()) {
            expandedSpecs.add(new JigsawStudioWorkcellSpec(
                    archetype,
                    "",
                    archetype == JigsawPlanarArchetype.BLANK
                            ? new JigsawStudioCellDimensions(33, 12, 17)
                            : originalDimensions,
                    true));
        }
        JigsawStudioLayout expanded = JigsawStudioLayout.createPlanar(
                originalDimensions,
                expandedSpecs,
                JigsawStudioVariantCatalog.empty());

        assertFalse(JigsawStudioGraphMutations.layoutGeometryChanged(original, original));
        assertTrue(JigsawStudioGraphMutations.layoutGeometryChanged(original, expanded));
        Set<Long> chunks = JigsawStudioGraphMutations.relayoutChunks(original, expanded);
        assertTrue(chunks.contains(0L));
        assertTrue(chunks.contains(((long) 4 << 32)));
    }

    @Test
    public void mappedGraphOwnershipControlsNewVariantsEvenWhenTheCatalogIsEmpty() {
        JigsawStudioCellDimensions dimensions = new JigsawStudioCellDimensions(16, 16, 16);
        JigsawStudioLayout editable = JigsawStudioLayout.create(
                JigsawStudioMode.PLANAR_JIGSAW,
                dimensions,
                new JigsawStudioVariantCatalog(List.of(), true));
        JigsawStudioLayout managed = JigsawStudioLayout.create(
                JigsawStudioMode.PLANAR_JIGSAW,
                dimensions,
                new JigsawStudioVariantCatalog(List.of(), false));

        assertTrue(JigsawStudioProtection.canCreateVariants(editable));
        assertFalse(JigsawStudioProtection.canCreateVariants(managed));
    }

    @Test
    public void guiVariantCreationRequiresAnActiveOwnedAssignedSource() {
        JigsawStudioVariant assigned = new JigsawStudioVariant(
                "test/end",
                "test/end",
                "",
                Optional.of(new JigsawStudioCellDimensions(16, 16, 16)),
                JigsawStudioMode.PLANAR_JIGSAW,
                Optional.of(JigsawPlanarTopology.NORTH_END),
                true,
                true,
                List.of("variant-1"),
                new JigsawStudioPieceRules(0, 30, 0, 0, true),
                List.of(
                        new JigsawStudioPoolMembership("test/pieces", 0, 4, 0.35D),
                        new JigsawStudioPoolMembership("test/caps", 0, 7, 0.8D)));

        assertEquals("", JigsawStudioProtection.variantCreationSourceFailure(assigned, false));
        assertEquals("", JigsawStudioProtection.variantCreationSourceFailure(assigned, true));
        assertTrue(JigsawStudioProtection.variantCreationSourceFailure(null, false)
                .contains("piece create <poolKey> <pieceKey>"));
        assertTrue(JigsawStudioProtection.variantCreationSourceFailure(planarVariant(true, true), false)
                .contains("no owned pool membership"));
        assertTrue(JigsawStudioProtection.variantCreationSourceFailure(planarVariant(true, false), true)
                .contains("read-only variant"));
    }

    @Test
    public void vanillaPortableRotationCannotBeDisabledFromTheControlMenu() {
        JigsawStudioVariant rotatable = planarVariant(true, true);
        JigsawStudioVariant fixed = planarVariant(false, true);
        JigsawStudioVariant readOnly = planarVariant(true, false);

        assertFalse(JigsawStudioProtection.canToggleVariantRotation(
                JigsawStudioCompatibilityTarget.VANILLA_PORTABLE, rotatable));
        assertTrue(JigsawStudioProtection.canToggleVariantRotation(
                JigsawStudioCompatibilityTarget.VANILLA_PORTABLE, fixed));
        assertTrue(JigsawStudioProtection.canToggleVariantRotation(
                JigsawStudioCompatibilityTarget.IRIS_EXTENDED, rotatable));
        assertFalse(JigsawStudioProtection.canToggleVariantRotation(
                JigsawStudioCompatibilityTarget.IRIS_EXTENDED, readOnly));
    }
}
