package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.decoration.IrisDecorator;
import art.arcane.iris.generation.hydrology.config.IrisBankStyle;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyMaterials;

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

    public HydrologyTier(String name, float minCatchment, float minHalfWidth, float maxHalfWidth, float widthFactor, float depthRatio, int inset,
                         boolean cascades, int waterfallMinDrop, int stepHeight, int bankBand, IrisBankStyle bankStyle, Estuary estuary, Delta delta,
                         IrisHydrologyMaterials materials, String fluid, List<IrisDecorator> decorators) {
        this(name, minCatchment, minHalfWidth, maxHalfWidth, widthFactor, depthRatio, inset, cascades, waterfallMinDrop, stepHeight, bankBand,
                bankStyle, estuary, delta, materials, fluid, decorators, Form.PLAIN);
    }

    public int bankReach() {
        float asymmetry = form.bendAsymmetry();
        return (int) Math.ceil(bankBand * (1f + BEND_BAND_SWING * asymmetry) + form.floodplain() * (1f + asymmetry) * (1f + FLOODPLAIN_SWING));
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

    public record Form(float widthVariation, float bendAsymmetry, int floodplain) {
        public static final Form PLAIN = new Form(0f, 0f, 0);
    }
}
