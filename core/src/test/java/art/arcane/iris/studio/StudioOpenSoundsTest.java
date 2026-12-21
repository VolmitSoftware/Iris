package art.arcane.iris.studio;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.world.task.J;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.concurrent.CompletableFuture;

import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class StudioOpenSoundsTest {
    @Test
    public void quietLoadingNotesStopAtTheRealOutcome() {
        Player player = mock(Player.class);
        VolmitSender sender = mock(VolmitSender.class);
        when(sender.isPlayer()).thenReturn(true);
        when(sender.player()).thenReturn(player);
        when(player.isOnline()).thenReturn(true);
        Location here = new Location(null, 0, 0, 0);
        when(player.getLocation()).thenReturn(here);
        var delayed = new ArrayDeque<Runnable>();
        try (var settings = mockStatic(IrisSettings.class); var tasks = mockStatic(J.class)) {
            var config = new IrisSettings();
            settings.when(IrisSettings::get).thenReturn(config);
            tasks.when(() -> J.runEntity(same(player), any(Runnable.class))).thenAnswer(call -> {
                call.getArgument(1, Runnable.class).run();
                return true;
            });
            tasks.when(() -> J.runEntity(same(player), any(Runnable.class), eq(60)))
                    .thenAnswer(call -> delayed.add(call.getArgument(1, Runnable.class)));

            var opening = new CompletableFuture<Boolean>();
            StudioOpenSounds.follow(sender, opening);
            delayed.remove().run();
            verify(player, times(2)).playSound(eq(here), eq("minecraft:block.amethyst_block.chime"), eq(0.07f), anyFloat());
            verify(player, never()).playSound(eq(here), eq("minecraft:block.note_block.bell"), anyFloat(), anyFloat());
            opening.complete(true);
            delayed.remove().run();
            assertTrue(delayed.isEmpty());
            verify(player).playSound(eq(here), eq("minecraft:block.note_block.bell"), anyFloat(), anyFloat());

            StudioOpenSounds.follow(sender, CompletableFuture.completedFuture(false));
            StudioOpenSounds.follow(sender, CompletableFuture.failedFuture(new IllegalStateException()));
            verify(player, times(2)).playSound(eq(here), eq("minecraft:block.note_block.bass"), anyFloat(), anyFloat());
            verify(player, times(8)).playSound(eq(here), anyString(), anyFloat(), anyFloat());

            clearInvocations(player);
            config.getGeneral().commandSounds = false;
            StudioOpenSounds.follow(sender, CompletableFuture.completedFuture(true));
            verifyNoInteractions(player);
            config.getGeneral().commandSounds = true;
            when(player.isOnline()).thenReturn(false);
            StudioOpenSounds.follow(sender, CompletableFuture.completedFuture(false));
            verify(player, never()).playSound(any(Location.class), anyString(), anyFloat(), anyFloat());
            assertTrue(delayed.isEmpty());
        }
    }
}
