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
 */package art.arcane.iris.world.entity;

import art.arcane.iris.generation.decoration.IrisSurface;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.platform.bukkit.BukkitWorldBinding;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.structure.placement.LootResolver;
import art.arcane.iris.world.entity.IrisEntitySpawn.SpawnContext;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.math.Vector3d;
import art.arcane.volmlib.util.matter.MatterMarker;
import art.arcane.volmlib.util.matter.slices.MarkerMatter;
import org.bukkit.Chunk;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.entity.Entity;

import java.util.Comparator;

/**
 * Places the entities of a pack {@link IrisEntitySpawn} entry into a Bukkit world: picks the positions, checks
 * the surface, light and room for each, then spawns through {@link BukkitEntities}.
 */
public class BukkitEntitySpawns {
    private static final int CAVE_COLUMN_ATTEMPTS = 8;
    private static final int CAVE_VERTICAL_ATTEMPTS = 128;

    public int spawn(IrisEntitySpawn entry, Engine gen, Chunk chunk, RNG rng, int remainingCapacity, SpawnContext context) {
        if (remainingCapacity <= 0) {
            return 0;
        }
        IrisEntity definition = entry.getRealEntity(gen);
        if (definition == null) {
            return 0;
        }
        long batchSeed = rng.getSeed();
        int count = Math.min(remainingCapacity, LootResolver.inclusive(rng, entry.getMinSpawns(), entry.getMaxSpawns()));
        IrisSpawnGroup group = context.spawner().getGroup();
        KList<IrisPosition> caveMarkers = null;
        if (context.initial() && group == IrisSpawnGroup.CAVE && !Scheduler.isFolia()) {
            caveMarkers = gen.getMantle().findMarkers(chunk.getX(), chunk.getZ(), MarkerMatter.CAVE_FLOOR);
            caveMarkers.sort(Comparator.comparingInt(IrisPosition::getX)
                    .thenComparingInt(IrisPosition::getY).thenComparingInt(IrisPosition::getZ));
        }
        int spawned = 0;
        for (int ordinal = 0; ordinal < count; ordinal++) {
            RNG attemptRng = EntitySpawnSeed.entity(batchSeed, ordinal);
            RNG positionRng = attemptRng.nextParallelRNG(0x632BE59BD9B4E019L);
            Location location;
            if (group == IrisSpawnGroup.CAVE) {
                location = caveMarkers == null
                        ? findCaveSpawnLocation(gen, chunk, positionRng, definition.getSurface())
                        : selectCaveSpawnLocation(caveMarkers, chunk.getWorld(), positionRng);
            } else {
                int x = (chunk.getX() << 4) + positionRng.i(16);
                int z = (chunk.getZ() << 4) + positionRng.i(16);
                World world = chunk.getWorld();
                int floor = world.getHighestBlockYAt(x, z, HeightMap.OCEAN_FLOOR);
                int top = world.getHighestBlockYAt(x, z, HeightMap.WORLD_SURFACE);
                Integer y = IrisEntitySpawn.selectSurfaceSpawnY(group, definition.getSurface(), floor, top, positionRng);
                location = y == null ? null : new Location(world, x, y, z);
            }
            if (location != null && lightAllowed(location, context)
                    && spawn100(entry, gen, location, attemptRng, false) != null) {
                spawned++;
            }
        }
        return spawned;
    }

    public int spawn(IrisEntitySpawn entry, Engine engine, Location candidate, RNG random, int remainingCapacity, SpawnContext context) {
        if (remainingCapacity <= 0) {
            return 0;
        }
        int count = Math.min(remainingCapacity, LootResolver.inclusive(random, entry.getMinSpawns(), entry.getMaxSpawns()));
        long batchSeed = random.getSeed();
        int spawned = 0;
        for (int ordinal = 0; ordinal < count; ordinal++) {
            if (lightAllowed(candidate, context)
                    && spawn100(entry, engine, candidate, EntitySpawnSeed.entity(batchSeed, ordinal), false) != null) {
                spawned++;
            }
        }
        return spawned;
    }

    public int spawn(IrisEntitySpawn entry, Engine gen, IrisPosition position, RNG rng, SpawnContext context) {
        long batchSeed = rng.getSeed();
        int count = LootResolver.inclusive(rng, entry.getMinSpawns(), entry.getMaxSpawns());
        if (count <= 0 || !BukkitWorldBinding.tryBind(gen.getWorld())) {
            return 0;
        }
        World world = BukkitWorldBinding.world(gen.getWorld());
        if (context.marker() != null && context.marker().shouldExhaust(EntitySpawnSeed.entity(batchSeed, -1))) {
            if (Scheduler.isFolia()) {
                Scheduler.runAsync(() -> gen.getMantle().getMantle().remove(position.getX(),
                        position.getY() - gen.getWorld().minHeight(), position.getZ(), MatterMarker.class));
            } else {
                gen.getMantle().getMantle().remove(position.getX(),
                        position.getY() - gen.getWorld().minHeight(), position.getZ(), MatterMarker.class);
            }
        }
        int spawned = 0;
        for (int ordinal = 0; ordinal < count; ordinal++) {
            Location location = BukkitPlatform.toLocation(position, world).add(0, 1, 0);
            if (lightAllowed(location, context)
                    && spawn100(entry, gen, location, EntitySpawnSeed.entity(batchSeed, ordinal), true) != null) {
                spawned++;
            }
        }
        return spawned;
    }

    private static boolean lightAllowed(Location location, SpawnContext context) {
        if (context.initial()) {
            return true;
        }
        IrisSpawner spawner = context.spawner();
        return spawner.getAllowedLightLevels().getMin() <= 0
                && spawner.getAllowedLightLevels().getMax() >= 15
                || spawner.getAllowedLightLevels().contains(location.getBlock().getLightLevel());
    }

    public Entity spawn(IrisEntitySpawn entry, Engine engine, Location at) {
        if (entry.getRealEntity(engine) == null) {
            return null;
        }
        RNG rng = EntitySpawnSeed.marker(engine.getSeedManager().getEntity(),
                at.getBlockX(), at.getBlockY(), at.getBlockZ());
        return LootResolver.oneIn(rng, entry.getRarity()) ? spawn100(entry, engine, at, rng, false) : null;
    }

    static Location findCaveSpawnLocation(Engine engine, Chunk chunk, RNG rng, IrisSurface surface) {
        if (Scheduler.isFolia()) {
            if (!Scheduler.isOwnedByCurrentRegion(chunk.getWorld(), chunk.getX(), chunk.getZ())) {
                return null;
            }
            return scanCaveColumns(chunk, rng, surface);
        }
        KList<IrisPosition> markers = engine.getMantle().findMarkers(chunk.getX(), chunk.getZ(), MarkerMatter.CAVE_FLOOR);
        return selectCaveSpawnLocation(markers, chunk.getWorld(), rng);
    }

    public Location findLiveCaveSpawnLocation(Chunk chunk, RNG rng, IrisSurface surface) {
        return scanCaveColumns(chunk, rng, surface);
    }

    private static Location scanCaveColumns(Chunk chunk, RNG rng, IrisSurface surface) {
        boolean fluid = surface.isFluid();
        World world = chunk.getWorld();
        int minimumY = world.getMinHeight() + 1;
        for (int attempt = 0; attempt < CAVE_COLUMN_ATTEMPTS; attempt++) {
            int localX = rng.i(1, 15);
            int localZ = rng.i(1, 15);
            int worldX = (chunk.getX() << 4) + localX;
            int worldZ = (chunk.getZ() << 4) + localZ;
            int maximumY = Math.min(world.getMaxHeight() - 3,
                    world.getHighestBlockYAt(worldX, worldZ, HeightMap.OCEAN_FLOOR) - 1);
            if (maximumY < minimumY) {
                continue;
            }
            int span = maximumY - minimumY + 1;
            int startY = LootResolver.inclusive(rng, minimumY, maximumY);
            int samples = Math.min(span, CAVE_VERTICAL_ATTEMPTS);
            for (int sample = 0; sample < samples; sample++) {
                int y = minimumY + Math.floorMod(startY - minimumY - sample, span);
                Block block = chunk.getBlock(localX, y, localZ);
                if (fluid ? surfaceMatches(surface, block) : isAir(block.getType())
                        && chunk.getBlock(localX, y - 1, localZ).isSolid()
                        && isAir(chunk.getBlock(localX, y + 1, localZ).getType())) {
                    return new Location(world, worldX, y, worldZ);
                }
            }
        }
        return null;
    }

    static Location selectCaveSpawnLocation(KList<IrisPosition> markers, World world, RNG rng) {
        IrisPosition marker = markers.getRandom(rng);
        return marker == null ? null : BukkitPlatform.toLocation(marker, world);
    }

    private static Entity spawn100(IrisEntitySpawn entry, Engine g, Location at, RNG rng, boolean ignoreSurfaces) {
        try {
            IrisEntity irisEntity = entry.getRealEntity(g);
            if (irisEntity == null) { // No entity
                IrisLogging.debug("      You are trying to spawn an entity that does not exist!");
                return null;
            }

            if (Scheduler.isFolia() && !Scheduler.isOwnedByCurrentRegion(at.getWorld(), at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
                return null;
            }
            IrisSurface surface = irisEntity.getSurface();
            boolean checkPosition = !ignoreSurfaces || surface.isFluid();
            if (checkPosition && !surfaceMatches(surface, at.clone().subtract(0, surface.isFluid() ? 0 : 1, 0).getBlock())) {
                return null;
            }

            Vector3d boundingBox = BukkitPlatform.entityBoundingBox(BukkitEntities.bukkitType(irisEntity));
            if (checkPosition && boundingBox != null) {
                boolean isClearForSpawn = isAreaClearForSpawn(at, boundingBox, surface);
                if (!isClearForSpawn) {
                    return null;
                }
            }

            Entity e = BukkitEntities.spawn(irisEntity, g, at.clone().add(0.5, surface.isFluid() ? 0.5 : 0, 0.5), rng);
            if (e != null) {
                IrisLogging.debug("Spawned " + LegacyChatColor.DARK_AQUA + "Entity<" + entry.getEntity() + "> " + LegacyChatColor.GREEN + e.getType() + LegacyChatColor.LIGHT_PURPLE + " @ " + LegacyChatColor.GRAY + e.getLocation().getX() + ", " + e.getLocation().getY() + ", " + e.getLocation().getZ());
            }

            return e;
        } catch (Exception e) {
            IrisLogging.reportError(e);
            IrisLogging.error("      Failed to retrieve real entity @ " + at + " (entity: " + entry.getEntity() + ")");
            return null;
        }
    }

    /**
     * Whether the block is a surface the given spawn surface accepts.
     */
    public static boolean surfaceMatches(IrisSurface surface, Block state) {
        Material type = state.getType();
        if (state.isSolid()) {
            return surface == IrisSurface.LAND || surface == IrisSurface.OVERWORLD || (surface == IrisSurface.ANIMAL
                    && (type == Material.GRASS_BLOCK || type == Material.DIRT
                    || type == Material.DIRT_PATH || type == Material.COARSE_DIRT
                    || type == Material.ROOTED_DIRT || type == Material.PODZOL
                    || type == Material.MYCELIUM || type == Material.SNOW_BLOCK));
        }
        if (type == Material.LAVA) return surface == IrisSurface.LAVA;
        if (type == Material.WATER || type == Material.SEAGRASS
                || type == Material.TALL_SEAGRASS || type == Material.KELP_PLANT
                || type == Material.KELP ||
                (state.getBlockData() instanceof Waterlogged waterlogged && waterlogged.isWaterlogged()))
            return surface == IrisSurface.WATER || surface == IrisSurface.OVERWORLD;

        return false;
    }

    private static boolean isAir(Material material) {
        return material == Material.AIR || material == Material.CAVE_AIR || material == Material.VOID_AIR;
    }

    private static boolean isAreaClearForSpawn(Location center, Vector3d boundingBox, IrisSurface surface) {
        World world = center.getWorld();
        boolean fluid = surface.isFluid();
        int startX = (int) Math.floor(center.getX() + 0.5 - boundingBox.x / 2);
        int endX = (int) Math.floor(Math.nextDown(center.getX() + 0.5 + boundingBox.x / 2));
        double baseY = center.getY() + (fluid ? 0.5 : 0);
        int startY = (int) Math.floor(baseY);
        int endY = (int) Math.floor(Math.nextDown(baseY + boundingBox.y));
        int startZ = (int) Math.floor(center.getZ() + 0.5 - boundingBox.z / 2);
        int endZ = (int) Math.floor(Math.nextDown(center.getZ() + 0.5 + boundingBox.z / 2));

        if (startY < world.getMinHeight() || endY >= world.getMaxHeight()) {
            return false;
        }
        if (Scheduler.isFolia()) {
            for (int chunkX = startX >> 4; chunkX <= endX >> 4; chunkX++) {
                for (int chunkZ = startZ >> 4; chunkZ <= endZ >> 4; chunkZ++) {
                    if (!Scheduler.isOwnedByCurrentRegion(world, chunkX, chunkZ)) {
                        return false;
                    }
                }
            }
        }
        for (int x = startX; x <= endX; x++) {
            for (int y = startY; y <= endY; y++) {
                for (int z = startZ; z <= endZ; z++) {
                    if (fluid ? !surfaceMatches(surface, world.getBlockAt(x, y, z))
                            : !isAir(world.getBlockAt(x, y, z).getType())) {
                        return false;
                    }
                }
            }
        }
        return true;
    }
}
