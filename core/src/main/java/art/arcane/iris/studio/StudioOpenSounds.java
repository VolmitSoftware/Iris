package art.arcane.iris.studio;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.world.task.J;
import org.bukkit.entity.Player;

import java.util.concurrent.CompletableFuture;

final class StudioOpenSounds {
    private static final int LOADING_INTERVAL_TICKS = 60;

    private StudioOpenSounds() {
    }

    static void follow(VolmitSender sender, CompletableFuture<Boolean> opening) {
        if (!sender.isPlayer() || !enabled()) return;
        Player player = sender.player();
        opening.whenComplete((ready, failure) -> J.runEntity(player, () -> {
            if (!player.isOnline() || !enabled()) return;
            if (failure == null && Boolean.TRUE.equals(ready)) {
                player.playSound(player.getLocation(), "minecraft:block.note_block.chime", 0.35f, 1.0f);
                player.playSound(player.getLocation(), "minecraft:block.note_block.bell", 0.22f, 1.5f);
            } else {
                player.playSound(player.getLocation(), "minecraft:block.note_block.bass", 0.45f, 0.75f);
                player.playSound(player.getLocation(), "minecraft:block.amethyst_cluster.break", 0.25f, 0.6f);
            }
        }));
        if (!opening.isDone()) {
            J.runEntity(player, () -> loading(player, opening, false));
        }
    }

    private static void loading(Player player, CompletableFuture<Boolean> opening, boolean high) {
        if (opening.isDone() || !player.isOnline() || !enabled()) return;
        player.playSound(player.getLocation(), "minecraft:block.amethyst_block.chime", 0.07f, high ? 1.19f : 1f);
        J.runEntity(player, () -> loading(player, opening, !high), LOADING_INTERVAL_TICKS);
    }

    private static boolean enabled() {
        return IrisSettings.get().getGeneral().isCommandSounds();
    }
}
