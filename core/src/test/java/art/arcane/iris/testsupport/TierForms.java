package art.arcane.iris.testsupport;

import art.arcane.iris.generation.hydrology.config.IrisChannelEdge;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;

public final class TierForms {
    private TierForms() {
    }

    public static HydrologyTier.Form lined(float bendAsymmetry, int floodplain) {
        HydrologyTier.Form plain = HydrologyTier.Form.PLAIN;
        return new HydrologyTier.Form(0f, bendAsymmetry, floodplain, IrisChannelEdge.LINE, plain.contour(), plain.bed(), false, plain.meander(),
                plain.bars(), plain.rocks(), plain.riverbed(), plain.valley(), plain.source(), false, plain.falls());
    }

    public static HydrologyTier.Form contoured(HydrologyTier.Contour contour, HydrologyTier.Bed bed, boolean coverCuts, HydrologyTier.Bars bars,
                                               HydrologyTier.Rocks rocks) {
        return contoured(contour, bed, coverCuts, bars, rocks, HydrologyTier.Riverbed.DEFAULT, HydrologyTier.Valley.DEFAULT, false);
    }

    public static HydrologyTier.Form contoured(HydrologyTier.Contour contour, HydrologyTier.Bed bed, boolean coverCuts, HydrologyTier.Bars bars,
                                               HydrologyTier.Rocks rocks, HydrologyTier.Riverbed riverbed, HydrologyTier.Valley valley, boolean cleanShores) {
        return new HydrologyTier.Form(0f, 0f, 0, IrisChannelEdge.CONTOUR, contour, bed, coverCuts, HydrologyTier.Meander.DEFAULT, bars, rocks, riverbed,
                valley, HydrologyTier.Source.DEFAULT, cleanShores, HydrologyTier.Falls.DEFAULT);
    }
}
