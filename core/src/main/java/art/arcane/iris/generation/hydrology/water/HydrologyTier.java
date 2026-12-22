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
        float spreadPast = halfWidth * (contour.widestSpread() - 1f) + contour.roughness();
        float eased = contour.cutReach() + contour.cutReachPerWidth() * halfWidth;
        return Math.min(MAX_BANK_REACH, (int) Math.ceil(spreadPast + eased + floodplainReach()));
    }

    public int bandReach() {
        return (int) Math.ceil(bankBand * (1f + BEND_BAND_SWING * form.bendAsymmetry()) + floodplainReach());
    }

    private float floodplainReach() {
        return form.floodplain() * (1f + form.bendAsymmetry()) * (1f + FLOODPLAIN_SWING);
    }

    /** Distance from the line within which this tier's water may lie: the half-width, or the widest contour spread. */
    public float wetHalfWidth(float halfWidth) {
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
                       Meander meander, Bars bars, Rocks rocks) {
        public static final Form PLAIN = new Form(0f, 0f, 0);

        public Form(float widthVariation, float bendAsymmetry, int floodplain) {
            this(widthVariation, bendAsymmetry, floodplain, IrisChannelEdge.LINE, Contour.DEFAULT, Bed.DEFAULT, false, Meander.DEFAULT, Bars.DEFAULT,
                    Rocks.DEFAULT);
        }

        public boolean contoured() {
            return edge == IrisChannelEdge.CONTOUR;
        }

        public boolean hasRocks() {
            return contoured() && rocks.enabled();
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

    public record Meander(IrisMeanderShape shape, float angleDegrees, float wavelength, float irregularity, float skew, float fatness,
                          float steepSlope) {
        public static final Meander DEFAULT = new Meander(IrisMeanderShape.SINE, 72f, 11f, 0.45f, 0.03f, 0.06f, 0.08f);
    }
}
