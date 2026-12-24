package art.arcane.iris.modded.service;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.configuration.IrisSettings.IrisSettingsBetterBoats;
import art.arcane.iris.modded.IrisModdedChunkGenerator;
import art.arcane.iris.world.boat.BoatFrame;
import art.arcane.iris.world.boat.BoatImpulse;
import art.arcane.iris.world.boat.BoatRide;
import art.arcane.iris.world.boat.BoatState;
import art.arcane.iris.world.boat.BoatTerrain;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeBoat;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedServer;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeWorldGenerators;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class ModdedBetterBoatsService implements ModdedTickableService {
    private final Map<UUID, BoatRide> rides = new HashMap<>();
    private final Set<UUID> ticked = new HashSet<>();

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
        rides.clear();
    }

    @Override
    public void onServerTick(NativeModdedServer server) {
        IrisSettingsBetterBoats settings = IrisSettings.get().getBetterBoats();
        if (!settings.isEnabled()) {
            rides.clear();
            return;
        }
        if (settings.isPlayersOnly()) {
            server.forEachPlayer(player -> tick(NativeBoat.riddenBy(player), settings));
        } else {
            server.forEachLiveWorld(world -> NativeBoat.forEachLoaded(world, boat -> tick(boat, settings)));
        }
        rides.keySet().retainAll(ticked);
        ticked.clear();
    }

    private void tick(NativeBoat boat, IrisSettingsBetterBoats settings) {
        if (boat == null || boat.status() == null
                || (settings.isIrisWorldsOnly()
                && NativeWorldGenerators.find(boat.world(), IrisModdedChunkGenerator.class) == null)
                || !ticked.add(boat.id())) {
            return;
        }
        BoatFrame frame = new BoatFrame(boat.x(), boat.y(), boat.z(), boat.width(), boat.height(), boat.yaw(),
                BoatState.valueOf(boat.status()), boat.steering(), boat.jumping(), boat.latencyTicks());
        BoatRide ride = rides.computeIfAbsent(boat.id(), id -> new BoatRide());
        BoatImpulse impulse = ride.tick(frame, new Terrain(boat), settings);
        if (impulse != null) {
            boat.push(impulse.x(), impulse.y(), impulse.z());
        }
        if (ride.ejects(settings)) {
            boat.ejectRiders();
        } else if (ride.submergedTicks() > 0) {
            boat.holdRiders();
        }
    }

    private record Terrain(NativeBoat boat) implements BoatTerrain {
        @Override
        public List<Box> collision(int x, int y, int z) {
            List<Box> boxes = new ArrayList<>(1);
            boat.collision(x, y, z, (minX, minY, minZ, maxX, maxY, maxZ) ->
                    boxes.add(new Box(minX, minY, minZ, maxX, maxY, maxZ)));
            return boxes;
        }

        @Override
        public double waterHeight(int x, int y, int z) {
            return boat.waterHeight(x, y, z);
        }

        @Override
        public boolean matches(int x, int y, int z, List<String> blocks) {
            return boat.matches(x, y, z, blocks);
        }
    }
}
