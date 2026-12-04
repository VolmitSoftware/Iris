package art.arcane.iris.pack.datapack.export.compile.noise;

import art.arcane.iris.generation.noise.NoiseStyle;

import java.util.EnumMap;
import java.util.Map;

/** How each cellular-family noise style lowers: its cell family, warp signature, smoothing and output power. */
final class CellularStyleShapes {
    private static final double UNCHANGED_POWER = 1.0D;
    private static final double THIN_POWER = 1.0D / 0.65D;
    private static final Map<NoiseStyle, Shape> SHAPES = buildShapes();

    private CellularStyleShapes() {
    }

    /** The shape of a cellular-family style, or null when the style is not one. */
    static Shape of(NoiseStyle style) {
        return SHAPES.get(style);
    }

    private static Map<NoiseStyle, Shape> buildShapes() {
        Map<NoiseStyle, Shape> shapes = new EnumMap<>(NoiseStyle.class);
        plain(shapes, Family.CELL_VALUE, NoiseStyle.CELLULAR);
        irisVariants(shapes, Family.CELL_VALUE, NoiseStyle.CELLULAR_IRIS, NoiseStyle.CELLULAR_IRIS_THICK,
                NoiseStyle.CELLULAR_IRIS_DOUBLE, NoiseStyle.CELLULAR_IRIS_HALF);
        warped(shapes, Family.CELL_VALUE, CellularWarp.Signature.PERLIN, NoiseStyle.NOWHERE_CELLULAR);
        smoothed(shapes, Family.CELL_VALUE,
                NoiseStyle.CELLULAR_BILINEAR, NoiseStyle.CELLULAR_BICUBIC, NoiseStyle.CELLULAR_HERMITE,
                NoiseStyle.CELLULAR_STARCAST_3, NoiseStyle.CELLULAR_STARCAST_6, NoiseStyle.CELLULAR_STARCAST_9,
                NoiseStyle.CELLULAR_STARCAST_12,
                NoiseStyle.CELLULAR_BILINEAR_STARCAST_3, NoiseStyle.CELLULAR_BILINEAR_STARCAST_6,
                NoiseStyle.CELLULAR_BILINEAR_STARCAST_9, NoiseStyle.CELLULAR_BILINEAR_STARCAST_12,
                NoiseStyle.CELLULAR_HERMITE_STARCAST_3, NoiseStyle.CELLULAR_HERMITE_STARCAST_6,
                NoiseStyle.CELLULAR_HERMITE_STARCAST_9, NoiseStyle.CELLULAR_HERMITE_STARCAST_12);
        plain(shapes, Family.VASCULAR, NoiseStyle.VASCULAR);
        shapes.put(NoiseStyle.VASCULAR_THIN, new Shape(Family.VASCULAR, null, false, THIN_POWER));
        irisVariants(shapes, Family.VASCULAR, NoiseStyle.VASCULAR_IRIS, NoiseStyle.VASCULAR_IRIS_THICK,
                NoiseStyle.VASCULAR_IRIS_DOUBLE, NoiseStyle.VASCULAR_IRIS_HALF);
        warped(shapes, Family.VASCULAR, CellularWarp.Signature.PERLIN, NoiseStyle.NOWHERE_VASCULAR);
        plain(shapes, Family.GLOB, NoiseStyle.GLOB);
        irisVariants(shapes, Family.GLOB, NoiseStyle.GLOB_IRIS, NoiseStyle.GLOB_IRIS_THICK,
                NoiseStyle.GLOB_IRIS_DOUBLE, NoiseStyle.GLOB_IRIS_HALF);
        warped(shapes, Family.GLOB, CellularWarp.Signature.PERLIN, NoiseStyle.NOWHERE_GLOB);
        plain(shapes, Family.CELL_HEIGHT, NoiseStyle.CELLULAR_HEIGHT);
        irisVariants(shapes, Family.CELL_HEIGHT, NoiseStyle.CELLULAR_HEIGHT_IRIS, NoiseStyle.CELLULAR_HEIGHT_IRIS_THICK,
                NoiseStyle.CELLULAR_HEIGHT_IRIS_DOUBLE, NoiseStyle.CELLULAR_HEIGHT_IRIS_HALF);
        plain(shapes, Family.SIMPLEX_CELLS, NoiseStyle.SIMPLEX_CELLS);
        plain(shapes, Family.SIMPLEX_VASCULAR, NoiseStyle.SIMPLEX_VASCULAR);
        plain(shapes, Family.WHITE, NoiseStyle.STATIC);
        smoothed(shapes, Family.WHITE, NoiseStyle.STATIC_BILINEAR, NoiseStyle.STATIC_BICUBIC, NoiseStyle.STATIC_HERMITE);
        plain(shapes, Family.HEXAGON, NoiseStyle.HEXAGON, NoiseStyle.FRACTAL_HEXAGON);
        irisVariants(shapes, Family.HEXAGON, NoiseStyle.HEXAGON_IRIS, NoiseStyle.HEXAGON_IRIS_THICK,
                NoiseStyle.HEXAGON_IRIS_DOUBLE, NoiseStyle.HEXAGON_IRIS_HALF);
        warped(shapes, Family.HEXAGON, CellularWarp.Signature.PERLIN, NoiseStyle.NOWHERE_HEXAGON);
        plain(shapes, Family.PATTERN,
                NoiseStyle.HEX_JAMES, NoiseStyle.HEX_SIMPLEX, NoiseStyle.HEX_RANDOM_SIZE, NoiseStyle.SIERPINSKI_TRIANGLE,
                NoiseStyle.NOWHERE_HEX_JAMES, NoiseStyle.NOWHERE_HEX_SIMPLEX, NoiseStyle.NOWHERE_HEX_RANDOM_SIZE,
                NoiseStyle.NOWHERE_SIERPINSKI_TRIANGLE,
                NoiseStyle.FRACTAL_HEX_JAMES, NoiseStyle.FRACTAL_HEX_SIMPLEX, NoiseStyle.FRACTAL_HEX_RANDOM_SIZE,
                NoiseStyle.FRACTAL_SIERPINSKI_TRIANGLE,
                NoiseStyle.HEX_JAMES_IRIS, NoiseStyle.HEX_JAMES_IRIS_DOUBLE, NoiseStyle.HEX_JAMES_IRIS_THICK,
                NoiseStyle.HEX_JAMES_IRIS_HALF,
                NoiseStyle.HEX_SIMPLEX_IRIS, NoiseStyle.HEX_SIMPLEX_IRIS_DOUBLE, NoiseStyle.HEX_SIMPLEX_IRIS_THICK,
                NoiseStyle.HEX_SIMPLEX_IRIS_HALF,
                NoiseStyle.HEX_RANDOM_SIZE_IRIS, NoiseStyle.HEX_RANDOM_SIZE_IRIS_DOUBLE,
                NoiseStyle.HEX_RANDOM_SIZE_IRIS_THICK, NoiseStyle.HEX_RANDOM_SIZE_IRIS_HALF,
                NoiseStyle.GYROID, NoiseStyle.QUASICRYSTAL, NoiseStyle.TRUCHET, NoiseStyle.CRATER, NoiseStyle.VORTEX,
                NoiseStyle.DUNE, NoiseStyle.STRATA, NoiseStyle.WOOD, NoiseStyle.GABOR, NoiseStyle.MARBLE,
                NoiseStyle.SCALES, NoiseStyle.CHLADNI, NoiseStyle.KALEIDOSCOPE, NoiseStyle.MENGER_SPONGE,
                NoiseStyle.CIRCUIT);
        return shapes;
    }

    private static void plain(Map<NoiseStyle, Shape> shapes, Family family, NoiseStyle... styles) {
        for (NoiseStyle style : styles) {
            shapes.put(style, new Shape(family, null, false, UNCHANGED_POWER));
        }
    }

    private static void smoothed(Map<NoiseStyle, Shape> shapes, Family family, NoiseStyle... styles) {
        for (NoiseStyle style : styles) {
            shapes.put(style, new Shape(family, null, true, UNCHANGED_POWER));
        }
    }

    private static void warped(Map<NoiseStyle, Shape> shapes, Family family, CellularWarp.Signature warp,
                               NoiseStyle style) {
        shapes.put(style, new Shape(family, warp, false, UNCHANGED_POWER));
    }

    /** The four Iris warp signatures of one family, in IRIS, THICK, DOUBLE, HALF order. */
    private static void irisVariants(Map<NoiseStyle, Shape> shapes, Family family, NoiseStyle iris, NoiseStyle thick,
                                     NoiseStyle doubled, NoiseStyle half) {
        warped(shapes, family, CellularWarp.Signature.IRIS, iris);
        warped(shapes, family, CellularWarp.Signature.THICK, thick);
        warped(shapes, family, CellularWarp.Signature.DOUBLE, doubled);
        warped(shapes, family, CellularWarp.Signature.HALF, half);
    }

    enum Family {
        CELL_VALUE,
        VASCULAR,
        GLOB,
        CELL_HEIGHT,
        SIMPLEX_CELLS,
        SIMPLEX_VASCULAR,
        WHITE,
        HEXAGON,
        PATTERN
    }

    record Shape(Family family, CellularWarp.Signature warp, boolean smoothed, double power) {
    }
}
