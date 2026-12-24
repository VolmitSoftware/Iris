package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeGeneratorLink;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.volmlib.util.collection.KList;

import java.util.List;

/** A biome's link to a generator object that no pack holds. */
final class FixedLink extends IrisBiomeGeneratorLink {
    private final transient IrisGenerator generator;

    FixedLink(IrisGenerator generator, int min, int max) {
        this.generator = generator;
        setGenerator(generator.getLoadKey());
        setMin(min);
        setMax(max);
    }

    @Override
    public IrisGenerator getCachedGenerator(DataProvider provider) {
        return generator;
    }

    static IrisBiome biome(FixedLink... links) {
        return new IrisBiome().setGenerators(new KList<>(List.of(links)));
    }
}
