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

import art.arcane.iris.platform.bukkit.BukkitWorldBinding;
import art.arcane.iris.platform.bukkit.BukkitWorldGenerator;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.studio.StudioProjects;
import art.arcane.iris.studio.workspace.IrisProject;
import art.arcane.volmlib.util.bukkit.WorldIdentity;
import org.bukkit.World;

import java.util.function.Supplier;

/**
 * Tells which Bukkit worlds Iris generates, hands out their generators (including the generator of the open studio
 * project when Bukkit does not report it as the world's generator) and opens and closes their maintenance windows.
 */
public final class GeneratedWorlds {
    private static final GeneratedWorlds LIVE = new GeneratedWorlds(() -> IrisServices.getOrNull(StudioProjects.class));

    private final Supplier<StudioProjects> studioProjects;

    public GeneratedWorlds(Supplier<StudioProjects> studioProjects) {
        this.studioProjects = studioProjects;
    }

    /** The worlds as seen through whatever studio service the running process has registered. */
    public static GeneratedWorlds live() {
        return LIVE;
    }

    public boolean isIrisWorld(World world) {
        if (world == null) {
            return false;
        }

        if (world.getGenerator() instanceof PlatformChunkGenerator generator) {
            if (generator instanceof BukkitWorldGenerator bukkit) {
                bukkit.touch(world);
            }
            return true;
        }

        return false;
    }

    public boolean isIrisStudioWorld(World world) {
        return isIrisWorld(world) && access(world).isStudio();
    }

    public boolean isStudio(World world) {
        if (!isIrisWorld(world)) {
            return false;
        }

        PlatformChunkGenerator generator = access(world);
        return generator != null && generator.isStudio();
    }

    /** The Iris generator of the world, or null when Iris does not generate it. */
    public PlatformChunkGenerator access(World world) {
        if (world == null) {
            return null;
        }

        if (isIrisWorld(world)) {
            return (PlatformChunkGenerator) world.getGenerator();
        }

        return openStudioGeneratorFor(world);
    }

    /** Holds generation work off the world until a matching {@link #endMaintenance} closes the window. */
    public void beginMaintenance(World world, String reason, boolean bypassMantleStages) {
        if (world == null) {
            return;
        }
        WorldMaintenance.beginWorldMaintenance(WorldIdentity.serialize(world), reason, bypassMantleStages);
    }

    public void endMaintenance(World world, String reason, boolean bypassMantleStages) {
        if (world == null) {
            return;
        }
        WorldMaintenance.endWorldMaintenance(WorldIdentity.serialize(world), reason, bypassMantleStages);
    }

    public boolean isUnderMaintenance(World world) {
        return world != null && WorldMaintenance.isWorldMaintenanceActive(WorldIdentity.serialize(world));
    }

    public boolean isMaintenanceBypassingMantleStages(World world) {
        return world != null && WorldMaintenance.isWorldMaintenanceBypassingMantleStages(WorldIdentity.serialize(world));
    }

    private PlatformChunkGenerator openStudioGeneratorFor(World world) {
        StudioProjects studio = studioProjects.get();
        if (studio == null || !studio.isProjectOpen()) {
            return null;
        }

        IrisProject activeProject = studio.getActiveProject();
        if (activeProject == null || !(activeProject.getActiveProvider() instanceof PlatformChunkGenerator activeProvider)) {
            return null;
        }

        World activeWorld = BukkitWorldBinding.world(activeProvider.getTarget().getWorld());
        if (activeWorld == null || !WorldIdentity.key(activeWorld).equals(WorldIdentity.key(world))) {
            return null;
        }

        if (activeProvider instanceof BukkitWorldGenerator bukkit) {
            bukkit.touch(world);
        }
        return activeProvider;
    }
}
