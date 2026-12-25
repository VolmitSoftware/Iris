package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.iris.generation.cave.CarvingMode;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.decoration.IrisHeadroom;
import art.arcane.iris.generation.decoration.IrisProceduralObjects;
import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.WorkAhead;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectVacuum;
import art.arcane.iris.structure.object.ObjectPlaceMode;
import art.arcane.volmlib.util.collection.KList;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/** How far the objects of a dimension, and of each of its biomes and regions, reach from the column they stand on. */
final class ObjectReaches {
    private static final int LARGE_REACH = 128;

    private final IrisDimension dimension;
    private final DataProvider dataProvider;
    private final Set<ObjectPlaceMode> caveVacuumModes;
    private final Map<String, List<PlacementReach.Extent>> extents = new ConcurrentHashMap<>();
    private final Map<RoomRecipe, List<PlacementReach.Extent>> roomExtents = new ConcurrentHashMap<>();
    private final Map<Object, Integer> known = new IdentityHashMap<>();
    private int underground = -1;

    ObjectReaches(IrisDimension dimension, DataProvider dataProvider) {
        this.dimension = dimension;
        this.dataProvider = dataProvider;
        this.caveVacuumModes = caveVacuumModes(dimension, dataProvider);
    }

    /** The reach of everything the dimension places, with the margin its placements read around them. */
    synchronized PlacementReach dimension(Engine engine) {
        measureTogether(engine);
        PlacementReach reach = PlacementReach.NONE;
        for (IrisRegion region : dimension.getAllRegions(dataProvider)) {
            if (region != null) {
                reach = reach.union(placements(region.getObjects())).union(recipes(region.getProceduralObjects()));
            }
        }
        for (IrisBiome biome : dimension.getReachableBiomes(dataProvider)) {
            if (biome != null) {
                reach = reach.union(placements(biome.getObjects())).union(recipes(biome.getProceduralObjects()));
            }
        }
        return reach.withReadMargin(PlacementReach.supportReadMargin(dimension.getObjectSurfaceSupportBuffer()));
    }

    /** Every chunk waits for these sizes, so the recipes are baked side by side. */
    private void measureTogether(Engine engine) {
        Set<String> objects = new LinkedHashSet<>();
        Set<RoomRecipe> rooms = new LinkedHashSet<>();
        for (IrisRegion region : dimension.getAllRegions(dataProvider)) {
            if (region != null) {
                collect(region.getObjects(), region.getProceduralObjects(), objects, rooms);
            }
        }
        for (IrisBiome biome : dimension.getReachableBiomes(dataProvider)) {
            if (biome != null) {
                collect(biome.getObjects(), biome.getProceduralObjects(), objects, rooms);
            }
        }
        List<Runnable> unknown = new ArrayList<>();
        objects.forEach(key -> unknown.add(() -> extents(key)));
        rooms.forEach(recipe -> unknown.add(() -> roomExtents(recipe)));
        WorkAhead.find(engine, unknown);
    }

    private static void collect(KList<IrisObjectPlacement> placements, IrisProceduralObjects procedural, Set<String> objects, Set<RoomRecipe> rooms) {
        if (placements != null) {
            placements.stream().filter(Objects::nonNull).forEach(placement -> objects.addAll(placement.getPlace()));
        }
        if (procedural == null) {
            return;
        }
        for (IrisObjectPlacement placement : procedural.placements()) {
            objects.addAll(placement.getPlace());
            if (placement.getCarvingSupport() == CarvingMode.CARVING_ONLY) {
                placement.getPlace().forEach(key -> rooms.add(new RoomRecipe(key, placement.getHeadroom())));
            }
        }
    }

    /** The reach of the dimension's surface objects where it hangs upside down over another one. */
    synchronized PlacementReach upperDimension() {
        PlacementReach reach = PlacementReach.NONE;
        for (IrisRegion region : dimension.getAllRegions(dataProvider)) {
            if (region != null) {
                reach = reach.union(upperPlacements(region.getSurfaceObjects()));
            }
        }
        for (IrisBiome biome : dimension.getReachableBiomes(dataProvider)) {
            if (biome != null) {
                reach = reach.union(upperPlacements(biome.getSurfaceObjects()));
            }
        }
        return reach;
    }

    synchronized int of(IrisBiome biome) {
        return biome == null ? 0 : known.computeIfAbsent(biome,
                ignored -> placements(biome.getObjects()).union(recipes(biome.getProceduralObjects())).horizontal());
    }

    synchronized int of(IrisRegion region) {
        return region == null ? 0 : known.computeIfAbsent(region,
                ignored -> placements(region.getObjects()).union(recipes(region.getProceduralObjects())).horizontal());
    }

    /** The farthest reach of anything a biome places below ground, where several biomes share a column. */
    synchronized int underground() {
        if (underground < 0) {
            PlacementReach reach = PlacementReach.NONE;
            for (IrisBiome biome : dimension.getReachableBiomes(dataProvider)) {
                if (biome != null) {
                    reach = reach.union(placements(biome.getCarvingObjects())).union(recipes(biome.getProceduralObjects()));
                }
            }
            underground = reach.horizontal();
        }
        return underground;
    }

    private PlacementReach placements(KList<IrisObjectPlacement> placements) {
        PlacementReach reach = PlacementReach.NONE;
        if (placements == null) {
            return reach;
        }
        for (IrisObjectPlacement placement : placements) {
            if (placement != null) {
                reach = reach.union(objects(placement, profiles(placement), this::extents));
            }
        }
        return reach;
    }

    private PlacementReach upperPlacements(KList<IrisObjectPlacement> placements) {
        PlacementReach reach = PlacementReach.NONE;
        if (placements == null) {
            return reach;
        }
        for (IrisObjectPlacement placement : placements) {
            if (placement == null) {
                continue;
            }
            IrisObjectPlacement upper = placement.toPlacement(placement.getPlace().toArray(new String[0]));
            upper.setMode(ObjectPlaceMode.CENTER_HEIGHT);
            upper.setRotation(MantleObjectComponent.upsideDownRotation());
            upper.setCarvingSupport(CarvingMode.ANYWHERE);
            reach = reach.union(objects(placement, new KList<>(PlacementReach.profile(upper)), this::extents));
        }
        return reach;
    }

    /** Recipes that take the height of their cave count with every size they may be grown to there. */
    private PlacementReach recipes(IrisProceduralObjects procedural) {
        PlacementReach reach = PlacementReach.NONE;
        if (procedural == null) {
            return reach;
        }
        for (IrisObjectPlacement placement : procedural.placements()) {
            KList<PlacementReach.Profile> profiles = profiles(placement);
            reach = reach.union(objects(placement, profiles, this::extents));
            if (placement.getCarvingSupport() == CarvingMode.CARVING_ONLY) {
                reach = reach.union(objects(placement, profiles, key -> roomExtents(new RoomRecipe(key, placement.getHeadroom()))));
            }
        }
        return reach;
    }

    private PlacementReach objects(IrisObjectPlacement placement, KList<PlacementReach.Profile> profiles,
                                   Function<String, List<PlacementReach.Extent>> extents) {
        PlacementReach reach = PlacementReach.NONE;
        double scale = placement.getMaximumScale(dimension);
        for (String objectKey : placement.getPlace()) {
            try {
                PlacementReach objectReach = PlacementReach.NONE;
                for (PlacementReach.Extent extent : extents.apply(objectKey)) {
                    PlacementReach.Extent scaled = extent.scaled(scale);
                    for (PlacementReach.Profile profile : profiles) {
                        objectReach = objectReach.union(profile.of(scaled));
                    }
                }
                if (objectReach.horizontal() > LARGE_REACH) {
                    IrisLogging.warnOnce(dataProvider.getData().onceKey("object-reach", objectKey), "Object " + objectKey
                            + " has a large placement reach (" + objectReach.horizontal() + " blocks) and may increase memory usage!");
                }
                reach = reach.union(objectReach);
            } catch (Throwable e) {
                GenerationFailures.rethrowEngineFailure(e);
                IrisLogging.reportError(e);
            }
        }
        return reach;
    }

    private KList<PlacementReach.Profile> profiles(IrisObjectPlacement placement) {
        KList<PlacementReach.Profile> profiles = new KList<>(PlacementReach.profile(placement));
        if (placement.getMode() != ObjectPlaceMode.CENTER_HEIGHT
                || placement.getCarvingSupport() == CarvingMode.SURFACE_ONLY) {
            return profiles;
        }
        for (ObjectPlaceMode mode : caveVacuumModes) {
            IrisObjectPlacement cave = placement.toPlacement(placement.getPlace().toArray(new String[0]));
            cave.setMode(mode);
            profiles.add(PlacementReach.profile(cave));
        }
        return profiles;
    }

    private List<PlacementReach.Extent> extents(String objectKey) {
        return objectKey == null ? List.of() : known(extents, objectKey, key -> {
            if (ProceduralObjectCatalog.isProceduralKey(key)) {
                return extentsOf(dataProvider.getData().objectVariants(key));
            }
            IrisObject object = dataProvider.getData().getObjectLoader().load(key);
            return object == null ? List.of() : List.of(PlacementReach.Extent.of(object));
        });
    }

    private List<PlacementReach.Extent> roomExtents(RoomRecipe recipe) {
        return known(roomExtents, recipe,
                wanted -> extentsOf(dataProvider.getData().roomVariants(wanted.key(), wanted.headroom()::allows)));
    }

    /** Measures outside the map's locks, which would hold up the recipes beside this one for as long as it bakes. */
    private static <K> List<PlacementReach.Extent> known(Map<K, List<PlacementReach.Extent>> extents, K key, Function<K, List<PlacementReach.Extent>> measure) {
        List<PlacementReach.Extent> known = extents.get(key);
        if (known == null) {
            known = measure.apply(key);
            extents.put(key, known);
        }
        return known;
    }

    private static List<PlacementReach.Extent> extentsOf(List<IrisObject> objects) {
        return objects.stream().map(PlacementReach.Extent::of).toList();
    }

    private static Set<ObjectPlaceMode> caveVacuumModes(IrisDimension dimension, DataProvider dataProvider) {
        Set<ObjectPlaceMode> modes = EnumSet.noneOf(ObjectPlaceMode.class);
        addCaveVacuumMode(modes, dimension.getCaveProfile());
        for (IrisRegion region : dimension.getAllRegions(dataProvider)) {
            if (region != null) {
                addCaveVacuumMode(modes, region.getCaveProfile());
            }
        }
        for (IrisBiome biome : dimension.getReachableBiomes(dataProvider)) {
            if (biome != null) {
                addCaveVacuumMode(modes, biome.getCaveProfile());
            }
        }
        return modes;
    }

    private static void addCaveVacuumMode(Set<ObjectPlaceMode> modes, IrisCaveProfile profile) {
        if (profile == null) {
            return;
        }
        ObjectPlaceMode mode = profile.getDefaultObjectPlaceMode();
        if (mode != null && IrisObjectVacuum.isVacuumMode(mode)) {
            modes.add(mode);
        }
    }

    /** One recipe in the rooms a placement allows. */
    private record RoomRecipe(String key, IrisHeadroom headroom) {
    }
}
