package art.arcane.iris.generation.image;

import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.value.Weighted;
import art.arcane.iris.structure.object.IrisStaticObject;
import art.arcane.iris.structure.object.IrisStaticObjectLayer;
import art.arcane.iris.structure.placement.StructurePlacementGrid;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SplittableRandom;

/** One proposal per cell. A proposal wins only if it outranks every intersecting proposal. */
public final class LandmarkPlanner {
    private static final Comparator<Site> PRIORITY = Comparator.comparingLong(Site::rank)
            .thenComparing(Site::id).thenComparingInt(s -> s.transform.x()).thenComparingInt(s -> s.transform.z());
    private final List<Group> groups;
    private final Terrain terrain;
    private final int waterY;
    private final Cache<Long, List<Site>> chunks = Caffeine.newBuilder().maximumSize(4096).build();

    public interface Terrain {
        double height(int x, int z);
        String biome(int x, int z);
        boolean allows(int x, int z, int radius);
    }

    public record Site(String id, int radius, LandmarkTransform transform, IrisImageMapRuntime maps,
                       IrisStaticObjectLayer objects, long rank) {
        boolean intersects(int minX, int minZ, int maxX, int maxZ) {
            return transform.x() + radius >= minX && transform.x() - radius <= maxX
                    && transform.z() + radius >= minZ && transform.z() - radius <= maxZ;
        }
    }

    private record Variant(IrisImageMapRuntime maps, Map<IrisImageMapRotation, IrisStaticObjectLayer> objects) {}

    private record Group(IrisLandmark rule, long seed, List<Weighted<Variant>> variants,
                         List<IrisImageMapRotation> rotations, Cache<Long, Optional<Site>> proposals) {}

    public LandmarkPlanner(IrisDimension dimension, IrisData data, long seed, Terrain terrain) {
        this.terrain = terrain;
        this.waterY = dimension.getMinHeight() + dimension.getFluidHeight();
        groups = new ArrayList<>();
        validateRules(dimension, data);
        for (IrisLandmark rule : dimension.getLandmarks()) {
            try {
                groups.add(compile(rule, dimension, data, seed));
            } catch (RuntimeException error) {
                throw new IrisImageMapValidationException("Landmark '" + rule.getId() + "': " + error.getMessage(), error);
            }
        }
    }

    public static void validateRules(IrisDimension dimension, IrisData data) {
        require(dimension.getLandmarks() != null, "landmarks must be a list");
        var ids = new HashSet<String>();
        for (IrisLandmark rule : dimension.getLandmarks()) {
            require(rule != null && rule.getId() != null && !rule.getId().isBlank() && ids.add(rule.getId()),
                    "landmarks requires unique nonblank IDs");
            try {
                validateRule(rule, data);
            } catch (RuntimeException error) {
                throw new IrisImageMapValidationException("Landmark '" + rule.getId() + "': " + error.getMessage(), error);
            }
        }
    }

    private static void validateRule(IrisLandmark rule, IrisData data) {
        require(rule.getSpacing() >= IrisLandmark.MIN_SPACING && rule.getSpacing() <= IrisLandmark.MAX_SPACING,
                "spacing must be " + IrisLandmark.MIN_SPACING + ".." + IrisLandmark.MAX_SPACING + " chunks");
        require(rule.getAttempts() >= IrisLandmark.MIN_ATTEMPTS && rule.getAttempts() <= IrisLandmark.MAX_ATTEMPTS,
                "attempts must be " + IrisLandmark.MIN_ATTEMPTS + ".." + IrisLandmark.MAX_ATTEMPTS);
        int radius = rule.getRadius();
        require(radius >= IrisLandmark.MIN_RADIUS && radius <= rule.getSpacing() * IrisLandmark.MAX_RADIUS_PER_SPACING,
                "radius must be positive and at most half the cell width");
        require(rule.getRotations() != null && !rule.getRotations().contains(null), "invalid rotations");
        require(rule.getProbes() != null, "probes must be a list");
        for (var probe : rule.getProbes()) {
            require(probe != null && Math.abs((long) probe.getX()) <= radius && Math.abs((long) probe.getZ()) <= radius,
                    "probe must be inside the footprint");
            require(probe.getMinY() <= probe.getMaxY() && probe.getMinDepth() >= IrisLandmark.MIN_PROBE_DEPTH
                    && probe.getMinDepth() <= probe.getMaxDepth() && probe.getMinSlope() >= IrisLandmark.MIN_PROBE_SLOPE
                    && probe.getMinSlope() <= probe.getMaxSlope() && Double.isFinite(probe.getMaxSlope()),
                    "invalid probe limits");
            require(probe.getBiomes() != null, "probe biomes must be a list");
            for (String biome : probe.getBiomes()) {
                require(biome != null && !biome.isBlank() && data.getBiomeLoader().load(biome) != null,
                        "unknown probe biome " + biome);
            }
        }
        require(rule.getVariants() != null && !rule.getVariants().isEmpty(), "at least one variant is required");
        for (var choice : rule.getVariants()) {
            require(choice != null && choice.getImageMaps() != null && !choice.getImageMaps().isEmpty(),
                    "each variant requires imageMaps");
            require(choice.getWeight() >= Weighted.MIN_WEIGHT && choice.getWeight() <= Weighted.MAX_WEIGHT,
                    "weight must be " + Weighted.MIN_WEIGHT + ".." + Weighted.MAX_WEIGHT);
            require(choice.getObjects() != null, "objects must be a list");
            require(choice.getImageMaps().stream().anyMatch(binding -> binding != null && binding.getApplication() != null
                    && binding.getApplication() != IrisImageMapApplication.CUSTOM && binding.getApplication() != IrisImageMapApplication.MASK),
                    "a variant needs a terrain, biome, region or surface binding");
        }
    }

    private static Group compile(IrisLandmark rule, IrisDimension dimension, IrisData data, long seed) {
        int radius = rule.getRadius();
        List<IrisImageMapRotation> rotations = rule.getRotations().isEmpty()
                ? List.of(IrisImageMapRotation.values()) : rule.getRotations().stream().distinct().toList();
        List<Weighted<Variant>> variants = new ArrayList<>();
        for (var choice : rule.getVariants()) {
            var maps = IrisImageMapRuntime.compileBindings(data, dimension, dimension.getMinHeight(), choice.getImageMaps());
            maps.checkFootprint(radius);
            Map<IrisImageMapRotation, IrisStaticObjectLayer> layers = new EnumMap<>(IrisImageMapRotation.class);
            for (var rotation : rotations) {
                var layer = IrisStaticObjectLayer.compile(dimension, data, choice.getObjects(), new LandmarkTransform(0, 0, rotation));
                layer.requireWithin(radius);
                layers.put(rotation, layer);
            }
            variants.add(new Weighted<>(new Variant(maps, layers), choice.getWeight()));
        }
        long groupSeed = seed;
        for (int i = 0; i < rule.getId().length(); i++) {
            groupSeed = (groupSeed ^ rule.getId().charAt(i)) * 1099511628211L;
        }
        return new Group(rule, groupSeed, variants, rotations, Caffeine.newBuilder().maximumSize(1024).build());
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IrisImageMapValidationException(message);
        }
    }

    List<IrisImageMapRuntime> maps() {
        return groups.stream().flatMap(group -> group.variants.stream()).map(entry -> entry.value().maps).toList();
    }

    public Site at(double x, double z) {
        int blockX = (int) Math.floor(x);
        int blockZ = (int) Math.floor(z);
        for (Site site : inChunk(blockX >> 4, blockZ >> 4)) {
            if (Math.abs(x - site.transform.x()) <= site.radius && Math.abs(z - site.transform.z()) <= site.radius) {
                return site;
            }
        }
        return null;
    }

    public List<Site> inChunk(int chunkX, int chunkZ) {
        return chunks.get(key(chunkX, chunkZ), ignored -> {
            int x = chunkX * 16;
            int z = chunkZ * 16;
            List<Site> sites = new ArrayList<>();
            for (Site site : proposals(x, z, x + 15, z + 15)) {
                int r = site.radius;
                int cx = site.transform.x();
                int cz = site.transform.z();
                // Compare raw candidates only. Consulting accepted neighbors would create recursive dependencies.
                if (proposals(cx - r, cz - r, cx + r, cz + r).stream().noneMatch(other -> PRIORITY.compare(other, site) < 0)) {
                    sites.add(site);
                }
            }
            sites.sort(PRIORITY);
            return List.copyOf(sites);
        });
    }

    private List<Site> proposals(int minX, int minZ, int maxX, int maxZ) {
        List<Site> result = new ArrayList<>();
        for (Group group : groups) {
            int width = group.rule.getSpacing() * 16;
            int radius = group.rule.getRadius();
            for (int x = Math.floorDiv(minX - radius, width); x <= Math.floorDiv(maxX + radius, width); x++) {
                for (int z = Math.floorDiv(minZ - radius, width); z <= Math.floorDiv(maxZ + radius, width); z++) {
                    Site site = group.proposals.get(key(x, z), cell ->
                            Optional.ofNullable(propose(group, (int) (cell >> 32), cell.intValue()))).orElse(null);
                    if (site != null && site.intersects(minX, minZ, maxX, maxZ)) {
                        result.add(site);
                    }
                }
            }
        }
        return result;
    }

    private Site propose(Group group, int cellX, int cellZ) {
        var random = new SplittableRandom(StructurePlacementGrid.mix(group.seed, cellX, cellZ, 0));
        long rank = random.nextLong();
        Variant variant = Weighted.pick(group.variants, random.nextDouble(), Weighted.Edge.EARLIER);
        IrisLandmark rule = group.rule;
        int spacing = rule.getSpacing();
        int radius = rule.getRadius();
        int start = random.nextInt(group.rotations.size());
        double best = Double.POSITIVE_INFINITY;
        LandmarkTransform winner = null;
        for (int i = 0; i < rule.getAttempts() && best > 0; i++) {
            int x = (cellX * spacing + random.nextInt(spacing)) * 16;
            int z = (cellZ * spacing + random.nextInt(spacing)) * 16;
            if (Math.max(Math.abs(x), Math.abs(z)) > IrisStaticObject.MAXIMUM_HORIZONTAL_POSITION - radius
                    || !terrain.allows(x, z, radius)) {
                continue;
            }
            for (int j = 0; j < group.rotations.size(); j++) {
                var transform = new LandmarkTransform(x, z, group.rotations.get((start + j) % group.rotations.size()));
                double score = score(rule, transform);
                if (score < best) {
                    winner = transform;
                    best = score;
                }
            }
        }
        return winner == null ? null : new Site(rule.getId(), radius, winner, variant.maps,
                variant.objects.get(winner.rotation()).atLandmark(winner.x() >> 4, winner.z() >> 4), rank);
    }

    private double score(IrisLandmark rule, LandmarkTransform transform) {
        double score = 0;
        for (var probe : rule.getProbes()) {
            int x = transform.worldX(probe.getX(), probe.getZ());
            int z = transform.worldZ(probe.getX(), probe.getZ());
            double height = terrain.height(x, z);
            double depth = Math.max(0, waterY - Math.floor(height));
            if (!Double.isFinite(height) || height < probe.getMinY() || height > probe.getMaxY()
                    || depth < probe.getMinDepth() || depth > probe.getMaxDepth()
                    || !probe.getBiomes().isEmpty() && !probe.getBiomes().contains(terrain.biome(x, z))) {
                return Double.POSITIVE_INFINITY;
            }
            if (probe.getMinSlope() > 0 || probe.getMaxSlope() < Double.MAX_VALUE) {
                double slope = Math.hypot(terrain.height(x + 1, z) - terrain.height(x - 1, z),
                        terrain.height(x, z + 1) - terrain.height(x, z - 1)) / 2;
                if (!Double.isFinite(slope) || slope < probe.getMinSlope() || slope > probe.getMaxSlope()) {
                    return Double.POSITIVE_INFINITY;
                }
            }
            if (probe.getTargetY() != null) {
                score += Math.abs(height - probe.getTargetY());
            }
        }
        return score;
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }
}
