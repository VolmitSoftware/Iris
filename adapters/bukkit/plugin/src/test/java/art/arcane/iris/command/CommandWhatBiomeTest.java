package art.arcane.iris.command;

import art.arcane.iris.localization.BukkitCommandMessagesExtended;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.RuntimeUiMessages;
import art.arcane.iris.testsupport.FakeScheduler;
import art.arcane.iris.testsupport.IrisWorldGenerators;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.world.GeneratedWorlds;
import art.arcane.volmlib.util.localization.MessageArgument;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.Test;
import org.mockito.MockedStatic;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class CommandWhatBiomeTest {
    @Test
    public void scheduledBiomeDescriptionUsesThePlayersWorldAfterCommandContextClears() {
        VolmitSender sender = mock(VolmitSender.class);
        Player player = mock(Player.class);
        World world = mock(World.class);
        Engine engine = mock(Engine.class);
        PlatformChunkGenerator generator = IrisWorldGenerators.generatorOf(world);
        IrisBiome biome = mock(IrisBiome.class);
        FakeScheduler scheduler = new FakeScheduler().holdTasks();
        when(sender.player()).thenReturn(player);
        when(sender.isPlayer()).thenReturn(true);
        when(player.getWorld()).thenReturn(world);
        when(player.getLocation()).thenReturn(new Location(world, 19, 70, -3));
        when(world.getMinHeight()).thenReturn(-64);
        when(generator.getEngine()).thenReturn(engine);
        when(engine.getBiome(19, 134, -3)).thenReturn(biome);
        when(biome.getLoadKey()).thenReturn("retained-flat");
        try (MockedStatic<IrisLanguage> language = mockStatic(IrisLanguage.class)) {
            language.when(() -> IrisLanguage.plain(RuntimeUiMessages.STATUS_UNREGISTERED)).thenReturn("unregistered");
            language.when(() -> IrisLanguage.text(eq(BukkitCommandMessagesExtended.COMMAND_WHAT_IBIOME),
                    any(MessageArgument.class), any(MessageArgument.class))).thenReturn("Iris biome: retained-flat");
            DirectorContext.touch(sender);
            try {
                new CommandWhat(scheduler, new GeneratedWorlds(() -> null), () -> null).biome();
            } finally {
                DirectorContext.remove();
            }
            assertNull(DirectorContext.get());
            assertEquals(1, scheduler.queued().size());
            verifyNoInteractions(engine);

            scheduler.runQueued();

            verify(engine).getBiome(19, 134, -3);
            verify(sender).sendMessage("Iris biome: retained-flat");
            verify(world, never()).getBlockAt(anyInt(), anyInt(), anyInt());
        }
    }
}
