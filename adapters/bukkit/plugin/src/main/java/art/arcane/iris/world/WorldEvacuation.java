/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package art.arcane.iris.world;

import art.arcane.iris.localization.BukkitRuntimeMessages;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.spi.FutureCompletion;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.task.RegionScheduler;
import art.arcane.volmlib.util.bukkit.WorldIdentity;
import art.arcane.volmlib.util.localization.MessageArgument;
import io.papermc.lib.PaperLib;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Moves every player out of a world, to the spawn of another loaded world, before the world goes away. */
public final class WorldEvacuation {
    private final RegionScheduler scheduler;
    private final ServerShutdownState serverShutdown;

    public WorldEvacuation(RegionScheduler scheduler, ServerShutdownState serverShutdown) {
        this.scheduler = scheduler;
        this.serverShutdown = serverShutdown;
    }

    /** Starts the evacuation; false when it already failed, true when it succeeded or is still running. */
    public boolean evacuate(World world) {
        return beginEvacuation(evacuateAsync(world));
    }

    public boolean evacuate(World world, String message) {
        return beginEvacuation(evacuateAsync(world, message));
    }

    public CompletableFuture<Boolean> evacuateAsync(World world) {
        return evacuateAsync(world, null, false);
    }

    public CompletableFuture<Boolean> evacuateAsync(World world, String message) {
        return evacuateAsync(world, message, true);
    }

    static CompletableFuture<Boolean> settleEvacuations(List<CompletableFuture<Boolean>> evacuations) {
        List<CompletableFuture<Boolean>> pending = List.copyOf(evacuations);
        if (pending.isEmpty()) {
            return CompletableFuture.completedFuture(true);
        }

        return CompletableFuture.allOf(pending.toArray(CompletableFuture[]::new))
                .handle((ignored, throwable) -> {
                    if (throwable != null) {
                        return false;
                    }
                    for (CompletableFuture<Boolean> evacuation : pending) {
                        if (!Boolean.TRUE.equals(evacuation.getNow(false))) {
                            return false;
                        }
                    }
                    return true;
                });
    }

    private CompletableFuture<Boolean> evacuateAsync(World world, String message, boolean customMessage) {
        if (world == null || serverShutdown.isStopping()) {
            return CompletableFuture.completedFuture(false);
        }

        ArrayList<Player> players = new ArrayList<>(world.getPlayers());
        if (players.isEmpty()) {
            return CompletableFuture.completedFuture(true);
        }

        World targetWorld = otherLoadedWorld(world);
        if (targetWorld == null) {
            return CompletableFuture.completedFuture(false);
        }

        Location target = targetWorld.getSpawnLocation();
        ArrayList<CompletableFuture<Boolean>> evacuations = new ArrayList<>(players.size());
        for (Player player : players) {
            evacuations.add(evacuatePlayer(player, target, message, customMessage));
        }
        return settleEvacuations(evacuations);
    }

    private static World otherLoadedWorld(World world) {
        for (World candidate : Bukkit.getWorlds()) {
            if (!WorldIdentity.key(candidate).equals(WorldIdentity.key(world))) {
                return candidate;
            }
        }
        return null;
    }

    private CompletableFuture<Boolean> evacuatePlayer(Player player, Location target, String message,
                                                      boolean customMessage) {
        CompletableFuture<Boolean> evacuation = new CompletableFuture<>();
        Runnable teleportTask = () -> FutureCompletion.handOff(evacuation, () -> {
            tellEvacuated(player, message, customMessage);
            teleportAsyncSafely(player, target).whenComplete((teleported, throwable) -> {
                if (throwable == null) {
                    evacuation.complete(Boolean.TRUE.equals(teleported));
                } else {
                    evacuation.completeExceptionally(throwable);
                }
            });
        });
        FutureCompletion.handOff(evacuation, () -> {
            if (!scheduler.runEntity(player, teleportTask, 0, () -> evacuation.complete(false))) {
                evacuation.complete(false);
            }
        });
        return evacuation;
    }

    private static void tellEvacuated(Player player, String message, boolean customMessage) {
        VolmitSender sender = new VolmitSender(player, BukkitPlatform.volmitPlugin().getTag());
        if (customMessage) {
            sender.sendMessage(IrisLanguage.text(
                    BukkitRuntimeMessages.IRIS_TOOLBELT_YOU_HAVE_BEEN_EVACUATED_FROM_THIS_WORLD_2,
                    MessageArgument.untrusted("m", String.valueOf(message))));
        } else {
            sender.sendMessage(IrisLanguage.text(
                    BukkitRuntimeMessages.IRIS_TOOLBELT_YOU_HAVE_BEEN_EVACUATED_FROM_THIS_WORLD));
        }
    }

    private boolean beginEvacuation(CompletableFuture<Boolean> evacuation) {
        if (evacuation.isDone()) {
            try {
                return Boolean.TRUE.equals(evacuation.getNow(false));
            } catch (Exception failure) {
                reportUnlessStopping(failure);
                return false;
            }
        }
        evacuation.exceptionally(throwable -> {
            reportUnlessStopping(throwable);
            return false;
        });
        return true;
    }

    private CompletableFuture<Boolean> teleportAsyncSafely(Player player, Location target) {
        if (player == null || target == null || serverShutdown.isStopping()) {
            return CompletableFuture.completedFuture(false);
        }

        try {
            CompletableFuture<Boolean> teleportFuture = PaperLib.teleportAsync(player, target);
            if (teleportFuture == null) {
                return CompletableFuture.completedFuture(false);
            }
            return teleportFuture.exceptionally(throwable -> {
                reportUnlessStopping(throwable);
                return false;
            });
        } catch (Exception throwable) {
            reportUnlessStopping(throwable);
            return CompletableFuture.completedFuture(false);
        }
    }

    private void reportUnlessStopping(Throwable failure) {
        if (!serverShutdown.isStopping()) {
            IrisLogging.reportError(failure);
        }
    }
}
