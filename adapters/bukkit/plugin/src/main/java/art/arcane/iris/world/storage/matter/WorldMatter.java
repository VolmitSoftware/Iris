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

package art.arcane.iris.world.storage.matter;

import art.arcane.iris.generation.block.BukkitTiles;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.data.Cuboid;
import art.arcane.volmlib.util.matter.IrisMatter;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterEntity;
import art.arcane.volmlib.util.matter.MatterEntityGroup;
import art.arcane.volmlib.util.matter.MatterSlice;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.util.BoundingBox;

public class WorldMatter {
    public static void placeMatter(Matter matter, Location at) {
        IrisMatterSupport.ensureRegistered();
        if (matter.hasSlice(BlockData.class)) {
            matter.slice(BlockData.class).writeInto(at);
        }

        if (matter.hasSlice(MatterEntityGroup.class)) {
            placeEntities(matter.slice(MatterEntityGroup.class), at);
        }

        if (matter.hasSlice(TileWrapper.class)) {
            placeTiles(matter.slice(TileWrapper.class), at);
        }
    }

    public static Matter createMatter(String author, Location a, Location b) {
        IrisMatterSupport.ensureRegistered();
        Cuboid c = new Cuboid(a, b);
        Matter s = new IrisMatter(c.getSizeX(), c.getSizeY(), c.getSizeZ());
        IrisLogging.info(s.getWidth() + " " + s.getHeight() + " " + s.getDepth());
        s.getHeader().setAuthor(author);
        s.slice(BlockData.class).readFrom(c.getLowerNE());
        captureEntities(s.slice(MatterEntityGroup.class), c.getLowerNE());
        captureTiles(s.slice(TileWrapper.class), c.getLowerNE());
        s.trimSlices();

        return s;
    }

    private static void placeEntities(MatterSlice<MatterEntityGroup> entities, Location at) {
        World world = at.getWorld();
        entities.iterateSync((x, y, z, group) -> {
            for (MatterEntity entity : group.getEntities()) {
                Location realPosition = new Location(world, x + at.getBlockX() + entity.getXOff(),
                        y + at.getBlockY() + entity.getYOff(), z + at.getBlockZ() + entity.getZOff());
                INMS.get().deserializeEntity(entity.getEntityData(), realPosition);
            }
        });
    }

    private static void placeTiles(MatterSlice<TileWrapper> tiles, Location at) {
        World world = at.getWorld();
        tiles.iterateSync((x, y, z, tile) -> {
            int worldX = x + at.getBlockX();
            int worldY = y + at.getBlockY();
            int worldZ = z + at.getBlockZ();
            BukkitTiles.applyToTileState(world.getBlockAt(new Location(world, worldX, worldY, worldZ)), tile.getData());
        });
    }

    /**
     * Asks the world for the entities in the slice's box once and groups them by block, instead of asking at every
     * block position.
     */
    private static void captureEntities(MatterSlice<MatterEntityGroup> entities, Location from) {
        World world = from.getWorld();
        int x = from.getBlockX();
        int y = from.getBlockY();
        int z = from.getBlockZ();
        KMap<IrisPosition, KList<Entity>> entitiesByBlock = new KMap<>();
        BoundingBox box = new BoundingBox(x, y, z, x + entities.getWidth(), y + entities.getHeight(), z + entities.getHeight());
        for (Entity entity : world.getNearbyEntities(box)) {
            entitiesByBlock.computeIfAbsent(BukkitPlatform.positionOf(entity.getLocation()), k -> new KList<>()).add(entity);
        }

        for (IrisPosition position : entitiesByBlock.keySet()) {
            entities.set(position.getX() - x, position.getY() - y, position.getZ() - z, entityGroup(entitiesByBlock.get(position)));
        }
    }

    private static MatterEntityGroup entityGroup(KList<Entity> entities) {
        MatterEntityGroup group = new MatterEntityGroup();
        for (Entity entity : entities) {
            group.getEntities().add(new MatterEntity(
                    Math.abs(entity.getLocation().getX()) - Math.abs(entity.getLocation().getBlockX()),
                    Math.abs(entity.getLocation().getY()) - Math.abs(entity.getLocation().getBlockY()),
                    Math.abs(entity.getLocation().getZ()) - Math.abs(entity.getLocation().getBlockZ()),
                    INMS.get().serializeEntity(entity)
            ));
        }
        return group;
    }

    private static void captureTiles(MatterSlice<TileWrapper> tiles, Location from) {
        World world = from.getWorld();
        int x = from.getBlockX();
        int y = from.getBlockY();
        int z = from.getBlockZ();
        for (int i = x; i < x + tiles.getWidth(); i++) {
            for (int j = y; j < y + tiles.getHeight(); j++) {
                for (int k = z; k < z + tiles.getDepth(); k++) {
                    tiles.set(i - x, j - y, k - z, new TileWrapper(BukkitTiles.capture(world.getBlockAt(new Location(world, i, j, k)), false)));
                }
            }
        }
    }
}
