package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.config.IrisBankStyle;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyMaterials;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachStyle;
import art.arcane.iris.testsupport.TierForms;

import java.util.List;

/** A reach that only names the water of a column. */
final class StillReach {
    private StillReach() {
    }

    static Reach of(long id) {
        return of(id, true);
    }

    static Reach of(long id, boolean cleanShores) {
        HydrologyTier river = new HydrologyTier("river", 0f, 5f, 5f, 0f, 0.4f, 1, true, 6, 1, 24, IrisBankStyle.SMOOTH,
                new HydrologyTier.Estuary(48, 2.5f), new HydrologyTier.Delta(0, 35f, 64), new IrisHydrologyMaterials(), "water", List.of(),
                TierForms.contoured(HydrologyTier.Contour.DEFAULT, HydrologyTier.Bed.DEFAULT, true, HydrologyTier.Bars.DEFAULT,
                        HydrologyTier.Rocks.DEFAULT, HydrologyTier.Riverbed.DEFAULT, HydrologyTier.Valley.DEFAULT, cleanShores));
        return new Reach(id, river, 0L, new float[]{0f, 1f}, new float[]{0f, 0f}, new int[]{100, 100}, new float[]{5f, 5f}, new float[]{2f, 2f},
                new ReachStyle[]{ReachStyle.RUN, ReachStyle.RUN}, 1000f);
    }
}
