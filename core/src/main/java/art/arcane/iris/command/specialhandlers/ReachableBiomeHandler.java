package art.arcane.iris.command.specialhandlers;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.locator.CaveCatalog;
import art.arcane.iris.world.history.GenerationFindCatalog;
import art.arcane.volmlib.util.director.exceptions.DirectorParsingException;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.volmlib.util.collection.KList;

public class ReachableBiomeHandler extends RegistrantHandler<IrisBiome> {
    public ReachableBiomeHandler() {
        super(IrisBiome.class, true);
    }

    @Override
    public KList<IrisBiome> getPossibilities() {
        Engine activeEngine = engine();
        return activeEngine == null
                ? super.getPossibilities()
                : CaveCatalog.biomes(activeEngine, underground());
    }

    protected boolean underground() {
        return false;
    }

    @Override
    public IrisBiome parse(String in, boolean force) throws DirectorParsingException {
        var options = getPossibilities();
        String key = CaveCatalog.resolve(options.stream().map(IrisBiome::getLoadKey).toList(), in);
        if (key != null) {
            for (var biome : options) if (key.equals(biome.getLoadKey())) return biome;
        }
        // Preserve exact old commands without mixing underground suggestions into the surface list.
        if (!underground() && engine() != null) {
            var previous = GenerationFindCatalog.biome(engine(), in);
            if (previous != null) return previous;
        }
        throw new DirectorParsingException("Unknown or ambiguous biome. Use the full biome key from tab completion.");
    }

    @Override
    public String getRandomDefault() {
        return "biome";
    }
}
