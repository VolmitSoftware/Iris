package art.arcane.iris.generation.cave;

import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.volmlib.util.collection.KList;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Load references once per pack snapshot. The original JSON remains serializable without inlining the resolved profiles. */
public interface CaveHost {
    @Description("How the listed tunnel and cavern shapes combine with inherited shapes.")
    enum Mode {
        @Description("Keep the inherited shapes and add this list.")
        ADD,
        @Description("Drop the inherited shapes and use only this list.")
        REPLACE,
        @Description("Drop the inherited shapes and ignore this list.")
        DISABLE
    }

    KList<String> getCaves();
    Mode getCaveMode();
    Bindings getCaveBindings();
    void bindCaves(ResourceLoader<IrisCave> loader);

    record Bindings(IrisCaveProfile noise, List<IrisCave> shapes) {
        public static final Bindings EMPTY = new Bindings(null, List.of());

        public static Bindings resolve(List<String> keys, ResourceLoader<IrisCave> loader) {
            if (keys == null || keys.isEmpty() || loader == null) return EMPTY;
            IrisCaveProfile profile = null;
            List<IrisCave> shapes = new ArrayList<>();
            for (String key : new LinkedHashSet<>(keys)) {
                IrisCave cave = loader.load(key);
                if (cave == null || cave.isCompatExcluded()) continue;
                if (cave.noise() != null) profile = cave.noise();
                if (cave.shaped()) shapes.add(cave);
            }
            return new Bindings(profile, List.copyOf(shapes));
        }

        /** Every cave biome that the noise and the shapes paint with. */
        public Set<String> biomes() {
            Set<String> biomes = new LinkedHashSet<>();
            if (noise != null && noise.isEnabled()) biomes.add(noise.getBiome());
            shapes.forEach(shape -> biomes.addAll(shape.biomes()));
            biomes.remove("");
            return biomes;
        }
    }
}
