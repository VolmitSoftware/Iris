package art.arcane.iris.pack.datapack.export.compile.cave;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cave.CaveHost;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.datapack.export.compile.biome.BiomeCodes;
import art.arcane.iris.pack.datapack.export.ir.ClimateLayout;
import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.pack.datapack.export.ir.ExportLimit;
import art.arcane.iris.pack.loading.IrisData;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/** What the export leaves out of caves: tunnels, caverns, the biomes that caves paint and the noise caves of the surface. */
final class CaveLimits {
    private final IrisData data;
    private final IrisCaveProfile everywhere;
    private final List<ExportDiagnostic> shapes = new ArrayList<>();
    private final List<ExportDiagnostic> noises = new ArrayList<>();
    private final List<ExportDiagnostic> biomes = new ArrayList<>();
    private final SortedSet<String> painted = new TreeSet<>();

    /** @param everywhere the noise caves of the dimension */
    private CaveLimits(IrisData data, IrisCaveProfile everywhere) {
        this.data = data;
        this.everywhere = everywhere;
    }

    static List<ExportDiagnostic> diagnostics(IrisDimension dimension, IrisData data, BiomeCodes codes) {
        if (!CaveSelection.carves(dimension)) {
            return List.of();
        }
        CaveLimits limits = new CaveLimits(data, dimension.getCaveProfile());
        limits.inspect("dimensions/" + dimension.getLoadKey(), dimension);
        SortedMap<String, IrisRegion> regions = new TreeMap<>();
        for (IrisRegion region : dimension.getAllRegions(() -> data)) {
            regions.put(region.getLoadKey(), region);
        }
        regions.forEach((String key, IrisRegion region) -> {
            limits.inspect("regions/" + key, region);
            if (region.getCaveBiomeKeys().isEmpty()) {
                limits.inspectNoise("regions/" + key, region.getCaveProfile());
            }
        });
        Set<String> surface = new HashSet<>();
        for (ClimateLayout.ClimateEntry entry : codes.layout().entries()) {
            if (entry.axis() != ClimateLayout.ClimateAxis.DEPTH) {
                surface.add(codes.loadKeyByBiomeId().get(entry.biomeId()));
            }
        }
        SortedSet<String> exported = new TreeSet<>(codes.loadKeyByBiomeId().values());
        for (String key : exported) {
            IrisBiome biome = limits.biome(key);
            if (biome == null) {
                continue;
            }
            limits.inspect("biomes/" + key, biome);
            if (surface.contains(key)) {
                limits.inspectNoise("biomes/" + key, biome.getCaveProfile());
            }
        }
        limits.inspectPainted(exported);
        List<ExportDiagnostic> diagnostics = new ArrayList<>(limits.shapes);
        diagnostics.addAll(limits.noises);
        diagnostics.addAll(limits.biomes);
        return diagnostics;
    }

    private void inspect(String resource, CaveHost host) {
        CaveHost.Bindings bindings = host.getCaveBindings();
        if (host.getCaveMode() != CaveHost.Mode.DISABLE && !bindings.shapes().isEmpty()) {
            shapes.add(warning(ExportLimit.CAVE_SHAPES, resource,
                    "Tunnels and caverns are not exported: the cave shapes listed here are missing, noise caves stay"));
            for (IrisCave shape : bindings.shapes()) {
                painted.addAll(shape.biomes());
            }
        }
        IrisCaveProfile noise = bindings.noise();
        if (noise != null && noise.isEnabled() && !noise.getBiome().isBlank()) {
            biomes.add(warning(ExportLimit.CAVE_BIOME, resource,
                    "Cave biome '" + noise.getBiome() + "' is not exported: noise caves keep the biome of the place they cut through"));
            painted.add(noise.getBiome());
        }
    }

    private void inspectNoise(String resource, IrisCaveProfile noise) {
        if (noise != null && noise.isEnabled() && !noise.equals(everywhere)) {
            noises.add(warning(ExportLimit.CAVE_NOISE, resource,
                    "Its noise caves are not exported for the land it covers: only the dimension and cave biomes keep theirs"));
        }
    }

    private void inspectPainted(SortedSet<String> exported) {
        SortedSet<String> missing = new TreeSet<>();
        for (String key : painted) {
            IrisBiome biome = biome(key);
            if (biome != null && !exported.contains(biome.getLoadKey())) {
                missing.add(biome.getLoadKey());
            }
        }
        for (String key : missing) {
            biomes.add(warning(ExportLimit.CAVE_BIOME, "biomes/" + key,
                    "The biome is not exported: only cave files paint it, so its blocks, decorators and objects are missing"));
        }
    }

    private IrisBiome biome(String key) {
        IrisBiome biome = data.getBiomeLoader().load(key, false);
        return biome == null || biome.isCompatExcluded() ? null : biome;
    }

    private static ExportDiagnostic warning(ExportLimit limit, String resource, String message) {
        return new ExportDiagnostic(limit, resource, message);
    }
}
