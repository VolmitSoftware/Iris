package art.arcane.iris.pack.datapack.export.compile.noise;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.export.ir.CostClass;
import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.pack.datapack.export.ir.ExportLimit;
import art.arcane.iris.pack.datapack.export.ir.Field;
import art.arcane.iris.pack.datapack.export.ir.NoiseDef;
import art.arcane.iris.pack.datapack.export.lower.ExportCapabilities;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.noise.NoiseType;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

public final class NoiseStyleCompiler implements StyleCompiler {
    private static final long BUILD_SEED = 0x1215_57E1L;
    private static final long FIT_SALT = 0x0F17_0F17L;
    private static final String FIT_NAMESPACE = "iris_fit";
    private static final String NOISE_PREFIX = "style/";
    private static final String SHARED_PREFIX = "style/shared/";

    private final CellularStyleLowering cellular;
    private final StyleCompiler selectors;
    private final List<ExportDiagnostic> diagnostics;
    private final Set<String> reportedSeeds = ConcurrentHashMap.newKeySet();
    private final Set<String> reportedExpressions = ConcurrentHashMap.newKeySet();
    private final Map<LeafKey, LeafNoiseFit.FittedLeaf> leaves = new ConcurrentHashMap<>();
    private final Map<LevelKey, WarpFit.LevelFit> levels = new ConcurrentHashMap<>();
    private final PackRuntime runtime = PackRuntime.standalone(null);

    public NoiseStyleCompiler(CellularStyleLowering cellular) {
        this.cellular = Objects.requireNonNull(cellular, "cellular");
        this.selectors = this;
        this.diagnostics = null;
    }

    private NoiseStyleCompiler(Function<StyleCompiler, CellularStyleLowering> cellular, StyleCompiler selectors,
                               List<ExportDiagnostic> diagnostics) {
        this.cellular = Objects.requireNonNull(cellular.apply(this), "cellular");
        this.selectors = selectors == null ? this : selectors;
        this.diagnostics = diagnostics;
    }

    public static NoiseStyleCompiler create(List<ExportDiagnostic> diagnostics) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        NoiseStyleCompiler selectors = new NoiseStyleCompiler(nested -> new DefaultCellularStyleLowering(diagnostics, nested::compile, CellularMode.QUADRANT_2X2), null, diagnostics);
        return new NoiseStyleCompiler(nested -> new DefaultCellularStyleLowering(diagnostics, nested::compile, CellularMode.GRID_3X3), selectors, diagnostics);
    }

    /**
     * Reports what the styles lose and gives a flat field for each, because a fitted noise takes long.
     */
    public static StyleCompiler limits(List<ExportDiagnostic> diagnostics) {
        NoiseStyleCompiler reports = create(diagnostics);
        return (style, seedSalt, registry, capabilities) -> {
            reports.reportSeed(style);
            reports.reportExpressions(style);
            return new Field.Const(0.0);
        };
    }

    @Override
    public Field compile(IrisGeneratorStyle style, long seedSalt, NoiseRegistry registry, ExportCapabilities capabilities) {
        Emit emit = new Emit(registry, capabilities, seedSalt);
        reportSeed(style);
        reportExpressions(style);
        IrisGeneratorStyle prepared = prepared(Objects.requireNonNull(style, "style"));
        prepared.setOctaves(Math.clamp(prepared.getOctaves(), IrisGeneratorStyle.MIN_OCTAVES, IrisGeneratorStyle.MAX_OCTAVES));
        String path = "s/" + styleName(style);
        CNG root = build(prepared, runtime);
        if (cellular(prepared, root)) {
            return cellular.lower(prepared, emit.salt(path), emit.registry(), emit.capabilities());
        }
        return node(root, Displacement.NONE, emit, path);
    }

    private void reportSeed(IrisGeneratorStyle style) {
        if (diagnostics == null || style == null || !style.isSeeded() || !reportedSeeds.add(String.valueOf(style.getSeed()))) {
            return;
        }
        diagnostics.add(new ExportDiagnostic(ExportLimit.NOISE_STYLE, "",
                "Noise style seed " + style.getSeed() + " is not exported; the style uses its exported salt instead"));
    }

    private void reportExpressions(IrisGeneratorStyle style) {
        if (diagnostics == null) {
            return;
        }
        for (IrisGeneratorStyle current = style; current != null; current = current.getFracture()) {
            if (current.getExpression() == null) {
                continue;
            }
            NoiseStyle base = current.getStyle() == null ? NoiseStyle.FLAT : current.getStyle();
            String message = "Noise expression '" + current.getExpression() + "' is not exported; the base noise style " + base.name() + " is used";
            if (reportedExpressions.add(message)) {
                diagnostics.add(new ExportDiagnostic(ExportLimit.NOISE_STYLE, "", message));
            }
        }
    }

    @Override
    public StyleCompiler selectors() {
        return selectors;
    }

    private Field node(CNG cng, Displacement displacement, Emit emit, String path) {
        WarpFit.LevelFit fit = fitted(cng) ? levelFit(cng, emit.capabilities().target()) : null;
        return fit == null ? node(cng, displacement, emit, path, 1.0, null) : node(cng, displacement, emit, path, fit.multiplier(), fit.distribution());
    }

    private Field node(CNG cng, Displacement displacement, Emit emit, String path, double multiplier, List<Field.Knot> distribution) {
        requireSupported(cng);
        NoiseType type = NoiseLeaves.typeOf(cng.getGenerator());
        Field value;
        if (type == NoiseType.FLAT) {
            value = new Field.Const(1.0);
        } else {
            Displacement leafDisplacement = displacement;
            if (warped(cng)) {
                Field warpX = displacement(node(cng.getFracture(), displacement, emit, path + "/x"), cng.getFscale());
                Field warpZ = displacement(node(cng.getFracture(), displacement, emit, path + "/z"), cng.getFscale());
                leafDisplacement = displacement.warped(warpX, warpZ);
            }
            value = leaf(type, cng.getOct(), cng.getEffectiveScale() * multiplier, leafDisplacement, emit, path);
            if (distribution != null) {
                value = new Field.Curve(value, distribution);
            }
        }
        return post(cng, value, emit, path);
    }

    private Field leaf(NoiseType type, int octaves, double scale, Displacement displacement, Emit emit, String path) {
        NoiseLeaves.Fold fold = NoiseLeaves.fold(type);
        int effectiveOctaves = NoiseLeaves.effectiveOctaves(type, octaves);
        DataVersion target = emit.capabilities().target();
        if (fold.kind() == NoiseLeaves.FoldKind.NONE) {
            LeafNoiseFit.FittedLeaf fitted = fitted(type, effectiveOctaves, target);
            return fitted.curve(noise(fitted, fitted.xzScale() * scale, displacement, emit, path));
        }
        LeafNoiseFit.FittedLeaf base = fitted(fold.base(), 1, target);
        List<Field.Knot> signed = signed(base.distribution());
        Displacement shared = effectiveOctaves > 1 ? displacement.shared(emit, path) : displacement;
        double bounding = bounding(effectiveOctaves);
        Field sum = fold.kind() == NoiseLeaves.FoldKind.RIGID ? new Field.Const(bounding) : null;
        double amplitude = 1.0;
        for (int octave = 0; octave < effectiveOctaves; octave++) {
            double octaveScale = base.xzScale() * scale * Math.scalb(1.0, octave);
            Field noise = noise(base, octaveScale, shared, emit, path + "/o" + octave);
            Field folded = new Field.Unary(Field.UnaryOp.ABS, new Field.Curve(noise, signed));
            double weight = fold.kind() == NoiseLeaves.FoldKind.RIGID && octave == 0 ? -bounding : bounding * amplitude;
            sum = sum(sum, scaled(folded, weight));
            amplitude *= 0.5;
        }
        return sum;
    }

    private Field noise(LeafNoiseFit.FittedLeaf leaf, double xzScale, Displacement displacement, Emit emit, String path) {
        String id = emit.noise(leaf, path);
        return new Field.Noise(id, xzScale, 0.0, shift(displacement.warpX(), xzScale), null,
                shift(displacement.warpZ(), xzScale));
    }

    private Field post(CNG cng, Field input, Emit emit, String path) {
        Field value = scaled(input, cng.getOpacity());
        if (cng.getPower() != 1.0) {
            value = signedPower(value, cng.getPower(), emit, path + "/power");
        }
        double offset = cng.getUp() - cng.getDown();
        if (offset != 0.0) {
            value = binary(Field.BinaryOp.ADD, value, new Field.Const(offset));
        }
        return scaled(value, cng.getPatch());
    }

    private WarpFit.LevelFit levelFit(CNG level, DataVersion target) {
        LevelSpec spec = LevelSpec.of(level).canonical();
        LevelKey key = new LevelKey(spec, target);
        WarpFit.LevelFit cached = levels.get(key);
        if (cached != null) {
            return cached;
        }
        NoiseRegistry scratch = new NoiseRegistry(FIT_NAMESPACE);
        Emit fitEmit = new Emit(scratch, ExportCapabilities.forTarget(target), FIT_SALT);
        CNG iris = spec.build(LeafNoiseFit.FIT_SEED);
        WarpFit.LevelFit fit = WarpFit.fit((x, z) -> iris.noise(x, z),
                candidate -> node(iris, Displacement.NONE, fitEmit, "fit", candidate, null), scratch, target);
        WarpFit.LevelFit existing = levels.putIfAbsent(key, fit);
        return existing == null ? fit : existing;
    }

    private LeafNoiseFit.FittedLeaf fitted(NoiseType type, int octaves, DataVersion target) {
        LeafKey key = new LeafKey(type, octaves, target);
        LeafNoiseFit.FittedLeaf cached = leaves.get(key);
        if (cached != null) {
            return cached;
        }
        LeafNoiseFit.FittedLeaf fitted = LeafNoiseFit.fit(type, octaves, target);
        LeafNoiseFit.FittedLeaf existing = leaves.putIfAbsent(key, fitted);
        return existing == null ? fitted : existing;
    }

    private static Field signedPower(Field value, double power, Emit emit, String path) {
        Field exponent = new Field.Const(power);
        if (value.range().min() >= 0.0) {
            return binary(Field.BinaryOp.POW, value, exponent);
        }
        Field shared = emit.shared(path, value);
        Field magnitude = binary(Field.BinaryOp.POW, new Field.Unary(Field.UnaryOp.ABS, shared), exponent);
        return binary(Field.BinaryOp.MUL, new Field.Unary(Field.UnaryOp.SIGN, shared), magnitude);
    }

    private static List<Field.Knot> signed(List<Field.Knot> knots) {
        List<Field.Knot> signed = new ArrayList<>(knots.size());
        for (Field.Knot knot : knots) {
            double value = ((Field.Const) knot.value()).value();
            signed.add(new Field.Knot(knot.location(), new Field.Const(2.0 * value - 1.0), 2.0 * knot.derivative()));
        }
        return List.copyOf(signed);
    }

    private static double bounding(int octaves) {
        double amplitude = 0.5;
        double total = 1.0;
        for (int octave = 1; octave < octaves; octave++) {
            total += amplitude;
            amplitude *= 0.5;
        }
        return 1.0 / total;
    }

    private static Field displacement(Field fracture, double scale) {
        return binary(Field.BinaryOp.ADD, scaled(fracture, scale), new Field.Const(-0.5 * scale));
    }

    private static Field shift(Field warp, double xzScale) {
        return warp == null ? null : scaled(warp, xzScale);
    }

    private static Field scaled(Field field, double factor) {
        if (factor == 1.0) {
            return field;
        }
        return binary(Field.BinaryOp.MUL, new Field.Const(factor), field);
    }

    private static Field sum(Field total, Field addition) {
        return total == null ? addition : binary(Field.BinaryOp.ADD, total, addition);
    }

    private static Field binary(Field.BinaryOp op, Field left, Field right) {
        return new Field.Binary(op, left, right);
    }

    private static boolean fitted(CNG cng) {
        NoiseType type = NoiseLeaves.typeOf(cng.getGenerator());
        return type != NoiseType.FLAT && (warped(cng) || NoiseLeaves.fold(type).kind() != NoiseLeaves.FoldKind.NONE);
    }

    private static boolean warped(CNG cng) {
        return cng.getFracture() != null && !cng.isNoscale();
    }

    private static boolean cellular(IrisGeneratorStyle style, CNG root) {
        for (IrisGeneratorStyle current = style; current != null; current = current.getFracture()) {
            if (current.getCellularFrequency() > 0.0) {
                return true;
            }
        }
        for (CNG current = root; current != null; current = current.getFracture()) {
            if (NoiseLeaves.isCellular(NoiseLeaves.typeOf(current.getGenerator()))) {
                return true;
            }
        }
        return false;
    }

    private static void requireSupported(CNG cng) {
        if (cng.getChildren() != null && !cng.getChildren().isEmpty()) {
            throw new IllegalArgumentException("Noise graphs with injected children are not exportable");
        }
        if (cng.getCustomGenerator() != null) {
            throw new IllegalArgumentException("Noise graphs with custom generators are not exportable");
        }
    }

    private static CNG build(IrisGeneratorStyle style, PackRuntime runtime) {
        return style.createNoCache(new RNG(BUILD_SEED), runtime);
    }

    private static IrisGeneratorStyle prepared(IrisGeneratorStyle style) {
        IrisGeneratorStyle copy = new IrisGeneratorStyle(style.getStyle());
        copy.setCellularFrequency(style.getCellularFrequency());
        copy.setCellularZoom(style.getCellularZoom());
        copy.setZoom(style.getZoom());
        copy.setMultiplier(style.getMultiplier());
        copy.setExponent(style.getExponent());
        copy.setOctaves(style.getOctaves());
        copy.setCacheSize(0);
        copy.setFracture(style.getFracture() == null ? null : prepared(style.getFracture()));
        return copy;
    }

    private static String styleName(IrisGeneratorStyle style) {
        return style.getStyle() == null ? "flat" : style.getStyle().name().toLowerCase(Locale.ROOT);
    }

    private record LeafKey(NoiseType type, int octaves, DataVersion target) {
    }

    private record LevelKey(LevelSpec spec, DataVersion target) {
    }

    private record LevelSpec(NoiseType type, int octaves, double scale, double opacity, double power, double offset, double patch,
                             double fractureScale, LevelSpec fracture) {
        private static LevelSpec of(CNG cng) {
            NoiseType type = NoiseLeaves.typeOf(cng.getGenerator());
            boolean warped = warped(cng);
            return new LevelSpec(type, NoiseLeaves.effectiveOctaves(type, cng.getOct()), cng.getEffectiveScale(), cng.getOpacity(),
                    cng.getPower(), cng.getUp() - cng.getDown(), cng.getPatch(), warped ? cng.getFscale() : 0.0,
                    warped ? of(cng.getFracture()) : null);
        }

        private LevelSpec canonical() {
            double factor = type == NoiseType.FLAT || scale == 0.0 ? 1.0 : type.getCoordinateScale() / scale;
            return new LevelSpec(type, octaves, rounded(scale * factor), 1.0, 1.0, 0.0, 1.0, rounded(fractureScale / factor),
                    fracture == null ? null : fracture.rescaled(factor));
        }

        private LevelSpec rescaled(double factor) {
            return new LevelSpec(type, octaves, rounded(scale * factor), opacity, power, offset, patch, rounded(fractureScale / factor),
                    fracture == null ? null : fracture.rescaled(factor));
        }

        private CNG build(long seed) {
            CNG cng = new CNG(new RNG(seed), type, opacity, octaves);
            cng.scale(scale).bake();
            cng.pow(power);
            cng.up(offset);
            cng.patch(patch);
            if (fracture != null) {
                cng.fractureWith(fracture.build(seed + 1L), fractureScale);
            }
            return cng;
        }

        private static double rounded(double value) {
            return (float) value;
        }
    }

    private record Displacement(Field warpX, Field warpZ) {
        private static final Displacement NONE = new Displacement(null, null);

        private Displacement warped(Field addedX, Field addedZ) {
            return new Displacement(sum(warpX, addedX), sum(warpZ, addedZ));
        }

        private Displacement shared(Emit emit, String path) {
            return new Displacement(emit.shared(path + "/dx", warpX), emit.shared(path + "/dz", warpZ));
        }
    }

    private record Emit(NoiseRegistry registry, ExportCapabilities capabilities, long seedSalt) {
        private Emit {
            Objects.requireNonNull(registry, "registry");
            Objects.requireNonNull(capabilities, "capabilities");
        }

        private String noise(LeafNoiseFit.FittedLeaf leaf, String path) {
            NoiseDef template = leaf.noise();
            String id = NOISE_PREFIX + template.id() + "/" + HexFormat.of().toHexDigits(salt(path));
            return registry.register(new NoiseDef(id, template.firstOctave(), template.amplitudes()));
        }

        private Field shared(String path, Field expr) {
            if (expr == null || expr.cost() == CostClass.CHEAP) {
                return expr;
            }
            return new Field.Shared(SHARED_PREFIX + HexFormat.of().toHexDigits(mix(salt(path) ^ digest(expr.toString()))), expr);
        }

        private static long digest(String text) {
            long hash = 0xCBF29CE484222325L;
            for (int index = 0; index < text.length(); index++) {
                hash = (hash ^ text.charAt(index)) * 0x100000001B3L;
            }
            return hash;
        }

        private long salt(String path) {
            long hash = mix(seedSalt);
            for (int index = 0; index < path.length(); index++) {
                hash = mix(hash ^ path.charAt(index));
            }
            return hash;
        }

        private static long mix(long value) {
            long mixed = value + 0x9E3779B97F4A7C15L;
            mixed = (mixed ^ mixed >>> 30) * 0xBF58476D1CE4E5B9L;
            mixed = (mixed ^ mixed >>> 27) * 0x94D049BB133111EBL;
            return mixed ^ mixed >>> 31;
        }
    }
}
