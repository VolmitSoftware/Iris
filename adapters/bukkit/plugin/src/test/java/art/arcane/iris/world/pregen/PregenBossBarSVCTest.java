package art.arcane.iris.world.pregen;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.world.task.J;
import art.arcane.volmlib.util.hud.HudBossBarLane;
import org.bukkit.Bukkit;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public class PregenBossBarSVCTest {
    private static final UUID PLAYER = UUID.fromString("7f000000-0000-4000-8000-000000000002");
    private final PregenBossBarSVC service = new PregenBossBarSVC();
    private final Player player = mock(Player.class);
    private final HudBossBarLane lanes = mock(HudBossBarLane.class);
    private final List<Shown> shown = new ArrayList<>();
    private final Deque<Runnable> entityTasks = new ArrayDeque<>();
    private IrisSettings previousSettings;
    private MockedStatic<J> scheduler;
    private MockedStatic<Bukkit> bukkit;
    private MockedStatic<BukkitPlatform> platform;
    private MockedStatic<PregeneratorJob> jobs;
    private PregeneratorJob.PregenProgress progress = progress(25D, false);
    private boolean online = true;
    private Shown visible;
    private Runnable timer;

    @Before
    public void openPlatform() {
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
        when(player.getUniqueId()).thenReturn(PLAYER);
        doAnswer(call -> {
            visible = new Shown(call.getArgument(2), call.getArgument(3), call.getArgument(4));
            shown.add(visible);
            return null;
        }).when(lanes).show(any(Player.class), anyString(), anyString(), anyDouble(), any(BarColor.class),
                any(BarStyle.class), anyLong());
        doAnswer(call -> visible = null).when(lanes).hide(any(Player.class), anyString());
        doAnswer(call -> visible = null).when(lanes).retire(any(UUID.class), anyString());
        scheduler = mockStatic(J.class);
        scheduler.when(() -> J.sr(any(Runnable.class), anyInt())).thenAnswer(call -> {
            timer = call.getArgument(0);
            return 7;
        });
        scheduler.when(() -> J.csr(7)).thenAnswer(call -> timer = null);
        scheduler.when(() -> J.runEntity(any(Entity.class), any(Runnable.class)))
                .thenAnswer(call -> entityTasks.add(call.getArgument(1)));
        bukkit = mockStatic(Bukkit.class);
        bukkit.when(() -> Bukkit.getPlayer(PLAYER)).thenAnswer(call -> online ? player : null);
        platform = mockStatic(BukkitPlatform.class);
        platform.when(BukkitPlatform::hudLanes).thenReturn(lanes);
        jobs = mockStatic(PregeneratorJob.class);
        jobs.when(PregeneratorJob::progressSnapshot).thenAnswer(call -> progress);
    }

    @After
    public void closePlatform() {
        jobs.close();
        platform.close();
        bukkit.close();
        scheduler.close();
        IrisSettings.settings = previousSettings;
    }

    @Test
    public void barStartsAtOnceAndFollowsTheJob() {
        begin();
        assertTrue(visible.title().endsWith("Iris Pregen starting..."));
        tick();
        assertTrue(visible.title().contains("25/100 25.0%"));
        assertEquals(0.25D, visible.progress(), 0D);
        assertEquals(BarColor.GREEN, visible.color());
        progress = progress(50D, true);
        tick();
        assertTrue(visible.title().contains("PAUSED"));
        assertEquals(BarColor.YELLOW, visible.color());
    }

    @Test
    public void barAndTimerEndWithTheJob() {
        begin();
        tick();
        progress = null;
        tick();
        assertNull(visible);
        assertNull(timer);
    }

    @Test
    public void disablingThePluginRemovesTheBar() {
        begin();
        service.onDisable();
        runEntityTasks();
        assertNull(visible);
        assertNull(timer);
    }

    @Test
    public void updateQueuedBeforeTheEndDoesNotBringTheBarBack() {
        begin();
        timer.run();
        service.clear();
        entityTasks.addLast(entityTasks.removeFirst());
        runEntityTasks();
        assertNull(visible);
    }

    @Test
    public void aPlayerWhoLeftAndReturnedSeesTheBarAgain() {
        begin();
        online = false;
        int before = shown.size();
        tick();
        assertEquals(before, shown.size());
        online = true;
        tick();
        assertEquals(before + 1, shown.size());
    }

    @Test
    public void aJobEndingWhileThePlayerIsAwayForgetsTheBar() {
        begin();
        online = false;
        progress = null;
        tick();
        assertNull(visible);
        assertNull(timer);
    }

    @Test
    public void theProgressBarSettingTurnsItOff() {
        IrisSettings.settings.getGeneral().setProgressBossBar(false);
        begin();
        assertTrue(shown.isEmpty());
        assertNull(timer);
    }

    private void begin() {
        service.begin(player);
        runEntityTasks();
    }

    private void tick() {
        timer.run();
        runEntityTasks();
    }

    private void runEntityTasks() {
        while (!entityTasks.isEmpty()) {
            entityTasks.removeFirst().run();
        }
    }

    private static PregeneratorJob.PregenProgress progress(double percent, boolean paused) {
        return new PregeneratorJob.PregenProgress(percent, 25L, 100L, 12D, 0D, 0D, 0D, 75L, 0L, 0L, 0L,
                "Async", paused, 0L, "world", "minecraft:overworld");
    }

    private record Shown(String title, double progress, BarColor color) {
    }
}
