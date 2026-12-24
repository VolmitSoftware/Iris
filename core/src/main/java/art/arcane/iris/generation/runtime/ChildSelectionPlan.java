package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.TerrainFiles;
import art.arcane.iris.pack.value.IrisRaritySelection;
import art.arcane.iris.pack.value.Weighted;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.noise.CNG;

import java.util.List;

final class ChildSelectionPlan {
    private final IrisRaritySelection<IrisBiome> selection;
    private final List<Weighted<IrisBiome>> weightedOptions;

    private ChildSelectionPlan(IrisRaritySelection<IrisBiome> selection, List<Weighted<IrisBiome>> weightedOptions) {
        this.selection = selection;
        this.weightedOptions = weightedOptions;
    }

    static ChildSelectionPlan create(KList<IrisBiome> options) {
        return new ChildSelectionPlan(IrisRaritySelection.create(options), null);
    }

    static ChildSelectionPlan of(IrisBiome biome, TerrainFiles files) {
        if (biome.hasWeightedChildren()) {
            KList<Weighted<IrisBiome>> weightedChildren = files.weightedChildren(biome);
            if (!weightedChildren.isEmpty()) {
                return new ChildSelectionPlan(null, List.copyOf(weightedChildren));
            }
        }
        KList<IrisBiome> options = new KList<>();
        options.addAll(files.children(biome));
        options.add(biome);
        return create(options);
    }

    IrisBiome select(CNG childCell, double x, double z) {
        if (weightedOptions != null) {
            return Weighted.pick(weightedOptions, childCell.noiseFast2D(x, z), Weighted.Edge.LATER);
        }
        long maximumIndex = selection.size() - 1L;
        if (maximumIndex <= 0L) {
            return selection.get(0L);
        }
        if (maximumIndex <= Integer.MAX_VALUE) {
            return selection.get(childCell.fit2D(0, (int) maximumIndex, x, z));
        }
        return selection.select(childCell.noiseFast2D(x, z));
    }
}
