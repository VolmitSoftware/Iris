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

package art.arcane.iris.world.tree;

import art.arcane.iris.integration.ExternalDataService;

import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.world.GeneratedWorlds;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineLifecycleTasks;
import art.arcane.iris.generation.decoration.tree.TreeBlockMaterial;
import art.arcane.iris.structure.object.IObjectPlacer;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.decoration.tree.IrisTreeModes;
import art.arcane.iris.generation.decoration.tree.IrisTreeSize;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.platform.bukkit.BukkitBlockState;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.data.Cuboid;
import art.arcane.iris.generation.block.IrisCustomData;
import art.arcane.volmlib.util.math.BlockPosition;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.iris.platform.bukkit.plugin.IrisService;
import art.arcane.iris.world.task.RegionScheduler;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.TreeType;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Sapling;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.world.StructureGrowEvent;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;

public class TreeService implements IrisService {
    // Re-entrancy guard for the synthetic StructureGrowEvent this service fires from inside
    // its own handler. callEvent dispatches inline on the calling thread, so a ThreadLocal
    // is exact; a shared boolean let one region's growth suppress another's on Folia.
    private static final ThreadLocal<Boolean> REENTRANT = ThreadLocal.withInitial(() -> false);
    private final RegionScheduler scheduler;
    private final ExternalDataService externalData;
    private final GeneratedWorlds worlds;

    public TreeService(RegionScheduler scheduler, ExternalDataService externalData, GeneratedWorlds worlds) {
        this.worlds = worlds;
        this.scheduler = scheduler;
        this.externalData = externalData;
    }

    @Override
    public void onEnable() {

    }

    @Override
    public void onDisable() {

    }

    /**
     * This function does the following
     * <br>1. Is the sapling growing in an Iris world? No -> exit</br>
     * <br>2. Is the Iris world accessible? No -> exit</br>
     * <br>3. Is the sapling overwriting setting on in that dimension? No -> exit</br>
     * <br>4. Check biome, region and dimension for overrides for that sapling type -> Found -> use</br>
     * <br>5. Exit if none are found, cancel event if one or more are.</br>
     *
     * @param event Checks the given event for sapling overrides
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void on(StructureGrowEvent event) {
        if (REENTRANT.get() || event.isCancelled()) {
            return;
        }
        IrisLogging.debug(this.getClass().getName() + " received a structure grow event");

        if (!worlds.isIrisWorld(event.getWorld())) {
            IrisLogging.debug(this.getClass().getName() + " passed grow event off to vanilla since not an Iris world");
            return;
        }

        PlatformChunkGenerator worldAccess = worlds.access(event.getWorld());
        if (worldAccess == null) {
            IrisLogging.debug(this.getClass().getName() + " passed it off to vanilla because could not get IrisAccess for this world");
            IrisLogging.reportError(new NullPointerException(event.getWorld().getName() + " could not be accessed despite being an Iris world"));
            return;
        }

        Engine engine = worldAccess.getEngine();

        if (engine == null) {
            IrisLogging.debug(this.getClass().getName() + " passed it off to vanilla because could not get Engine for this world");
            IrisLogging.reportError(new NullPointerException(event.getWorld().getName() + " could not be accessed despite being an Iris world"));
            return;
        }

        if (!EngineLifecycleTasks.run(engine, "bukkit_tree_grow",
                () -> growTree(event, worldAccess, engine))) {
            event.setCancelled(true);
        }
    }

    private void growTree(StructureGrowEvent event, PlatformChunkGenerator worldAccess, Engine engine) {
        IrisDimension dimension = engine.getDimension();

        if (dimension == null) {
            IrisLogging.debug(this.getClass().getName() + " passed it off to vanilla because could not get Dimension for this world");
            IrisLogging.reportError(new NullPointerException(event.getWorld().getName() + " could not be accessed despite being an Iris world"));
            return;
        }

        if (!dimension.getTreeSettings().isEnabled()) {
            IrisLogging.debug(this.getClass().getName() + " cancelled because tree overrides are disabled");
            return;
        }

        BlockData first = event.getLocation().getBlock().getBlockData().clone();
        Cuboid saplingPlane = getSaplings(event.getLocation(), blockData -> blockData instanceof Sapling && blockData.getMaterial().equals(first.getMaterial()), event.getWorld());

        IrisLogging.debug("Sapling grew @ " + event.getLocation() + " for " + event.getSpecies().name() + " usedBoneMeal is " + event.isFromBonemeal());
        IrisLogging.debug("Sapling plane is: " + saplingPlane.getSizeX() + " by " + saplingPlane.getSizeZ());
        IrisObjectPlacement placement = getObjectPlacement(worldAccess, event.getLocation(), event.getSpecies(), new IrisTreeSize(1, 1));

        if (placement == null) {
            IrisLogging.debug(this.getClass().getName() + " had options but did not manage to find objectPlacements for them");
            return;
        }

        KList<String> pool = placement.compatPlace(worldAccess.getData());

        if (pool.isEmpty()) {
            IrisLogging.debug("Tree placement has no object available on this Minecraft version");
            return;
        }

        IrisObject object = placement.scaleObject(RNG.r,
                worldAccess.getData().getObjectLoader().load(pool.getRandom(RNG.r)), dimension);

        if (object == null) {
            return;
        }
        String treeMarker = object.getLoadKey() + "@" + ThreadLocalRandom.current().nextInt(Integer.MAX_VALUE);
        List<BlockState> blockStateList = new KList<>();
        KMap<Location, BlockData> dataCache = new KMap<>();
        IObjectPlacer placer = new SaplingGrowthPlacer(event.getWorld(), engine, blockStateList, dataCache);

        object.place(
                saplingPlane.getCenter().getBlockX(),
                (saplingPlane.getCenter().getBlockY() + object.getH() / 2),
                saplingPlane.getCenter().getBlockZ(),
                placer,
                placement,
                RNG.r,
                Objects.requireNonNull(worldAccess).getData()
        );

        event.setCancelled(true);
        if (blockStateList.isEmpty()) {
            IrisLogging.debug("Tree placement " + object.getLoadKey() + " placed nothing at " + event.getLocation() + "; the sapling stays");
            return;
        }
        saplingPlane.forEach(block -> block.setType(Material.AIR));

        Runnable growTask = () -> {

            StructureGrowEvent iGrow = new StructureGrowEvent(event.getLocation(), event.getSpecies(), event.isFromBonemeal(), event.getPlayer(), blockStateList);
            REENTRANT.set(true);
            try {
                Bukkit.getServer().getPluginManager().callEvent(iGrow);
            } finally {
                REENTRANT.set(false);
            }

            if (!iGrow.isCancelled()) {
                for (BlockState state : iGrow.getBlocks()) {
                    Location l = state.getLocation();

                    BlockData d = dataCache.get(l);
                    if (d == null) continue;
                    Block block = l.getBlock();

                    if (d instanceof IrisCustomData data) {
                        block.setBlockData(data.getBase(), false);
                        externalData.processUpdate(engine, block, data.getCustom());
                    } else block.setBlockData(d, false);
                    int mantleY = block.getY() - event.getWorld().getMinHeight();
                    // Lease-gated: the grow task can land after the engine started closing, and
                    // an unleased mantle write would race the region flush.
                    EngineLifecycleTasks.run(engine, "tree_grow_mantle", () -> {
                        engine.getMantle().getMantle().set(block.getX(), mantleY, block.getZ(), treeMarker);
                        engine.getMantle().getMantle().set(
                                block.getX(),
                                mantleY,
                                block.getZ(),
                                TreeBlockMaterial.of(block.getBlockData().getAsString())
                        );
                    });
                }
            }
        };
        if (!scheduler.runAt(event.getLocation(), growTask) && !scheduler.isFolia()) {
            scheduler.runOnServerThread(growTask);
        }
    }

    static int worldFluidHeight(Engine engine) {
        return engine.getMinHeight() + engine.getDimension().getFluidHeight();
    }

    /**
     * Finds a single object placement (which may contain more than one object) for the requirements species, location &
     * size
     *
     * @param worldAccess The world to access (check for biome, region, dimension, etc)
     * @param location    The location of the growth event (For biome/region finding)
     * @param type        The bukkit TreeType to match
     * @param size        The size of the sapling area
     * @return An object placement which contains the matched tree, or null if none were found / it's disabled.
     */
    private IrisObjectPlacement getObjectPlacement(PlatformChunkGenerator worldAccess, Location location, TreeType type, IrisTreeSize size) {

        KList<IrisObjectPlacement> placements = new KList<>();
        boolean isUseAll = worldAccess.getEngine().getDimension().getTreeSettings().getMode().equals(IrisTreeModes.ALL);

        // Retrieve objectPlacements of type `species` from biome
        IrisBiome biome = worldAccess.getEngine().getBiome(location.getBlockX(), location.getBlockY()-worldAccess.getTarget().getWorld().minHeight(), location.getBlockZ());
        placements.addAll(matchObjectPlacements(biome.getObjects(), size, type, worldAccess.getData()));

        // Add more or find any in the region
        if (isUseAll || placements.isEmpty()) {
            IrisRegion region = worldAccess.getEngine().getRegion(
                    location.getBlockX(),
                    location.getBlockY() - worldAccess.getTarget().getWorld().minHeight(),
                    location.getBlockZ());
            placements.addAll(matchObjectPlacements(region.getObjects(), size, type, worldAccess.getData()));
        }

        // Check if no matches were found, return a random one if they are
        return placements.isNotEmpty() ? placements.getRandom() : null;
    }

    /**
     * Filters out mismatches and returns matches
     *
     * @param objects The object placements to check
     * @param size    The size of the sapling area to filter with
     * @param type    The type of the tree to filter with
     * @param data    The pack, for the version-content gate
     * @return A list of objectPlacements that matched. May be empty.
     */
    private KList<IrisObjectPlacement> matchObjectPlacements(KList<IrisObjectPlacement> objects, IrisTreeSize size, TreeType type, IrisData data) {

        KList<IrisObjectPlacement> p = new KList<>();
        String treeType = type == null ? null : type.name();

        for (IrisObjectPlacement i : objects) {
            if (i.matches(size, treeType) && !i.isCompatExcluded(data)) {
                p.add(i);
            }
        }

        return p;
    }

    /**
     * Get the Cuboid of sapling sizes at a location & blockData predicate
     *
     * @param at    this location
     * @param valid with this blockData predicate
     * @param world the world to check in
     * @return A cuboid containing only saplings
     */
    public Cuboid getSaplings(Location at, Predicate<BlockData> valid, World world) {
        KList<BlockPosition> blockPositions = new KList<>();
        grow(at.getWorld(), new BlockPosition(at.getBlockX(), at.getBlockY(), at.getBlockZ()), valid, blockPositions);
        if (blockPositions.isEmpty()) {
            // No matching saplings (e.g. a giant-mushroom grow event): a 1x1 plane at the
            // event location, never the MIN/MAX sentinel cuboid below.
            return new Cuboid(at, at);
        }
        BlockPosition a = new BlockPosition(Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE);
        BlockPosition b = new BlockPosition(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE);

        // Maximise the block position in x and z to get max cuboid bounds
        for (BlockPosition blockPosition : blockPositions) {
            a.max(blockPosition);
            b.min(blockPosition);
        }

        IrisLogging.debug("Blocks: " + blockPositions.size());
        IrisLogging.debug("Min: " + a + " Max: " + b);

        // Create a cuboid with the size calculated before
        Cuboid cuboid = new Cuboid(a.toBlock(world).getLocation(), b.toBlock(world).getLocation());
        boolean cuboidIsValid = true;

        // Loop while the cuboid is larger than 2
        while (Math.min(cuboid.getSizeX(), cuboid.getSizeZ()) > 0) {
            checking:
            for (int i = cuboid.getLowerX(); i < cuboid.getUpperX(); i++) {
                for (int j = cuboid.getLowerY(); j < cuboid.getUpperY(); j++) {
                    for (int k = cuboid.getLowerZ(); k < cuboid.getUpperZ(); k++) {
                        if (!blockPositions.contains(new BlockPosition(i, j, k))) {
                            cuboidIsValid = false;
                            break checking;
                        }
                    }
                }
            }

            // Return this cuboid if it's valid
            if (cuboidIsValid) {
                return cuboid;
            }

            // Inset the cuboid and try again (revalidate)
            cuboid = cuboid.inset(Cuboid.CuboidDirection.Horizontal, 1);
            cuboidIsValid = true;
        }

        return new Cuboid(at, at);
    }

    /**
     * Grows the blockPosition list by means of checking neighbours in
     *
     * @param world  the world to check in
     * @param center the location of this position
     * @param valid  validation on blockData to check block with
     * @param l      list of block positions to add new neighbors too
     */
    private void grow(World world, BlockPosition center, Predicate<BlockData> valid, KList<BlockPosition> l) {
        // Make sure size is less than 50, the block to check isn't already in, and make sure the blockData still matches
        if (l.size() <= 50 && !l.contains(center) && valid.test(center.toBlock(world).getBlockData())) {
            l.add(center);
            grow(world, center.add(1, 0, 0), valid, l);
            grow(world, center.add(-1, 0, 0), valid, l);
            grow(world, center.add(0, 0, 1), valid, l);
            grow(world, center.add(0, 0, -1), valid, l);
        }
    }

    private static final class SaplingGrowthPlacer implements IObjectPlacer {
        private final World world;
        private final Engine engine;
        private final List<BlockState> placedStates;
        private final KMap<Location, BlockData> placedData;

        private SaplingGrowthPlacer(World world, Engine engine, List<BlockState> placedStates, KMap<Location, BlockData> placedData) {
            this.world = world;
            this.engine = engine;
            this.placedStates = placedStates;
            this.placedData = placedData;
        }

        @Override
        public int getHighest(int x, int z, IrisData data) {
            return world.getHighestBlockYAt(x, z);
        }

        @Override
        public int getHighest(int x, int z, IrisData data, boolean ignoreFluid) {
            return world.getHighestBlockYAt(x, z, ignoreFluid ? HeightMap.OCEAN_FLOOR : HeightMap.WORLD_SURFACE);
        }

        @Override
        public void set(int x, int y, int z, NativeBlockState s) {
            BlockData d = (BlockData) s.nativeHandle();
            Block b = world.getBlockAt(x, y, z);
            // Listeners get the post-growth tree, per the StructureGrowEvent contract;
            // a fresh snapshot here handed every plugin an all-air "tree".
            BlockState state = b.getState();
            if (d instanceof IrisCustomData data)
                state.setBlockData(data.getBase());
            else state.setBlockData(d);
            placedStates.add(state);
            placedData.put(new Location(world, x, y, z), d);
        }

        @Override
        public NativeBlockState get(int x, int y, int z) {
            return BukkitBlockState.of(world.getBlockAt(x, y, z).getBlockData());
        }

        @Override
        public boolean isPreventingDecay() {
            return true;
        }

        @Override
        public boolean isCarved(int x, int y, int z) {
            return false;
        }

        @Override
        public boolean isSurfaceSolid(int x, int y, int z) {
            return world.getBlockAt(x, y, z).getType().isSolid();
        }

        @Override
        public boolean isSolid(int x, int y, int z) {
            return world.getBlockAt(x, y, z).getBlockData().getMaterial().isSolid();
        }

        @Override
        public boolean isUnderwater(int x, int z) {
            return false;
        }

        @Override
        public int getFluidHeight() {
            return worldFluidHeight(engine);
        }

        @Override
        public boolean isDebugSmartBore() {
            return false;
        }

        @Override
        public void setTile(int xx, int yy, int zz, TileData tile) {

        }

        @Override
        public <T> void setData(int xx, int yy, int zz, T data) {

        }

        @Override
        public <T> T getData(int xx, int yy, int zz, Class<T> t) {
            return null;
        }

        @Override
        public Engine getEngine() {
            return engine;
        }
    }
}
