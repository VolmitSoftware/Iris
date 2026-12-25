package art.arcane.iris.world.pregen;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.localization.C;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.platform.bukkit.plugin.IrisService;
import art.arcane.iris.world.task.J;
import org.bukkit.Bukkit;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.entity.Player;

import java.util.UUID;

/** Shows the running pregeneration in a boss bar to the player who started it. */
public class PregenBossBarSVC implements IrisService {
    private static final String LANE = "iris:pregeneration";
    private static final int UPDATE_TICKS = 10;
    private static final long STALE_MILLIS = 4_000L;

    private volatile Viewing viewing;

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
        clear();
    }

    public synchronized void begin(Player player) {
        clear();
        UUID viewer = player.getUniqueId();
        if (!PregenBossBarContent.isNeededBy(viewer)) {
            return;
        }
        Viewing started = new Viewing(viewer);
        viewing = started;
        show(started, player, PregenBossBarContent.starting());
        started.task = J.sr(() -> update(started), UPDATE_TICKS);
    }

    public synchronized void clear() {
        Viewing ended = viewing;
        if (ended == null) {
            return;
        }
        viewing = null;
        J.csr(ended.task);
        Player player = Bukkit.getPlayer(ended.player);
        if (player == null) {
            BukkitPlatform.hudLanes().retire(ended.player, LANE);
        } else {
            J.runEntity(player, () -> BukkitPlatform.hudLanes().hide(player, LANE));
        }
    }

    private synchronized void update(Viewing current) {
        if (current != viewing) {
            return;
        }
        PregeneratorJob.PregenProgress progress = PregeneratorJob.progressSnapshot();
        if (progress == null) {
            clear();
            return;
        }
        Player player = Bukkit.getPlayer(current.player);
        if (player != null) {
            show(current, player, PregenBossBarContent.of(progress));
        }
    }

    private void show(Viewing current, Player player, PregenBossBarContent content) {
        if (!IrisSettings.get().getGeneral().isProgressBossBar()) {
            return;
        }
        J.runEntity(player, () -> {
            // On Folia an update can still be queued when the bar is cleared.
            if (current != viewing) {
                return;
            }
            BukkitPlatform.hudLanes().show(player, LANE, C.DARK_GREEN + content.text(), content.fraction(),
                    content.paused() ? BarColor.YELLOW : BarColor.GREEN, BarStyle.SOLID, STALE_MILLIS);
        });
    }

    private static final class Viewing {
        private final UUID player;
        private int task = -1;

        private Viewing(UUID player) {
            this.player = player;
        }
    }
}
