/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.iris.generation.cave.CarvingMode;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.decoration.IrisProceduralObjects;
import art.arcane.iris.generation.decoration.IrisProceduralPlacement;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectVacuum;
import art.arcane.iris.structure.object.ObjectPlaceMode;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KSet;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * How far any object a dimension can place reaches from its anchor, over every region, reachable biome and
 * procedural placement, including the cave vacuum modes a cave profile may switch a placement to.
 */
final class ObjectPlacementReachScan {
    private static final int LARGE_REACH_WARNING_BLOCKS = 128;

    private final IrisDimension dimension;
    private final DataProvider dataProvider;
    private final KSet<String> warnedLargeObjects;
    private final Map<String, PlacementReach.Extent> extents;
    private final Set<ObjectPlaceMode> caveVacuumModes;

    ObjectPlacementReachScan(IrisDimension dimension, DataProvider dataProvider, KSet<String> warnedLargeObjects) {
        this.dimension = dimension;
        this.dataProvider = dataProvider;
        this.warnedLargeObjects = warnedLargeObjects;
        this.extents = new HashMap<>();
        this.caveVacuumModes = caveVacuumModes(dimension, dataProvider);
    }

    PlacementReach dimension() {
        PlacementReach reach = PlacementReach.NONE;
        for (IrisRegion region : dimension.getAllRegions(dataProvider)) {
            if (region != null) {
                reach = reach.union(placements(region.getObjects())).union(procedural(region.getProceduralObjects()));
            }
        }
        for (IrisBiome biome : dimension.getReachableBiomes(dataProvider)) {
            if (biome != null) {
                reach = reach.union(placements(biome.getObjects())).union(procedural(biome.getProceduralObjects()));
            }
        }
        return reach.withReadMargin(PlacementReach.supportReadMargin(dimension.getObjectSurfaceSupportBuffer()));
    }

    PlacementReach upperDimension() {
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

    private PlacementReach placements(KList<IrisObjectPlacement> placements) {
        PlacementReach reach = PlacementReach.NONE;
        if (placements == null) {
            return reach;
        }
        for (IrisObjectPlacement placement : placements) {
            if (placement != null) {
                reach = reach.union(objects(placement, profiles(placement)));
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
            IrisObjectPlacement upper = UpperObjectPlacer.invertedPlacement(placement, placement.getPlace().toArray(new String[0]));
            reach = reach.union(objects(placement, new KList<>(PlacementReach.profile(upper))));
        }
        return reach;
    }

    private PlacementReach objects(IrisObjectPlacement placement, KList<PlacementReach.Profile> profiles) {
        PlacementReach reach = PlacementReach.NONE;
        double scale = placement.getMaximumScale(dimension);
        for (String objectKey : placement.getPlace()) {
            try {
                PlacementReach.Extent extent = extent(objectKey);
                if (extent == null) {
                    continue;
                }
                PlacementReach.Extent scaled = extent.scaled(scale);
                for (PlacementReach.Profile profile : profiles) {
                    PlacementReach objectReach = profile.of(scaled);
                    if (objectReach.horizontal() > LARGE_REACH_WARNING_BLOCKS && warnedLargeObjects.add(objectKey)) {
                        IrisLogging.warn("Object " + objectKey + " has a large placement reach (" + objectReach.horizontal() + " blocks) and may increase memory usage!");
                    }
                    reach = reach.union(objectReach);
                }
            } catch (Throwable e) {
                GenerationFailures.rethrowEngineFailure(e);
                IrisLogging.reportError(e);
            }
        }
        return reach;
    }

    private PlacementReach procedural(IrisProceduralObjects procedural) {
        PlacementReach reach = PlacementReach.NONE;
        if (procedural == null || procedural.isEmpty()) {
            return reach;
        }
        for (IrisProceduralPlacement placement : procedural.getAllPlacements()) {
            if (placement == null) {
                continue;
            }
            KList<IrisObject> variants = placement.getVariantObjects(dataProvider.getData());
            if (variants == null) {
                continue;
            }
            IrisObjectPlacement objectPlacement = placement.asPlacement();
            KList<PlacementReach.Profile> profiles = profiles(objectPlacement);
            double scale = objectPlacement.getMaximumScale(dimension);
            for (IrisObject variant : variants) {
                if (variant == null) {
                    continue;
                }
                PlacementReach.Extent extent = PlacementReach.Extent.of(variant).scaled(scale);
                for (PlacementReach.Profile profile : profiles) {
                    reach = reach.union(profile.of(extent));
                }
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

    private PlacementReach.Extent extent(String objectKey) {
        if (extents.containsKey(objectKey)) {
            return extents.get(objectKey);
        }
        IrisObject object = dataProvider.getData().getObjectLoader().load(objectKey);
        PlacementReach.Extent extent = object == null ? null : PlacementReach.Extent.of(object);
        extents.put(objectKey, extent);
        return extent;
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
