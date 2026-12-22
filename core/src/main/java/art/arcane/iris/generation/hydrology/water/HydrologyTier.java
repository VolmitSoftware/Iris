package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.decoration.IrisDecorator;
import art.arcane.iris.generation.hydrology.config.IrisBankStyle;
import art.arcane.iris.generation.hydrology.config.IrisBedShape;
import art.arcane.iris.generation.hydrology.config.IrisChannelEdge;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyMaterials;
import art.arcane.iris.generation.hydrology.config.IrisMeanderShape;

import java.util.List;

public record HydrologyTier(
        String name,
        float minCatchment,
        float minHalfWidth,
        float maxHalfWidth,
        float widthFactor,
        float depthRatio,
        int inset,
        boolean cascades,
        int waterfallMinDrop,
        int stepHeight,
        int bankBand,
        IrisBankStyle bankStyle,
        Estuary estuary,
        Delta delta,
        IrisHydrologyMaterials materials,
        String fluid,
        List<IrisDecorator> decorators,
        Form form
) {
    private static final float CATCHMENT_SCALE = 2500f;
    static final float MINIMUM_DEPTH = 1f;
    public static final float BEND_BAND_SWING = 0.5f;
    public static final float FLOODPLAIN_SWING = 0.5f;
    public static final int MAX_BANK_REACH = 64;

    public HydrologyTier(String name, float minCatchment, float minHalfWidth, float maxHalfWidth, float widthFactor, float depthRatio, int inset,
                         boolean cascades, int waterfallMinDrop, int stepHeight, int bankBand, IrisBankStyle bankStyle, Estuary estuary, Delta delta,
                         IrisHydrologyMaterials materials, String fluid, List<IrisDecorator> decorators) {
        this(name, minCatchment, minHalfWidth, maxHalfWidth, widthFactor, depthRatio, inset, cascades, waterfallMinDrop, stepHeight, bankBand,
                bankStyle, estuary, delta, materials, fluid, decorators, Form.PLAIN);
    }

    /** Blocks past the half-width that this tier's banks may reshape; with edge CONTOUR they grow with the half-width, up to {@link #MAX_BANK_REACH}. */
    public int bankReach(float halfWidth) {
        if (form.edge() == IrisChannelEdge.LINE) {
            return bandReach();
        }
        Contour contour = form.contour();
        float spreadPast = form.hasRiverbed() ? wetHalfWidth(halfWidth) - halfWidth : halfWidth * (contour.widestSpread() - 1f) + contour.roughness();
        if (form.hasValley()) {
            Valley valley = form.valley();
            return Math.min(Valley.MAX_REACH, (int) Math.ceil(spreadPast + valley.reach() + valley.reachPerWidth() * halfWidth));
        }
        float eased = contour.cutReach() + contour.cutReachPerWidth() * halfWidth;
        return Math.min(MAX_BANK_REACH, (int) Math.ceil(spreadPast + eased + floodplainReach()));
    }

    public int bandReach() {
        return (int) Math.ceil(bankBand * (1f + BEND_BAND_SWING * form.bendAsymmetry()) + floodplainReach());
    }

    private float floodplainReach() {
        return form.floodplain() * (1f + form.bendAsymmetry()) * (1f + FLOODPLAIN_SWING);
    }

    /** Distance from the line within which this tier's water may lie: the half-width, the widest contour spread or the farthest side arm. */
    public float wetHalfWidth(float halfWidth) {
        if (form.hasRiverbed()) {
            return halfWidth * form.riverbed().widestShare() + Riverbed.RAGGED_EDGE;
        }
        return form.edge() == IrisChannelEdge.LINE ? halfWidth
                : Math.max(Contour.MIN_EDGE, halfWidth * form.contour().widestSpread() + form.contour().roughness());
    }

    public float halfWidth(float catchment) {
        float grown = minHalfWidth + widthFactor * (float) Math.sqrt(Math.max(0f, catchment) / CATCHMENT_SCALE);
        return Math.clamp(grown, minHalfWidth, maxHalfWidth);
    }

    public float depth(float halfWidth) {
        return Math.max(MINIMUM_DEPTH, depthRatio * halfWidth);
    }

    public record Estuary(int length, float flare) {
    }

    public record Delta(int channels, float spreadDegrees, int length) {
    }

    public record Form(float widthVariation, float bendAsymmetry, int floodplain, IrisChannelEdge edge, Contour contour, Bed bed, boolean coverCuts,
                       Meander meander, Bars bars, Rocks rocks, Riverbed riverbed, Valley valley, Source source, boolean cleanShores,
                       Falls falls) {
        public static final Form PLAIN = new Form(0f, 0f, 0);

        public Form(float widthVariation, float bendAsymmetry, int floodplain, IrisChannelEdge edge, Contour contour, Bed bed, boolean coverCuts,
                    Meander meander, Bars bars, Rocks rocks, Riverbed riverbed, Valley valley, Source source, boolean cleanShores) {
            this(widthVariation, bendAsymmetry, floodplain, edge, contour, bed, coverCuts, meander, bars, rocks, riverbed, valley, source, cleanShores,
                    Falls.DEFAULT);
        }

        public Form(float widthVariation, float bendAsymmetry, int floodplain) {
            this(widthVariation, bendAsymmetry, floodplain, IrisChannelEdge.LINE, Contour.DEFAULT, Bed.DEFAULT, false, Meander.DEFAULT, Bars.DEFAULT,
                    Rocks.DEFAULT);
        }

        public Form(float widthVariation, float bendAsymmetry, int floodplain, IrisChannelEdge edge, Contour contour, Bed bed, boolean coverCuts,
                    Meander meander, Bars bars, Rocks rocks) {
            this(widthVariation, bendAsymmetry, floodplain, edge, contour, bed, coverCuts, meander, bars, rocks, Riverbed.DEFAULT, Valley.DEFAULT,
                    Source.DEFAULT, false);
        }

        public boolean hasValley() {
            return contoured() && valley.enabled();
        }

        public boolean hasRiverbed() {
            return contoured() && riverbed.enabled();
        }

        public boolean contoured() {
            return edge == IrisChannelEdge.CONTOUR;
        }

        public boolean hasRocks() {
            return contoured() && rocks.enabled();
        }

        public boolean hasRoughFalls() {
            return contoured() && falls.enabled();
        }
    }

    public record Contour(float spread, float wobble, float roughness, float cutReach, float cutReachPerWidth) {
        public static final Contour DEFAULT = new Contour(1.35f, 0.2f, 0f, 6f, 2.5f);
        /** Share of its width a channel gains on the outside of a sharp bend. */
        public static final float OUTER_SCOUR = 0.12f;
        /** Distance from the line to the water's edge of the narrowest channel, wide enough that a diagonal one stays connected. */
        public static final float MIN_EDGE = 0.75f;

        public float widestSpread() {
            return spread * (1f + wobble) * (1f + OUTER_SCOUR);
        }
    }

    public record Bed(IrisBedShape shape, float noise) {
        public static final Bed DEFAULT = new Bed(IrisBedShape.BOWL, 0f);
    }

    public record Bars(boolean enabled, float minHalfWidth, float reach) {
        public static final Bars DEFAULT = new Bars(false, 4f, 0.55f);
    }

    public record Rocks(boolean enabled, float density, float size) {
        public static final Rocks DEFAULT = new Rocks(false, 0.6f, 3f);
    }

    public record Falls(boolean enabled, float run, float size, float rocks) {
        public static final Falls DEFAULT = new Falls(false, 0.6f, 2.4f, 0.4f);
    }

    public record Riverbed(boolean enabled, float water, float lean, float wander, float variation, float arms, float smallestArm, float largestArm,
                           float overgrown) {
        public static final Riverbed DEFAULT = new Riverbed(false, 0.3f, 0.65f, 0.3f, 0.45f, 0.6f, 0.2f, 0.5f, 0.4f);
        /** How far from the line a side arm may run, as a share of the bed's half-width. */
        public static final float WIDEST_ARM = 1.1f;
        /** Share of its width the water gains in a sharp bend. */
        public static final float BEND_WIDENING = 0.15f;
        static final float RAGGED_EDGE = 3f;

        float widestShare() {
            float widestWater = water * (float) Math.exp(variation + BEND_WIDENING);
            return Math.max(1f + widestWater, WIDEST_ARM + largestArm * widestWater);
        }
    }

    public record Valley(boolean enabled, float plain, float plainPerWidth, float slope, float variation, float outerSlope, float reach, float reachPerWidth) {
        public static final Valley DEFAULT = new Valley(false, 4f, 1.2f, 0.24f, 0.5f, 0.22f, 30f, 4f);
        static final int MAX_REACH = 128;
    }

    public record Source(int growth, int minLength) {
        public static final Source DEFAULT = new Source(24, 0);
    }

    public record Meander(IrisMeanderShape shape, float angleDegrees, float wavelength, float irregularity, float skew, float fatness,
                          float steepSlope, float smoothing, float shortestBend, float longestBend) {
        public static final Meander DEFAULT = new Meander(IrisMeanderShape.SINE, 72f, 11f, 0.45f, 0.03f, 0.06f, 0.08f, 0.22f, 38f, 230f);
    }
}
