package art.arcane.iris.command.specialhandlers;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.volmlib.util.collection.KList;

import java.util.HashSet;

public final class SubterrainBiomeHandler extends ReachableBiomeHandler {
    @Override
    protected boolean underground() {
        return true;
    }

    @Override
    public KList<IrisBiome> getPossibilities() {
        var active = engine();
        if (active == null || !active.getDimension().allowsSubterrainFeatures()) return new KList<>();
        var rooms = new HashSet<String>();
        for (var feature : active.getDimension().getSubterrainFeatures()) {
            if (feature.isEnabled()) rooms.add(feature.getBiome());
        }
        var options = new KList<>(active.getAllBiomes());
        options.removeIf(biome -> !rooms.contains(biome.getLoadKey()));
        return options;
    }
}
