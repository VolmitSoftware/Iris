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

package art.arcane.iris.platform.generation;

import art.arcane.iris.world.history.GenerationFindCatalog;

import art.arcane.iris.world.event.IrisLootEvent;
import art.arcane.iris.integration.Identifier;
import art.arcane.iris.integration.ExternalDataSVC;
import art.arcane.iris.generation.mantle.CustomBlockOwnership;
import art.arcane.iris.generation.mantle.DeferredPlacementRecords;
import art.arcane.volmlib.nativelib.terrain.NativeBlockPoint;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationSessionLease;
import art.arcane.iris.generation.locator.Locator;
import art.arcane.iris.generation.locator.BiomeLocator;
import art.arcane.iris.generation.locator.CaveRange;
import art.arcane.iris.generation.locator.CaveTargets;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.subterrain.SubterrainPosition;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.placement.LootResolver;
import art.arcane.iris.structure.placement.PlacedObject;
import art.arcane.iris.generation.runtime.WrongEngineBroException;
import art.arcane.iris.world.loot.InventorySlotType;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.world.loot.IrisLootTable;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.block.IrisCustomData;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.block.VillagePoints;
import art.arcane.iris.platform.bukkit.BukkitBlockResolution;
import art.arcane.iris.platform.bukkit.BukkitBlockState;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.localization.C;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.platform.reflect.KeyedType;
import art.arcane.iris.world.task.J;
import art.arcane.iris.world.task.jobs.SingleJob;
import art.arcane.iris.world.storage.matter.TileWrapper;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.format.Form;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.math.M;
import art.arcane.volmlib.util.math.Position2;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.plugin.ComponentMessenger;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterUpdate;
import art.arcane.volmlib.util.scheduling.PrecisionStopwatch;
import io.papermc.lib.PaperLib;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.DoubleChest;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Chest;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.loot.Lootable;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

import art.arcane.iris.localization.BukkitRuntimeMessages;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.RuntimeUiMessages;
import art.arcane.volmlib.util.localization.MessageArgument;
public final class EngineBukkitOps {
    private static final ConcurrentHashMap<UUID, LocateRequest> ACTIVE_LOCATE_REQUESTS = new ConcurrentHashMap<>();

    private EngineBukkitOps() {
    }

    public static void updateChunk(Engine engine, Chunk c) {
        updateChunk(engine, c, engine.getMantle().getMantle());
    }

    public static void updateChunk(Engine engine, Chunk c, Mantle<Matter> mantle) {
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                if (c.getWorld().isChunkLoaded(c.getX() + x, c.getZ() + z))
                    continue;
                String msg = "Chunk %s, %s [%s, %s] is not loaded".formatted(c.getX() + x, c.getZ() + z, x, z);
                IrisLogging.debug(msg);
                return;
            }
        }
        if (!mantle.isLoaded(c)) {
            String msg = "Mantle Chunk " + c.getX() + "," + c.getZ() + " is not loaded";
            IrisLogging.debug(msg);
            return;
        }

        if (!J.isFolia() && !J.isPrimaryThread()) {
            awaitMaterialization(J.sfut(() -> updateChunk(engine, c, mantle)));
            return;
        }

        MantleChunk<Matter> chunk = mantle.useChunk(c);
        try {
            Runnable tileTask = () -> materializeTiles(engine, c, chunk);
            Runnable customTask = () -> materializeCustomBlocks(engine, c, chunk);
            Runnable updateTask = () -> materializeUpdates(engine, c, chunk);
            Runnable materialize = () -> {
                DeferredPlacementRecords.removeInvalidated(engine, mantle, c.getX(), c.getZ());
                runMaterializationPasses(chunk, tileTask, customTask, updateTask);
            };

            if (shouldRunChunkUpdateInline(c)) {
                materialize.run();
                return;
            }

            runScheduledMaterializationPasses(c, materialize);
        } finally {
            chunk.release();
        }
    }

    static void materializeTiles(Engine engine, Chunk chunk, MantleChunk<Matter> mantleChunk) {
        resetWorkstations(engine, chunk, mantleChunk);
        StaleRecords stale = new StaleRecords();
        for (DeferredPlacementRecords.Pending<TileWrapper> record : DeferredPlacementRecords.snapshot(mantleChunk, TileWrapper.class)) {
            if (!DeferredPlacementRecords.isPending(mantleChunk, TileWrapper.class, record)) {
                continue;
            }
            NativeBlockPoint position = record.position();
            TileWrapper value = record.value();
            int worldY = position.y() + engine.getWorld().minHeight();
            if (worldY < chunk.getWorld().getMinHeight() || worldY >= chunk.getWorld().getMaxHeight()) {
                continue;
            }
            Block block = chunk.getBlock(position.x() & 15, worldY, position.z() & 15);
            if (stale.tileReplaced(block, value.getData())) {
                continue;
            }
            if (!TileData.setTileState(block, value.getData())) {
                NamespacedKey blockTypeKey = KeyedType.getKey(block.getType());
                String blockType = blockTypeKey == null ? block.getType().name() : blockTypeKey.toString();
                String tileType = value.getData().getMaterialKey();
                IrisLogging.warn("Failed to set tile entity data at [%d %d %d | %s] for tile %s!", block.getX(), block.getY(), block.getZ(), blockType, tileType);
            }
        }
        mantleChunk.deleteSlices(TileWrapper.class);
        stale.report("tile", chunk);
    }

    /** Sets workstations that hold items again so villagers can claim them, before saved tiles and loot fill them. */
    static void resetWorkstations(Engine engine, Chunk chunk, MantleChunk<Matter> mantleChunk) {
        mantleChunk.iterate(MatterUpdate.class, (x, yf, z, value) -> {
            int y = yf + engine.getWorld().minHeight();
            if (value == null || !value.isUpdate() || y < chunk.getWorld().getMinHeight() || y >= chunk.getWorld().getMaxHeight()) {
                return;
            }
            Block block = chunk.getBlock(x & 15, y, z & 15);
            BlockData data = block.getBlockData();
            if (BukkitBlockResolution.isStorage(data) && VillagePoints.contains(BukkitBlockState.of(data))) {
                // Creates the container a new chunk still has pending. Left pending, removing the block would create it from air and fail.
                block.getState();
                applyPhysicsUpdate(block, data);
            }
        });
    }

    static void materializeCustomBlocks(Engine engine, Chunk chunk, MantleChunk<Matter> mantleChunk) {
        StaleRecords stale = new StaleRecords();
        for (DeferredPlacementRecords.Pending<Identifier> record : DeferredPlacementRecords.snapshot(mantleChunk, Identifier.class)) {
            if (!DeferredPlacementRecords.isPending(mantleChunk, Identifier.class, record)) {
                continue;
            }
            NativeBlockPoint position = record.position();
            Identifier value = record.value();
            int worldY = position.y() + engine.getWorld().minHeight();
            if (worldY < chunk.getWorld().getMinHeight() || worldY >= chunk.getWorld().getMaxHeight()) {
                continue;
            }
            ExternalDataSVC service = IrisServices.get(ExternalDataSVC.class);
            Block block = chunk.getBlock(position.x() & 15, worldY, position.z() & 15);
            if (stale.carrierReplaced(service, block, value)) {
                continue;
            }
            CustomBlockOwnership.Entry ownership = service.processUpdate(engine, block, value);
            if (ownership != null) {
                DeferredPlacementRecords.remember(engine, mantleChunk, position, ownership);
            }
        }
        mantleChunk.deleteSlices(Identifier.class);
        stale.report("custom block", chunk);
    }

    static void materializeUpdates(Engine engine, Chunk chunk, MantleChunk<Matter> mantleChunk) {
        materializeUpdates(
                engine,
                chunk,
                mantleChunk,
                (x, y, z) -> update(engine, x, y, z, chunk, mantleChunk)
        );
    }

    static void materializeUpdates(
            Engine engine,
            Chunk chunk,
            MantleChunk<Matter> mantleChunk,
            UpdateDispatcher dispatcher
    ) {
        PrecisionStopwatch stopwatch = PrecisionStopwatch.start();
        int[][] grid = new int[16][16];
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                grid[x][z] = Integer.MIN_VALUE;
            }
        }

        mantleChunk.iterate(MatterCavern.class, (x, yf, z, value) -> {
            int y = yf + engine.getWorld().minHeight();
            x &= 15;
            z &= 15;
            Block block = chunk.getBlock(x, y, z);
            if (!BukkitBlockResolution.isFluid(block.getBlockData())) {
                return;
            }
            boolean exposed = BukkitBlockResolution.isAir(block.getRelative(BlockFace.DOWN).getBlockData())
                    || BukkitBlockResolution.isAir(block.getRelative(BlockFace.WEST).getBlockData())
                    || BukkitBlockResolution.isAir(block.getRelative(BlockFace.EAST).getBlockData())
                    || BukkitBlockResolution.isAir(block.getRelative(BlockFace.SOUTH).getBlockData())
                    || BukkitBlockResolution.isAir(block.getRelative(BlockFace.NORTH).getBlockData());

            if (exposed) {
                grid[x][z] = Math.max(grid[x][z], y);
            }
        });

        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                if (grid[x][z] == Integer.MIN_VALUE) {
                    continue;
                }
                dispatcher.update(x, grid[x][z], z);
            }
        }

        IntArrayList completed = new IntArrayList();
        try {
            mantleChunk.iterate(MatterUpdate.class, (x, yf, z, value) -> {
                int y = yf + engine.getWorld().minHeight();
                if (value != null && value.isUpdate()) {
                    dispatcher.update(x, y, z);
                    completed.add((yf << 8) | ((x & 15) << 4) | (z & 15));
                }
            });
        } catch (RuntimeException | Error failure) {
            try {
                for (int index = 0; index < completed.size(); index++) {
                    int position = completed.getInt(index);
                    int y = position >>> 8;
                    Matter section = mantleChunk.get(y >> 4);
                    if (section != null && section.hasSlice(MatterUpdate.class)) {
                        section.<MatterUpdate>getSlice(MatterUpdate.class)
                                .set((position >> 4) & 15, y & 15, position & 15, null);
                    }
                }
            } catch (RuntimeException | Error cleanupFailure) {
                if (cleanupFailure != failure) {
                    failure.addSuppressed(cleanupFailure);
                }
            }
            throw failure;
        }
        mantleChunk.deleteSlices(MatterUpdate.class);
        engine.getMetrics().getUpdates().put(stopwatch.getMilliseconds());
    }

    static void runMaterializationPasses(
            MantleChunk<Matter> chunk,
            Runnable tileTask,
            Runnable customTask,
            Runnable updateTask
    ) {
        chunk.raiseFlagUnchecked(MantleFlag.ETCHED, () -> {
            chunk.raiseFlagUnchecked(MantleFlag.TILE, tileTask);
            chunk.raiseFlagUnchecked(MantleFlag.CUSTOM, customTask);
            chunk.raiseFlagUnchecked(MantleFlag.UPDATE, updateTask);
        });
    }

    private static boolean shouldRunChunkUpdateInline(Chunk chunk) {
        if (chunk == null) {
            return false;
        }

        if (!J.isFolia()) {
            return true;
        }

        return J.isOwnedByCurrentRegion(chunk.getWorld(), chunk.getX(), chunk.getZ());
    }

    private static void runScheduledMaterializationPasses(Chunk contextChunk, Runnable runnable) {
        CompletableFuture<Void> completion = new CompletableFuture<>();
        boolean scheduled = J.runRegion(contextChunk.getWorld(), contextChunk.getX(), contextChunk.getZ(), () -> {
            try {
                runnable.run();
                completion.complete(null);
            } catch (Throwable error) {
                completion.completeExceptionally(error);
            }
        });

        if (!scheduled) {
            throw new IllegalStateException("Failed to schedule chunk materialization for "
                    + contextChunk.getWorld().getName() + " at chunk " + contextChunk.getX() + "," + contextChunk.getZ() + ".");
        }

        awaitMaterialization(completion);
    }

    private static void awaitMaterialization(CompletableFuture<?> completion) {
        try {
            completion.join();
        } catch (CompletionException error) {
            Throwable cause = error.getCause();
            if (cause instanceof RuntimeException runtimeFailure) {
                throw runtimeFailure;
            }
            if (cause instanceof Error fatalFailure) {
                throw fatalFailure;
            }
            throw error;
        }
    }

    public static void update(Engine engine, int x, int y, int z, Chunk c, MantleChunk<Matter> mc) {
        World world = c.getWorld();
        if (y < world.getMinHeight() || y >= world.getMaxHeight()) {
            return;
        }
        Block block = c.getBlock(x & 15, y, z & 15);
        BlockData data = block.getBlockData();
        engine.blockUpdatedMetric();
        if (BukkitBlockResolution.isStorage(data)) {
            InventorySlotType slot = null;

            if (BukkitBlockResolution.isStorageChest(data)) {
                slot = InventorySlotType.STORAGE;
            }

            if (slot != null) {
                if (!isCanonicalContainer(block)) {
                    return;
                }
                int worldX = block.getX();
                int worldZ = block.getZ();
                RNG rx = LootResolver.containerRng(engine.getSeedManager().getLoot(), worldX, y, worldZ);
                KList<IrisLootTable> tables = getLootTables(engine, rx, block, mc, hasNativeLootTable(block));

                try {
                    Bukkit.getPluginManager().callEvent(new IrisLootEvent(engine, block, slot, tables));
                    if (tables.isEmpty()) return;
                    InventoryHolder m = (InventoryHolder) block.getState();
                    addItems(engine, false, m.getInventory(), tables, slot, c.getWorld(), worldX, y, worldZ);

                } catch (RuntimeException | Error failure) {
                    if (IrisLogging.errorOnce("container-loot:" + world.getUID() + ":" + worldX + "," + y + "," + worldZ + ":" + failure,
                            "Failed to populate loot at " + world.getName() + " [" + worldX + "," + y + "," + worldZ + "].")) {
                        IrisLogging.reportError(failure);
                    }
                    throw failure;
                }
            }
        } else {
            applyPhysicsUpdate(block, data);
        }
    }

    static void applyPhysicsUpdate(Block block, BlockData data) {
        block.setType(Material.AIR, false);
        block.setBlockData(data, true);
    }

    @FunctionalInterface
    interface UpdateDispatcher {
        void update(int x, int y, int z);
    }

    public static boolean isCanonicalContainer(Block block) {
        if (!(block.getBlockData() instanceof Chest chest) || chest.getType() == Chest.Type.SINGLE) {
            return true;
        }
        BlockFace connectedFace = connectedFace(chest);
        int connectedX = block.getX() + connectedFace.getModX();
        int connectedZ = block.getZ() + connectedFace.getModZ();
        return block.getX() < connectedX || block.getX() == connectedX && block.getZ() <= connectedZ;
    }

    /** The other half of a double chest, or null for every other block. */
    public static Block connectedHalf(Block block) {
        return block.getBlockData() instanceof Chest chest && chest.getType() != Chest.Type.SINGLE
                ? block.getRelative(connectedFace(chest)) : null;
    }

    public static boolean hasNativeLootTable(Block block) {
        if (hasNativeLootTableAt(block)) {
            return true;
        }
        if (!(block.getBlockData() instanceof Chest chest) || chest.getType() == Chest.Type.SINGLE) {
            return false;
        }
        BlockFace connectedFace = connectedFace(chest);
        int connectedX = block.getX() + connectedFace.getModX();
        int connectedZ = block.getZ() + connectedFace.getModZ();
        if (!block.getWorld().isChunkLoaded(connectedX >> 4, connectedZ >> 4)) {
            return false;
        }
        return hasNativeLootTableAt(block.getWorld().getBlockAt(connectedX, block.getY(), connectedZ));
    }

    private static boolean hasNativeLootTableAt(Block block) {
        BlockState state = block.getState();
        return state instanceof Lootable lootable && lootable.getLootTable() != null;
    }

    private static BlockFace connectedFace(Chest chest) {
        return chest.getType() == Chest.Type.LEFT
                ? clockwise(chest.getFacing())
                : counterClockwise(chest.getFacing());
    }

    private static BlockFace clockwise(BlockFace face) {
        return switch (face) {
            case NORTH -> BlockFace.EAST;
            case EAST -> BlockFace.SOUTH;
            case SOUTH -> BlockFace.WEST;
            case WEST -> BlockFace.NORTH;
            default -> BlockFace.SELF;
        };
    }

    private static BlockFace counterClockwise(BlockFace face) {
        return switch (face) {
            case NORTH -> BlockFace.WEST;
            case WEST -> BlockFace.SOUTH;
            case SOUTH -> BlockFace.EAST;
            case EAST -> BlockFace.NORTH;
            default -> BlockFace.SELF;
        };
    }

    public static void scramble(Engine engine, Inventory inventory, RNG rng) {
        org.bukkit.inventory.ItemStack[] items = inventory.getContents();
        org.bukkit.inventory.ItemStack[] nitems = new org.bukkit.inventory.ItemStack[inventory.getSize()];
        System.arraycopy(items, 0, nitems, 0, items.length);
        boolean packedFull = false;

        splitting:
        for (int i = 0; i < nitems.length; i++) {
            ItemStack is = nitems[i];

            if (is != null && is.getAmount() > 1 && !packedFull) {
                for (int j = 0; j < nitems.length; j++) {
                    if (nitems[j] == null) {
                        int take = rng.nextInt(is.getAmount());
                        take = take == 0 ? 1 : take;
                        is.setAmount(is.getAmount() - take);
                        nitems[j] = is.clone();
                        nitems[j].setAmount(take);
                        continue splitting;
                    }
                }

                packedFull = true;
            }
        }

        for (int i = nitems.length; i > 1; i--) {
            int j = rng.nextInt(i);
            ItemStack tmp = nitems[i - 1];
            nitems[i - 1] = nitems[j];
            nitems[j] = tmp;
        }

        inventory.setContents(nitems);
    }

    public static KList<IrisLootTable> getLootTables(Engine engine, RNG rng, Block b) {
        MantleChunk<Matter> mc = engine.getMantle().getMantle().useChunk(b.getChunk());
        try {
            return getLootTables(engine, rng, b, mc, hasNativeLootTable(b));
        } finally {
            mc.release();
        }
    }

    public static KList<IrisLootTable> getLootTables(Engine engine, RNG rng, Block b, MantleChunk<Matter> mc) {
        return getLootTables(engine, rng, b, mc, hasNativeLootTable(b));
    }

    public static KList<IrisLootTable> getLootTables(Engine engine, RNG rng, Block b, MantleChunk<Matter> mc, boolean nativeLootDefined) {
        int rx = b.getX();
        int rz = b.getZ();
        int ry = b.getY() - engine.getWorld().minHeight();
        KList<IrisLootTable> tables = new KList<>();
        boolean objectLootDefined = nativeLootDefined;

        PlacedObject po = engine.getObjectPlacement(rx, ry, rz, mc);
        if (po != null && po.getPlacement() != null) {
            if (BukkitBlockResolution.isStorageChest(b.getBlockData())) {
                objectLootDefined = objectLootDefined
                        || po.getPlacement().getLoot().isNotEmpty()
                        || po.getPlacement().getVanillaLoot().isNotEmpty();
                IrisLootTable table = po.getPlacement().getTable(
                        BukkitBlockState.of(b.getBlockData()), engine.getData(), rng);
                if (table != null) {
                    tables.add(table);
                    if (po.getPlacement().isOverrideGlobalLoot()) {
                        return new KList<>(table);
                    }
                }
            }
        }

        LootResolver.resolveEnvironmentSources(
                tables,
                engine,
                rng,
                rx,
                ry,
                rz,
                objectLootDefined,
                table -> table
        );

        return tables;
    }

    public static void addItems(Engine engine, boolean debug, Inventory inv, KList<IrisLootTable> tables, InventorySlotType slot, World world, int x, int y, int z) {
        if (!J.isOwnedByCurrentRegion(world, x >> 4, z >> 4)) {
            throw new IllegalStateException("Loot inventory mutation requires the owning region at "
                    + world.getName() + " [" + x + "," + y + "," + z + "].");
        }
        KList<ItemStack> items = new KList<>();

        for (IrisLootTable i : tables) {
            if (i == null)
                continue;
            items.addAll(i.getLoot(debug, engine.getSeedManager().getLoot(), slot, world, x, y, z));
        }
        if (IrisLootEvent.callLootEvent(items, inv, world, x, y, z))
            return;

        populateInventory(engine, inv, items, LootResolver.containerRng(engine.getSeedManager().getLoot(), x, y, z));
    }

    /** Fills a container placed by hand from one table, once for both halves of a double chest. */
    public static void fillPlaced(Engine engine, Block block, String table, IrisData data) {
        if (!(block.getState() instanceof Container container) || !isCanonicalContainer(block)) {
            return;
        }
        long seed = engine == null ? 0L : engine.getSeedManager().getLoot();
        RNG rng = LootResolver.containerRng(seed, block.getX(), block.getY(), block.getZ());
        IrisLootTable loot = IrisObjectPlacement.filledFrom(table).getTable(BukkitBlockState.of(block.getBlockData()), data, rng);
        if (loot != null) {
            populateInventory(engine, container.getInventory(), loot.getLoot(false, seed, InventorySlotType.STORAGE,
                    block.getWorld(), block.getX(), block.getY(), block.getZ()), rng);
        }
    }

    static void populateInventory(Engine engine, Inventory inv, List<ItemStack> items, RNG rng) {
        List<BlockState> states = new ArrayList<>(2);
        InventoryHolder holder = inv.getHolder();
        if (holder instanceof DoubleChest chest) {
            snapshotContainer(states, chest.getLeftSide());
            snapshotContainer(states, chest.getRightSide());
        } else {
            snapshotContainer(states, holder);
        }
        ItemStack[] contents = null;
        try {
            if (states.isEmpty()) {
                contents = copyContents(inv.getContents());
            }
            for (ItemStack i : items) {
                if (i != null) {
                    inv.addItem(i.clone());
                }
            }
            scramble(engine, inv, rng);
        } catch (RuntimeException | Error failure) {
            if (states.isEmpty()) {
                if (contents != null) {
                    try {
                        inv.setContents(contents);
                    } catch (RuntimeException | Error rollbackFailure) {
                        if (rollbackFailure != failure) {
                            failure.addSuppressed(rollbackFailure);
                        }
                    }
                }
            } else {
                for (BlockState state : states) {
                    try {
                        if (!state.update(true, false)) {
                            throw new IllegalStateException("Failed to restore loot container at " + state.getLocation());
                        }
                    } catch (RuntimeException | Error rollbackFailure) {
                        if (rollbackFailure != failure) {
                            failure.addSuppressed(rollbackFailure);
                        }
                    }
                }
            }
            throw failure;
        }
    }

    private static void snapshotContainer(List<BlockState> snapshots, InventoryHolder holder) {
        if (holder instanceof BlockState state) {
            snapshots.add(state.getBlock().getState());
        }
    }

    private static ItemStack[] copyContents(ItemStack[] contents) {
        ItemStack[] copy = new ItemStack[contents.length];
        for (int index = 0; index < contents.length; index++) {
            copy[index] = contents[index] == null ? null : contents[index].clone();
        }
        return copy;
    }

    public static IrisBiome getBiome(Engine engine, Location l) {
        return engine.getBiome(l.getBlockX(), l.getBlockY() - engine.getWorld().minHeight(), l.getBlockZ());
    }

    public static IrisRegion getRegion(Engine engine, Location l) {
        return engine.getRegion(
                l.getBlockX(), l.getBlockY() - engine.getWorld().minHeight(), l.getBlockZ());
    }

    public static IrisBiome getBiomeOrMantle(Engine engine, Location l) {
        return engine.getBiomeOrMantle(
                l.getBlockX(),
                l.getBlockY() - engine.getWorld().minHeight(),
                l.getBlockZ());
    }

    public static IrisBiome getSurfaceBiome(Engine engine, Chunk c) {
        return engine.getSurfaceBiome((c.getX() << 4) + 8, (c.getZ() << 4) + 8);
    }

    public static IrisRegion getRegion(Engine engine, Chunk c) {
        return engine.getRegion((c.getX() << 4) + 8, (c.getZ() << 4) + 8);
    }

    public static void gotoCave(Engine engine, CaveTargets.Selection target, String name, Player player,
                                int radius, boolean teleport) {
        var origin = player.getLocation();
        var range = new CaveRange(origin.getBlockX(), origin.getBlockY(), origin.getBlockZ(), radius);
        List<BiomeLocator> locators = new ArrayList<>();
        for (var room : target.rooms()) {
            locators.add(BiomeLocator.forRoom(room, range, teleport));
        }
        if (target.biome() != null) {
            var biome = (BiomeLocator) BiomeLocator.forCaveBiome(engine, target.biome(), range.y());
            if (!biome.isRoomSearch() || target.rooms().isEmpty()) {
                locators.add(biome.within(range));
            }
        }
        if (target.design() != null) locators.add(BiomeLocator.forDesign(target.design()).within(range));
        find(engine, locators, player, teleport, "Cave " + name);
    }

    public static void gotoCave(Engine engine, IrisCave cave, Player player, boolean teleport) {
        find(engine, BiomeLocator.forDesign(cave), player, teleport, "Cave " + cave.getLoadKey());
    }

    public static void gotoCaveBiome(Engine engine, IrisBiome biome, Player player, boolean teleport) {
        find(engine, BiomeLocator.forCaveBiome(engine, biome.getLoadKey(), player.getLocation().getBlockY()),
                player, teleport, "Cave biome " + biome.getName());
    }

    public static void gotoBiome(Engine engine, IrisBiome biome, Player player, boolean teleport) {
        find(engine, BiomeLocator.forBiome(engine, biome.getLoadKey(), player.getLocation().getBlockY()), player, teleport, "Biome " + biome.getName());
    }

    public static void gotoObject(Engine engine, String s, Player player, boolean teleport) {
        find(engine, Locator.object(s), player, teleport, "Object " + s);
    }

    public static void gotoRegion(Engine engine, IrisRegion r, Player player, boolean teleport) {
        if (GenerationFindCatalog.region(engine, r.getLoadKey()) == null) {
            ComponentMessenger.sendSection(player, IrisLanguage.text(BukkitRuntimeMessages.ENGINE_BUKKIT_OPS_IS_NOT_DEFINED_DIMENSION, MessageArgument.untrusted("name", String.valueOf(r.getName()))));
            return;
        }

        find(engine, Locator.region(r.getLoadKey()), player, teleport, "Region " + r.getName());
    }

    public static void gotoPOI(Engine engine, String type, Player p, boolean teleport) {
        find(engine, Locator.poi(type), p, teleport, "POI " + type);
    }

    public static void gotoStructure(Engine engine, String key, Player player, boolean teleport) {
        find(engine, Locator.structure(key), player, teleport, "Structure " + key);
    }

    private static void find(Engine engine, Locator<?> locator, Player player, boolean teleport, String message) {
        find(engine, List.of(locator), player, teleport, message);
    }

    private static void find(Engine engine, List<? extends Locator<?>> locators, Player player, boolean teleport, String message) {
        boolean caveSearch = locators.getFirst() instanceof BiomeLocator;
        find(engine, locators, player, 120_000, teleport, caveSearch ? message : null, location -> {
            if (location == null) {
                ComponentMessenger.sendSection(player, IrisLanguage.text(BukkitRuntimeMessages.ENGINE_BUKKIT_OPS_COULD_NOT_FIND_WITHIN_SEARCH_RANGE, MessageArgument.untrusted("message", String.valueOf(message))));
                return;
            }
            if (teleport && caveSearch) {
                teleportToCave(player, location, message);
            } else if (teleport) {
                J.runEntity(player, () -> teleportAsyncSafely(player, location));
                ComponentMessenger.sendSection(player, IrisLanguage.text(BukkitRuntimeMessages.ENGINE_BUKKIT_OPS_TELEPORTING, MessageArgument.untrusted("message", String.valueOf(message))));
            } else {
                ComponentMessenger.sendSection(player, IrisLanguage.text(BukkitRuntimeMessages.ENGINE_BUKKIT_OPS_AT, MessageArgument.untrusted("message", String.valueOf(message)), MessageArgument.untrusted("blockX", String.valueOf(location.getBlockX())), MessageArgument.untrusted("blockY", String.valueOf(location.getBlockY())), MessageArgument.untrusted("blockZ", String.valueOf(location.getBlockZ()))));
            }
        });
    }

    private static void find(Engine engine, List<? extends Locator<?>> locators, Player player, long timeout,
                             boolean resolveLanding, String caveName, Consumer<Location> consumer) {
        long ms = M.ms();
        World world = player.getWorld();
        Location origin = player.getLocation();
        Position2 start = new Position2(origin.getBlockX() >> 4, origin.getBlockZ() >> 4);
        UUID playerId = player.getUniqueId();
        LocateRequest request = new LocateRequest();
        LocateRequest previous = ACTIVE_LOCATE_REQUESTS.put(playerId, request);
        if (previous != null) previous.cancel();
        new SingleJob(IrisLanguage.text(RuntimeUiMessages.JOB_SEARCHED_CHUNKS, MessageArgument.trusted("chunks", 0)), () -> {
            boolean resultDispatched = false;
            try {
                request.start(engine, start, locators, timeout);
                Location destination = null;
                for (var match = request.next(); match != null; match = request.next()) {
                    if (ACTIVE_LOCATE_REQUESTS.get(playerId) != request) return;
                    Position2 at = match.chunk();
                    try (GenerationSessionLease lease = engine.acquireGenerationLease("bukkit_locator_result");
                         IrisContext.Scope ignored = IrisContext.open(engine, lease.sessionId(), null)) {
                        if (match.locator() instanceof BiomeLocator cave) {
                            SubterrainPosition target = cave.position(engine, at);
                            if (target == null) continue;
                            destination = resolveLanding ? caveDestination(engine, cave, world, target).get()
                                    : new Location(world, target.x(), target.y(), target.z());
                        } else {
                            int x = (at.getX() << 4) + 8;
                            int z = (at.getZ() << 4) + 8;
                            destination = new Location(world, x, engine.getMinHeight() + engine.getHeight(x, z, false) + 2, z);
                        }
                    }
                    if (destination != null) break;
                }
                resultDispatched = dispatchLocateResult(player, world, consumer, destination, playerId, request);
            } catch (CancellationException ignored) {
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (WrongEngineBroException | ExecutionException | RuntimeException e) {
                IrisLogging.reportError(e);
                resultDispatched = dispatchLocateFailure(player, world, playerId, request);
            } finally {
                request.cancel();
                if (!resultDispatched) ACTIVE_LOCATE_REQUESTS.remove(playerId, request);
            }
        }) {
            @Override
            public String getName() {
                if (caveName != null) return caveName;
                return IrisLanguage.text(
                        RuntimeUiMessages.JOB_SEARCHED_CHUNKS,
                        MessageArgument.trusted("chunks", Form.f(request.checked()))
                );
            }

            @Override
            public int getTotalWork() {
                return (int) timeout;
            }

            @Override
            public int getWorkCompleted() {
                return (int) Math.min(M.ms() - ms, timeout - 1);
            }
        }.execute(new VolmitSender(player), caveName != null, () -> {});
    }

    static CompletableFuture<Location> caveDestination(Engine engine, BiomeLocator locator, World world,
                                                                SubterrainPosition target) {
        CompletableFuture<Location> destination = new CompletableFuture<>();
        BukkitPlatform.chunkAtAsync(world, target.x() >> 4, target.z() >> 4, true)
                .thenCompose(chunk -> locator.prepareRead(engine, new Position2(target.x() >> 4, target.z() >> 4)))
                .whenComplete((read, error) -> {
            if (error != null) {
                destination.completeExceptionally(error);
                return;
            }
            boolean scheduled = J.runRegion(world, target.x() >> 4, target.z() >> 4, () -> {
                try (GenerationSessionLease lease = engine.acquireGenerationLease("bukkit_cave_landing");
                     IrisContext.Scope ignored = IrisContext.open(engine, lease.sessionId(), null)) {
                    SubterrainPosition landing = locator.landing(engine, engine.getWorld().platformWorld(), target, read);
                    destination.complete(landing == null ? null
                            : new Location(world, landing.x() + 0.5, landing.y(), landing.z() + 0.5));
                } catch (Throwable failure) {
                    destination.completeExceptionally(failure);
                }
            });
            if (!scheduled) {
                destination.completeExceptionally(new IllegalStateException("Could not schedule cave landing lookup"));
            }
        });
        return destination;
    }

    private static boolean dispatchLocateFailure(Player player, World world, UUID playerId,
                                                  LocateRequest search) {
        return J.runEntity(player, () -> {
            if (!ACTIVE_LOCATE_REQUESTS.remove(playerId, search) || !player.isOnline() || !world.equals(player.getWorld())) {
                return;
            }
            ComponentMessenger.sendSection(player, "Could not complete the search. See the server console for details.");
        });
    }

    private static boolean dispatchLocateResult(Player player, World world, Consumer<Location> consumer,
                                                Location location, UUID playerId,
                                                LocateRequest search) {
        boolean scheduled = J.runEntity(player, () -> {
            if (!ACTIVE_LOCATE_REQUESTS.remove(playerId, search)) {
                return;
            }
            if (!player.isOnline() || !world.equals(player.getWorld())) {
                return;
            }
            consumer.accept(location);
        });
        if (!scheduled) {
            IrisLogging.warn("Could not schedule an Iris locator result for " + player.getName() + ".");
        }
        return scheduled;
    }

    static void teleportToCave(Player player, Location location, String message) {
        try {
            PaperLib.teleportAsync(player, location).whenComplete((teleported, error) -> {
                if (error != null) {
                    IrisLogging.reportError(error);
                }
                J.runEntity(player, () -> {
                    if (!player.isOnline()) {
                        return;
                    }
                    if (error != null || !Boolean.TRUE.equals(teleported)) {
                        ComponentMessenger.sendSection(player, "Could not teleport to " + message + ".");
                    } else {
                        ComponentMessenger.sendSection(player, IrisLanguage.text(BukkitRuntimeMessages.ENGINE_BUKKIT_OPS_TELEPORTING,
                                MessageArgument.untrusted("message", message)));
                    }
                });
            });
        } catch (Throwable error) {
            IrisLogging.reportError(error);
            ComponentMessenger.sendSection(player, "Could not teleport to " + message + ".");
        }
    }

    private static void teleportAsyncSafely(Player player, Location location) {
        if (player == null || location == null) {
            return;
        }

        if (invokeNativeTeleportAsync(player, location)) {
            return;
        }

        try {
            CompletableFuture<Boolean> teleportFuture = PaperLib.teleportAsync(player, location);
            if (teleportFuture != null) {
                teleportFuture.exceptionally(throwable -> {
                    IrisLogging.reportError(throwable);
                    return false;
                });
            }
        } catch (Throwable throwable) {
            IrisLogging.reportError(throwable);
        }
    }

    private static boolean invokeNativeTeleportAsync(Player player, Location location) {
        try {
            Method teleportAsyncMethod = player.getClass().getMethod("teleportAsync", Location.class);
            teleportAsyncMethod.invoke(player, location);
            return true;
        } catch (NoSuchMethodException ignored) {
            return false;
        } catch (Throwable throwable) {
            IrisLogging.reportError(throwable);
            return false;
        }
    }

    private static final class StaleRecords {
        private final Map<Identifier, Material> carriers = new HashMap<>();
        private int skipped;

        private boolean carrierReplaced(ExternalDataSVC service, Block block, Identifier record) {
            Material carrier = carriers.get(record);
            if (carrier == null) {
                carrier = carrierType(service, record);
                carriers.put(record, carrier);
            }
            Material live = block.getType();
            if (carrier == Material.AIR || live == carrier
                    || ((carrier == Material.FIRE || carrier == Material.SOUL_FIRE)
                    && (live == Material.AIR || live == Material.CAVE_AIR || live == Material.VOID_AIR))) {
                return false;
            }
            skipped++;
            return true;
        }

        private boolean tileReplaced(Block block, TileData tile) {
            if (tile.resolveMaterial() == null || tile.isApplicable(block.getBlockData())) {
                return false;
            }
            skipped++;
            return true;
        }

        private void report(String records, Chunk chunk) {
            if (skipped == 0) {
                return;
            }
            IrisLogging.debug("Skipped %d stale %s records at chunk %d,%d in %s",
                    skipped, records, chunk.getX(), chunk.getZ(), chunk.getWorld().getName());
        }

        private static Material carrierType(ExternalDataSVC service, Identifier record) {
            Optional<BlockData> resolved = service.getBlockData(record);
            if (resolved.isEmpty()) {
                return Material.AIR;
            }
            BlockData data = resolved.get();
            Material type = (data instanceof IrisCustomData custom ? custom.getBase() : data).getMaterial();
            return type == Material.CAVE_AIR || type == Material.VOID_AIR ? Material.AIR : type;
        }
    }
}
