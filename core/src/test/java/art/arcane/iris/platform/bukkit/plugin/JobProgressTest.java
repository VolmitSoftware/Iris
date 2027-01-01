package art.arcane.iris.platform.bukkit.plugin;

import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.world.task.J;
import art.arcane.volmlib.util.hud.HudBossBarLane;
import org.bukkit.entity.Player;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayDeque;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class JobProgressTest {
    @Test
    public void aLateProgressTickCannotRestoreAFinishedFailedOrCancelledBar() {
        for (int outcome = 0; outcome < 3; outcome++) {
            var player = mock(Player.class);
            when(player.isOnline()).thenReturn(true);
            var sender = mock(VolmitSender.class);
            when(sender.isPlayer()).thenReturn(true);
            when(sender.player()).thenReturn(player);
            var lanes = mock(HudBossBarLane.class);
            var future = new CompletableFuture<Void>();
            var tick = new AtomicReference<Runnable>();
            var queue = new ArrayDeque<Runnable>();
            try (var tasks = mockStatic(J.class); var platform = mockStatic(BukkitPlatform.class)) {
                platform.when(BukkitPlatform::hudLanes).thenReturn(lanes);
                tasks.when(() -> J.afut(any(Runnable.class))).thenReturn(future);
                tasks.when(() -> J.ar(any(Runnable.class), anyInt())).thenAnswer(call -> {
                    tick.set(call.getArgument(0));
                    return 42;
                });
                tasks.when(() -> J.runEntity(eq(player), any(Runnable.class))).thenAnswer(call -> {
                    queue.add(call.getArgument(1));
                    return true;
                });
                doCallRealMethod().when(sender).runWithProgress(anyBoolean(), any(), any(), any());
                sender.runWithProgress(true, () -> "Search", () -> 0.5, () -> {});
                tick.get().run();
                queue.remove().run();
                tick.get().run();
                if (outcome == 0) future.complete(null);
                else if (outcome == 1) future.completeExceptionally(new IllegalStateException());
                else future.cancel(false);
                while (!queue.isEmpty()) queue.removeLast().run();
                var lane = ArgumentCaptor.forClass(String.class);
                platform.verify(() -> BukkitPlatform.showProgressLane(eq(player), lane.capture(), anyString(), anyDouble(), anyLong()), times(1));
                verify(lanes).hide(player, lane.getValue());
                tasks.verify(() -> J.car(42));
            }
        }
    }
}
