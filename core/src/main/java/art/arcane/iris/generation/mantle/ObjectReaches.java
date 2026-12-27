package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.iris.generation.cave.CarvingMode;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.decoration.IrisProceduralObjects;
import art.arcane.iris.generation.decoration.ObjectHost;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectVacuum;
import art.arcane.iris.structure.object.ObjectPlaceMode;
import art.arcane.volmlib.util.collection.KList;

import java.util.Collections;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/** How far the objects of a dimension, and of each of its biomes and regions, reach from the column they stand on. */
final class ObjectReaches {
    private final Engine engine;
    private final IrisDimension dimension;
    private final DataProvider dataProvider;
    private final Set<ObjectPlaceMode> caveVacuumModes;
    private final Map<Object, Integer> surfaces = Collections.synchronizedMap(new IdentityHashMap<>());
    private final Map<Object, Integer> caves = Collections.synchronizedMap(new IdentityHashMap<>());
    private final Map<Object, Integer> regions = Collections.synchronizedMap(new IdentityHashMap<>());

    /** @param engine lets its other threads help with measuring */
    ObjectReaches(Engine engine, IrisDimension dimension, DataProvider dataProvider) {
        this.engine = engine;
        this.dimension = dimension;
        this.dataProvider = dataProvider;
        this.caveVacuumModes = caveVacuumModes(dimension, dataProvider);
    }

    /** The reach of everything the dimension places, with the margin its placements read around them. */
    PlacementReach dimension() {
        FarthestReach farthest = new FarthestReach(dataProvider.getData());
        for (IrisRegion region : dimension.getAllRegions(dataProvider)) {
            if (region != null) {
                add(farthest, region.getObjects(), region.getProceduralObjects());
            }
        }
        for (IrisBiome biome : dimension.getReachableBiomes(dataProvider)) {
            if (biome != null) {
                add(farthest, biome.getObjects(), biome.getProceduralObjects());
            }
        }
        return farthest.find(engine, PlacementReach.NONE)
                .withReadMargin(PlacementReach.supportReadMargin(dimension.getObjectSurfaceSupportBuffer()));
    }

    /** The reach of what the dimension places on its surface where it hangs upside down over another one. */
    PlacementReach upperDimension() {
        FarthestReach farthest = new FarthestReach(dataProvider.getData());
        for (IrisRegion region : dimension.getAllRegions(dataProvider)) {
            if (region != null) {
                addUpper(farthest, region);
            }
        }
        for (IrisBiome biome : dimension.getReachableBiomes(dataProvider)) {
            if (biome != null) {
                addUpper(farthest, biome);
            }
        }
        return farthest.find(engine, PlacementReach.NONE);
    }

    /** No less than the farthest reach of anything the biome places where it is at the surface. */
    int surface(IrisBiome biome) {
        return most(surfaces, biome, biome.getSurfaceObjects(), biome.getProceduralObjects());
    }

    /** No less than the farthest reach of anything the biome places where it is in a cave. */
    int cave(IrisBiome biome) {
        return most(caves, biome, biome.getCarvingObjects(), biome.getProceduralObjects());
    }

    /** No less than the farthest reach of anything the region itself places, above or below ground. */
    int of(IrisRegion region) {
        return most(regions, region, region.getObjects(), region.getProceduralObjects());
    }

    private int most(Map<Object, Integer> known, Object owner, KList<IrisObjectPlacement> placements, IrisProceduralObjects procedural) {
        Integer reach = known.get(owner);
        if (reach == null) {
            FarthestReach farthest = new FarthestReach(dataProvider.getData());
            add(farthest, placements, procedural);
            reach = farthest.most(engine).horizontal();
            known.put(owner, reach);
        }
        return reach;
    }

    /** Recipes that take the height of their cave count with every size they may be grown to there. */
    private void add(FarthestReach farthest, KList<IrisObjectPlacement> placements, IrisProceduralObjects procedural) {
        if (placements != null) {
            for (IrisObjectPlacement placement : placements) {
                if (placement != null) {
                    farthest.add(placement, reachOf(placement, profiles(placement)));
                }
            }
        }
        if (procedural == null) {
            return;
        }
        for (IrisObjectPlacement placement : procedural.placements()) {
            FarthestReach.Placed placed = reachOf(placement, profiles(placement));
            farthest.add(placement, placed);
            if (placement.getCarvingSupport().supportsCarving()) {
                farthest.addInRooms(placement, placed);
            }
        }
    }

    private void addUpper(FarthestReach farthest, ObjectHost host) {
        for (PlacementList list : PlacementList.values()) {
            for (IrisObjectPlacement placement : list.surface(host)) {
                if (placement == null) {
                    continue;
                }
                IrisObjectPlacement upper = placement.toPlacement(placement.getPlace().toArray(new String[0]));
                upper.setMode(ObjectPlaceMode.CENTER_HEIGHT);
                upper.setRotation(MantleObjectComponent.upsideDownRotation());
                upper.setCarvingSupport(CarvingMode.ANYWHERE);
                farthest.add(placement, reachOf(placement, new KList<>(PlacementReach.profile(upper))));
            }
        }
    }

    private FarthestReach.Placed reachOf(IrisObjectPlacement placement, KList<PlacementReach.Profile> profiles) {
        double scale = placement.getMaximumScale(dimension);
        return extent -> {
            PlacementReach.Extent scaled = extent.scaled(scale);
            PlacementReach reach = PlacementReach.NONE;
            for (PlacementReach.Profile profile : profiles) {
                reach = reach.union(profile.of(scaled));
            }
            return reach;
        };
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
}
