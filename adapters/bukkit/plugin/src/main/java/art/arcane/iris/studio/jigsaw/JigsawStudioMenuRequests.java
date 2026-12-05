package art.arcane.iris.studio.jigsaw;

import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.iris.world.task.RegionScheduler;
import art.arcane.volmlib.util.plugin.ComponentMessenger;
import org.bukkit.entity.Player;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Checks that a menu click still belongs to the studio state the menu was drawn from, and closes stale menus. Every
 * menu carries the request id of the state it showed; a click from an older state is refused.
 */
final class JigsawStudioMenuRequests {
    private static final int CLOSE_DELAY_TICKS = 1;

    private final JigsawStudioMenuActions actions;
    private final RegionScheduler scheduler;
    private final Consumer<Player> closeMenu;

    JigsawStudioMenuRequests(JigsawStudioMenuActions actions, Consumer<Player> closeMenu, RegionScheduler scheduler) {
        this.actions = Objects.requireNonNull(actions, "Jigsaw Studio menu actions");
        this.scheduler = Objects.requireNonNull(scheduler, "Jigsaw Studio scheduler");
        this.closeMenu = Objects.requireNonNull(closeMenu, "Jigsaw Studio menu close");
    }

    static void send(Player player, String message) {
        ComponentMessenger.sendSection(player, message);
    }

    Optional<JigsawStudioMenuState> matching(Player player, UUID requestId, boolean closeStale) {
        Optional<JigsawStudioMenuState> current = actions.menuState(player);
        if (current.isPresent() && current.get().requestId().equals(requestId)) {
            return current;
        }
        if (closeStale) {
            stale(player);
        }
        return Optional.empty();
    }

    void stale(Player player) {
        closeAfterAction(player);
        send(player, LegacyChatColor.RED + "This Jigsaw Studio menu is stale. Open the control chest again.");
    }

    void closeAfterAction(Player player) {
        scheduler.runEntity(player, () -> closeMenu.accept(player), CLOSE_DELAY_TICKS);
    }
}
