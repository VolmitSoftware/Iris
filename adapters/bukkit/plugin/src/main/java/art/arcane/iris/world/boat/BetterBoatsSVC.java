package art.arcane.iris.world.boat;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.configuration.IrisSettings.IrisSettingsBetterBoats;
import art.arcane.iris.platform.bukkit.plugin.IrisService;
import art.arcane.iris.world.IrisToolbelt;
import art.arcane.volmlib.nativelib.NativeAdapters;
import art.arcane.volmlib.nativelib.entity.BoatAccess;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.vehicle.VehicleUpdateEvent;
import org.bukkit.util.Vector;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class BetterBoatsSVC implements IrisService {
    private static final int MILLIS_PER_TICK = 50;

    private final Map<UUID, BoatRide> rides = new ConcurrentHashMap<>();
    private volatile BoatAccess boats;

    @Override
    public void onEnable() {
        boats = NativeAdapters.find(BoatAccess.class).orElse(null);
    }

    @Override
    public void onDisable() {
        rides.clear();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void on(VehicleUpdateEvent event) {
        IrisSettingsBetterBoats settings = IrisSettings.get().getBetterBoats();
        if (!settings.isEnabled()) {
            if (!rides.isEmpty()) {
                rides.clear();
            }
            return;
        }
        if (!(event.getVehicle() instanceof Boat boat)) {
            return;
        }
        List<Entity> passengers = boat.getPassengers();
        if ((settings.isPlayersOnly() && passengers.stream().noneMatch(Player.class::isInstance))
                || (settings.isIrisWorldsOnly() && !IrisToolbelt.isIrisWorld(boat.getWorld()))) {
            rides.remove(boat.getUniqueId());
            return;
        }
        Player driver = !passengers.isEmpty() && passengers.getFirst() instanceof Player player ? player : null;
        BoatFrame frame = frame(boat, driver);
        if (frame == null) {
            return;
        }
        BoatRide ride = rides.computeIfAbsent(boat.getUniqueId(), id -> new BoatRide());
        BoatImpulse impulse = ride.tick(frame, new BukkitBoatTerrain(boat.getWorld()), settings);
        if (impulse != null) {
            push(boat, driver, impulse);
        }
        if (ride.ejects(settings)) {
            boat.eject();
        } else if (ride.submergedTicks() > 0 && boats != null) {
            boats.keepRiders(boat);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void on(EntityRemoveEvent event) {
        if (event.getEntity() instanceof Boat) {
            rides.remove(event.getEntity().getUniqueId());
        }
    }

    /** The driver's client owns the boat's movement, so a driven boat is pushed there rather than on the server. */
    private void push(Boat boat, Player driver, BoatImpulse impulse) {
        if (driver == null || boats == null
                || !boats.push(boat, driver, impulse.x(), impulse.y(), impulse.z())) {
            boat.setVelocity(new Vector(impulse.x(), impulse.y(), impulse.z()));
        }
    }

    private static BoatFrame frame(Boat boat, Player driver) {
        BoatState state = switch (boat.getStatus()) {
            case IN_WATER -> BoatState.IN_WATER;
            case UNDER_WATER -> BoatState.UNDER_WATER;
            case UNDER_FLOWING_WATER -> BoatState.UNDER_FLOWING_WATER;
            case ON_LAND -> BoatState.ON_LAND;
            case IN_AIR -> BoatState.IN_AIR;
            default -> null;
        };
        if (state == null) {
            return null;
        }
        Input input = driver == null ? null : driver.getCurrentInput();
        Location location = boat.getLocation();
        return new BoatFrame(location.getX(), location.getY(), location.getZ(), boat.getWidth(), boat.getHeight(),
                location.getYaw(), state,
                input == null || input.isForward() == input.isBackward() ? 0 : input.isForward() ? 1 : -1,
                input != null && input.isJump(),
                driver == null ? 0 : driver.getPing() / MILLIS_PER_TICK);
    }
}
