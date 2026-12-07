package art.arcane.iris.platform.bukkit.nms;

import art.arcane.iris.world.task.Scheduler;
import art.arcane.volmlib.nativelib.terrain.TileWriteScheduler;
import org.bukkit.Location;

public enum BukkitTileWriteScheduler implements TileWriteScheduler {
    INSTANCE;

    @Override
    public boolean owns(Location location) {
        return Scheduler.isOwnedByCurrentRegion(location.getWorld(), location.getBlockX() >> 4, location.getBlockZ() >> 4);
    }

    @Override
    public boolean schedule(Location location, Runnable update) {
        return Scheduler.runAt(location, update);
    }
}
