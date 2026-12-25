package art.arcane.iris.modded.command;

import art.arcane.iris.world.pregen.PregenBossBarContent;
import art.arcane.iris.world.pregen.PregeneratorJob;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandText;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandSource;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandBossBar;

import java.util.UUID;

public final class ModdedPregenBossBar {
    private static final UUID BAR_ID = UUID.fromString("14150000-1e15-4a2b-9c3d-1115e9a1cafe");
    private static final int UPDATE_INTERVAL_TICKS = 10;

    private static volatile NativeCommandBossBar bar;
    private static int sinceUpdate;

    private ModdedPregenBossBar() {
    }

    public static synchronized void begin(NativeCommandSource source) {
        clear();
        UUID player = source.playerId();
        if (player == null || !PregenBossBarContent.isNeededBy(player)) {
            return;
        }
        bar = new NativeCommandBossBar(source, new NativeCommandBossBar.Options(
                BAR_ID, NativeCommandText.literal(PregenBossBarContent.starting().text())));
        sinceUpdate = UPDATE_INTERVAL_TICKS;
    }

    public static void tick() {
        NativeCommandBossBar active = bar;
        if (active == null) {
            return;
        }
        PregeneratorJob.PregenProgress progress = PregeneratorJob.progressSnapshot();
        if (progress == null) {
            clear();
            return;
        }
        if (++sinceUpdate < UPDATE_INTERVAL_TICKS) {
            return;
        }
        sinceUpdate = 0;
        PregenBossBarContent content = PregenBossBarContent.of(progress);
        active.update(ModdedCommandFeedback.text(content.text(), ModdedCommandFeedback.DARK_GREEN),
                (float) content.fraction(), content.paused());
    }

    public static synchronized void clear() {
        NativeCommandBossBar existing = bar;
        if (existing != null) {
            existing.close();
        }
        bar = null;
        sinceUpdate = 0;
    }
}
