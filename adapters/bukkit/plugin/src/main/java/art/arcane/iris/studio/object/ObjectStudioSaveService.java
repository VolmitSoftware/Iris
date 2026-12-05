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

package art.arcane.iris.studio.object;

import art.arcane.iris.generation.block.BukkitTiles;
import art.arcane.volmlib.util.event.ProtectionProbe;
import art.arcane.iris.platform.bukkit.BukkitWorldBinding;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.studio.object.ObjectStudioLayout.GridCell;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.studio.generation.ObjectStudioGenerator;
import art.arcane.iris.studio.generation.ObjectStudioGenerator.ChunkTiles;
import art.arcane.iris.studio.generation.ObjectStudioGenerator.PlacedTile;
import art.arcane.iris.studio.generation.ObjectStudioSaves;
import art.arcane.iris.structure.object.BukkitObjects;
import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.iris.platform.bukkit.plugin.IrisService;
import art.arcane.iris.world.task.Scheduler;
import io.papermc.lib.PaperLib;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import art.arcane.iris.localization.BukkitRuntimeMessages;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.volmlib.util.plugin.ComponentMessenger;
public class ObjectStudioSaveService implements IrisService, ObjectStudioSaves {
    private static ObjectStudioSaveService INSTANCE;

    private final Map<UUID, ActiveStudio> studios = new ConcurrentHashMap<>();
    private final Map<UUID, Map<Long, ChunkTiles>> pendingTiles = new ConcurrentHashMap<>();

    public static ObjectStudioSaveService get() {
        ObjectStudioSaveService svc = INSTANCE;
        if (svc != null) return svc;
        svc = IrisServices.get(ObjectStudioSaveService.class);
        return svc;
    }

    /**
     * A port that looks the live service up at each call, so a studio generator built before the service is enabled
     * still reaches it.
     */
    public static ObjectStudioSaves live() {
        return LiveSaves.INSTANCE;
    }

    @Override
    public void onEnable() {
        INSTANCE = this;
    }

    @Override
    public void onDisable() {
        studios.clear();
        pendingTiles.clear();
        INSTANCE = null;
    }

    @Override
    public void register(Engine engine, ObjectStudioGenerator generator) {
        World world = BukkitWorldBinding.world(engine.getTarget().getWorld());
        if (world == null) return;
        ObjectStudioLayout layout = generator.getLayout();
        if (layout == null) return;

        Map<String, IrisData> sources = generator.getPackData();
        if (sources == null || sources.isEmpty()) {
            IrisLogging.warn("Object Studio save disabled: no pack data sources available for world %s", world.getName());
            return;
        }

        Map<String, File> objectsDirs = new ConcurrentHashMap<>();
        for (Map.Entry<String, IrisData> e : sources.entrySet()) {
            File dir = ObjectStudioSaveTargets.objectsFolder(e.getValue(), engine);
            if (dir != null) {
                objectsDirs.put(e.getKey(), dir);
            }
        }
        if (objectsDirs.isEmpty()) {
            IrisLogging.warn("Object Studio save disabled: no resolvable objects folders for world %s", world.getName());
            return;
        }

        ActiveStudio existing = studios.get(world.getUID());
        if (existing != null && existing.layout == layout) {
            return;
        }

        String packKey = engine.getDimension() == null ? null : engine.getDimension().getLoadKey();
        studios.put(world.getUID(), new ActiveStudio(world.getUID(), generator, objectsDirs, packKey));
        IrisLogging.debug("Object Studio live-save registered: world=%s cells=%d packs=%d",
                world.getName(), layout.cells().size(), objectsDirs.size());
    }

    public void unregister(World world) {
        if (world == null) return;
        pendingTiles.remove(world.getUID());
        ActiveStudio removed = studios.remove(world.getUID());
        if (removed != null) {
            if (removed.packKey != null) {
                ObjectStudioActivation.deactivate(removed.packKey);
            }
            IrisLogging.debug("Object Studio live-save unregistered: world=%s", world.getName());
        }
    }

    @EventHandler
    public void onWorldUnload(WorldUnloadEvent event) {
        unregister(event.getWorld());
    }

    @Override
    public void queueTiles(Engine engine, ChunkTiles tiles) {
        World world = BukkitWorldBinding.world(engine.getTarget().getWorld());
        if (world == null) {
            throw new IllegalStateException("Object Studio tile data has no target world.");
        }
        pendingTiles.computeIfAbsent(world.getUID(), ignored -> new ConcurrentHashMap<>())
                .put(chunkKey(tiles.chunkX(), tiles.chunkZ()), tiles);
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        Chunk chunk = event.getChunk();
        Map<Long, ChunkTiles> pending = pendingTiles.get(chunk.getWorld().getUID());
        if (pending == null) {
            return;
        }
        long key = chunkKey(chunk.getX(), chunk.getZ());
        ChunkTiles tiles = pending.get(key);
        if (tiles == null) {
            return;
        }
        int restored = 0;
        try {
            for (PlacedTile tile : tiles.tiles()) {
                Block block = chunk.getBlock(tile.x(), tile.y(), tile.z());
                if (!BukkitTiles.isApplicable(tile.data(), block.getBlockData()) || !BukkitTiles.tryApply(tile.data(), block)) {
                    throw new IllegalStateException("Object Studio tile data could not be restored at "
                            + block.getX() + "," + block.getY() + "," + block.getZ() + ".");
                }
                restored++;
            }
        } catch (Exception failure) {
            IrisLogging.reportError("Failed to restore Object Studio tile data in " + chunk.getWorld().getName()
                    + " at chunk " + chunk.getX() + "," + chunk.getZ() + ".", failure);
        } finally {
            if (restored == tiles.tiles().size()) {
                pending.remove(key, tiles);
            } else if (restored > 0) {
                pending.replace(key, tiles, new ChunkTiles(tiles.chunkX(), tiles.chunkZ(),
                        List.copyOf(tiles.tiles().subList(restored, tiles.tiles().size()))));
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (ProtectionProbe.isProbe(event)) {
            return;
        }
        if (event.getHand() != EquipmentSlot.HAND) return;
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_BLOCK && action != Action.LEFT_CLICK_BLOCK) return;
        Block clicked = event.getClickedBlock();
        if (clicked == null) return;

        World world = clicked.getWorld();
        ActiveStudio studio = studios.get(world.getUID());
        if (studio == null) return;

        Player player = event.getPlayer();
        GridCell cell = studio.layout.nearestCell(clicked.getX(), clicked.getZ());
        if (cell == null) {
            send(player, IrisLanguage.text(BukkitRuntimeMessages.OBJECT_STUDIO_SAVE_SERVICE_OBJECT_STUDIO_NO_CELL_UNDER_CLICK_X_Z, MessageArgument.untrusted("x", String.valueOf(clicked.getX())), MessageArgument.untrusted("z", String.valueOf(clicked.getZ()))));
            return;
        }

        send(player, IrisLanguage.text(BukkitRuntimeMessages.OBJECT_STUDIO_SAVE_SERVICE_OBJECT_STUDIO_SAVING_X_X, MessageArgument.untrusted("pack", String.valueOf(cell.pack())), MessageArgument.untrusted("key", String.valueOf(cell.key())), MessageArgument.untrusted("w", String.valueOf(cell.w())), MessageArgument.untrusted("h", String.valueOf(cell.h())), MessageArgument.untrusted("d", String.valueOf(cell.d()))));
        IrisLogging.debug("Object Studio save triggered by %s for %s/%s", player.getName(), cell.pack(), cell.key());
        Scheduler.runRegion(world, cell.chunkMinX(), cell.chunkMinZ(), () -> {
            try {
                captureAndSave(studio, world, cell, player);
            } catch (Exception e) {
                IrisLogging.reportError(e);
            }
        });
    }

    private static long chunkKey(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }

    public boolean teleportTo(Player player, String objectKey) {
        if (player == null || objectKey == null) return false;
        for (ActiveStudio studio : studios.values()) {
            GridCell cell = studio.layout.get(objectKey);
            if (cell == null) continue;
            World world = Bukkit.getWorld(studio.worldId);
            if (world == null) continue;

            double targetX = cell.originX() + cell.w() / 2.0D + 0.5D;
            double targetZ = cell.originZ() + cell.d() / 2.0D + 0.5D;
            double targetY = cell.originY() + cell.h() + 2.0D;
            Location location = new Location(world, targetX, targetY, targetZ);
            Scheduler.runEntity(player, () -> PaperLib.teleportAsync(player, location));
            IrisLogging.debug("Object Studio goto: %s -> %s at %.0f,%.0f,%.0f",
                    player.getName(), objectKey, location.getX(), location.getY(), location.getZ());
            return true;
        }
        return false;
    }

    private void captureAndSave(ActiveStudio studio, World world, GridCell cell, Player notify) {
        if (!allChunksLoaded(world, cell)) {
            return;
        }
        Map<Long, ChunkTiles> pending = pendingTiles.get(world.getUID());
        if (pending != null) {
            for (int x = cell.chunkMinX(); x <= cell.chunkMaxX(); x++) {
                for (int z = cell.chunkMinZ(); z <= cell.chunkMaxZ(); z++) {
                    if (pending.containsKey(chunkKey(x, z))) {
                        throw new IllegalStateException("Object Studio tile data is not ready for "
                                + cell.pack() + "/" + cell.key() + ".");
                    }
                }
            }
        }

        IrisObject snapshot = studio.generator.createCapture(cell);
        int originX = cell.originX();
        int originY = cell.originY();
        int originZ = cell.originZ();

        boolean anyBlock = false;
        for (int dx = 0; dx < cell.w(); dx++) {
            for (int dy = 0; dy < cell.h(); dy++) {
                for (int dz = 0; dz < cell.d(); dz++) {
                    Block block = world.getBlockAt(originX + dx, originY + dy, originZ + dz);
                    if (block.getType() == Material.AIR) continue;
                    BukkitObjects.capture(snapshot, dx, dy, dz, block, false);
                    anyBlock = true;
                }
            }
        }

        String hashKey = cell.pack() + "/" + cell.key();
        long hash = ObjectStudioSaveTargets.contentHash(snapshot);
        Long prior = studio.hashes.get(hashKey);
        if (prior != null && prior == hash) {
            if (notify != null) {
                send(notify, IrisLanguage.text(BukkitRuntimeMessages.OBJECT_STUDIO_SAVE_SERVICE_OBJECT_STUDIO_NO_CHANGES, MessageArgument.untrusted("pack", String.valueOf(cell.pack())), MessageArgument.untrusted("key", String.valueOf(cell.key()))));
            }
            return;
        }

        if (!anyBlock && prior == null) {
            studio.hashes.put(hashKey, hash);
            if (notify != null) {
                send(notify, IrisLanguage.text(BukkitRuntimeMessages.OBJECT_STUDIO_SAVE_SERVICE_OBJECT_STUDIO_EMPTY_CELL_NOTHING_WRITE, MessageArgument.untrusted("pack", String.valueOf(cell.pack())), MessageArgument.untrusted("key", String.valueOf(cell.key()))));
            }
            return;
        }

        studio.hashes.put(hashKey, hash);

        File targetFile = ObjectStudioSaveTargets.objectFile(studio.objectsDirs.get(cell.pack()), cell);
        if (targetFile == null) {
            if (notify != null) {
                send(notify, IrisLanguage.text(BukkitRuntimeMessages.OBJECT_STUDIO_SAVE_SERVICE_OBJECT_STUDIO_NO_TARGET_FILE, MessageArgument.untrusted("pack", String.valueOf(cell.pack())), MessageArgument.untrusted("key", String.valueOf(cell.key()))));
            }
            return;
        }

        Scheduler.runAsync(() -> {
            try {
                File parent = targetFile.getParentFile();
                if (parent != null && !parent.exists()) {
                    parent.mkdirs();
                }
                snapshot.write(targetFile);
                IrisData.invalidateLoadedAuthoringResources(studio.objectsDirs.get(cell.pack()).getParentFile());
                IrisLogging.debug("Object Studio saved: %s/%s (%dx%dx%d)",
                        cell.pack(), cell.key(), cell.w(), cell.h(), cell.d());
                if (notify != null) {
                    Scheduler.runEntity(notify, () -> send(notify, IrisLanguage.text(BukkitRuntimeMessages.OBJECT_STUDIO_SAVE_SERVICE_OBJECT_STUDIO_SAVED, MessageArgument.untrusted("pack", String.valueOf(cell.pack())), MessageArgument.untrusted("key", String.valueOf(cell.key())))));
                }
            } catch (Exception e) {
                IrisLogging.reportError(e);
                if (notify != null) {
                    Scheduler.runEntity(notify, () -> send(notify, IrisLanguage.text(BukkitRuntimeMessages.OBJECT_STUDIO_SAVE_SERVICE_OBJECT_STUDIO_SAVE_FAILED, MessageArgument.untrusted("pack", String.valueOf(cell.pack())), MessageArgument.untrusted("key", String.valueOf(cell.key())), MessageArgument.untrusted("error", String.valueOf(e.getMessage())))));
                }
            }
        });
    }

    private static void send(Player player, String message) {
        ComponentMessenger.sendSection(player, message);
    }

    private boolean allChunksLoaded(World world, GridCell cell) {
        for (int cx = cell.chunkMinX(); cx <= cell.chunkMaxX(); cx++) {
            for (int cz = cell.chunkMinZ(); cz <= cell.chunkMaxZ(); cz++) {
                if (!world.isChunkLoaded(cx, cz)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static final class ActiveStudio {
        final UUID worldId;
        final ObjectStudioGenerator generator;
        final ObjectStudioLayout layout;
        final Map<String, File> objectsDirs;
        final String packKey;
        final Map<String, Long> hashes = new ConcurrentHashMap<>();

        ActiveStudio(UUID worldId, ObjectStudioGenerator generator, Map<String, File> objectsDirs, String packKey) {
            this.worldId = worldId;
            this.generator = generator;
            this.layout = generator.getLayout();
            this.objectsDirs = objectsDirs;
            this.packKey = packKey;
        }
    }

    private static final class LiveSaves implements ObjectStudioSaves {
        private static final LiveSaves INSTANCE = new LiveSaves();

        @Override
        public void register(Engine engine, ObjectStudioGenerator generator) {
            get().register(engine, generator);
        }

        @Override
        public void queueTiles(Engine engine, ChunkTiles tiles) {
            get().queueTiles(engine, tiles);
        }
    }
}
