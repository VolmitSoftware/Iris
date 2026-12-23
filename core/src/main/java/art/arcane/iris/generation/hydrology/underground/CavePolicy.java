package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.decoration.HydrologyVegetation;
import art.arcane.iris.generation.decoration.IrisDecorationPart;
import art.arcane.iris.generation.decoration.IrisDecorator;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.loading.IrisData;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * What the hydrology policies of a cave biome, its region and the dimension say about the cave there. A null part
 * means none of them mentions it.
 */
public record CavePolicy(String fluid, Pools pools, Crevasses crevasses) {
    public record Pools(float density, double streamChance, int minArea, int maxArea, int maxDepth, HydrologySettings.IntRange radius,
                        HydrologySettings.IntRange freeboard, int cut, int steps, IrisMaterialPalette bed, IrisMaterialPalette rim,
                        int rimWidth, IrisMaterialPalette crust, double crustCover, Plants plants) {
        static Pools of(HydrologySettings.CavePools pools) {
            return new Pools(pools.density(), pools.streamChance(), pools.minArea(), pools.maxArea(), pools.maxDepth(),
                    new HydrologySettings.IntRange(pools.radius(), pools.radius()), pools.freeboard(), 0, 1, null, null, 1, null, 1D, Plants.NONE);
        }

        boolean dressed() {
            return bed != null || rim != null || crust != null;
        }
    }

    /** @param floor plants on the bed, which may rise out of the water */
    public record Plants(List<IrisDecorator> floor, HydrologyVegetation.Decorators surface) {
        public static final Plants NONE = new Plants(List.of(), HydrologyVegetation.Decorators.EMPTY);

        public static Plants compile(List<IrisDecorator> decorators, IrisData data, String path) {
            HydrologyVegetation.Decorators.compile(decorators, data, path);
            Map<Boolean, List<IrisDecorator>> onBed = decorators.stream()
                    .collect(Collectors.partitioningBy(decorator -> decorator.getPartOf() == IrisDecorationPart.SEA_FLOOR));
            return new Plants(List.copyOf(onBed.get(true)), HydrologyVegetation.Decorators.compile(onBed.get(false), data, path));
        }

        public boolean grow() {
            return !floor.isEmpty() || !surface.empty();
        }
    }

    /** One instance per written block, so a crack can tell where its own settings stop. */
    public record Crevasses(double chance, HydrologySettings.IntRange length, HydrologySettings.IntRange width, HydrologySettings.IntRange depth,
                            double forkChance, IrisMaterialPalette lid, double lidCover, IrisMaterialPalette walls, String fluid,
                            IrisMaterialPalette fill, HydrologySettings.IntRange bottomDepth, IrisMaterialPalette floor) {
    }
}
