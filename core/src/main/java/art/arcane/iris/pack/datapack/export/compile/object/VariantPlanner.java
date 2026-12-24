package art.arcane.iris.pack.datapack.export.compile.object;

import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.datapack.export.VanillaBlockState;
import art.arcane.iris.pack.datapack.export.compile.WeightedState;
import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.pack.datapack.export.ir.ExportLimit;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IrisAxisRotationClamp;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectReplace;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.object.IrisObjectScale;
import art.arcane.iris.structure.object.ObjectMirror;
import art.arcane.iris.structure.object.ObjectPlaceMode;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import com.google.gson.Gson;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

final class VariantPlanner {
    private static final int MAX_VARIANTS = 32;
    private static final int MAX_SCALE_VARIANTS = 32;
    private static final int WARP_VARIANTS = 3;
    private static final int SPIN_STEPS = 360;
    private static final double FULL_TURN = 360;
    private static final double QUARTER = 90;
    private static final double ANGLE_PRECISION = 1.0e6;
    private static final Gson GSON = new Gson();

    private final IrisDimension dimension;
    private final IrisData data;
    private final boolean preventLeafDecay;

    VariantPlanner(IrisDimension dimension, IrisData data, boolean preventLeafDecay) {
        this.dimension = dimension;
        this.data = data;
        this.preventLeafDecay = preventLeafDecay;
    }

    Plan plan(IrisObjectPlacement placement, String resource, List<ExportDiagnostic> diagnostics) {
        List<ObjectEdit> baked = new ArrayList<>();
        List<ObjectEdit> processed = new ArrayList<>();
        boolean hanging = placement.getMode() == ObjectPlaceMode.CEILING_HANG;
        for (IrisObjectReplace replace : placement.getEdit()) {
            ObjectEdit edit = edit(replace);
            if (edit == null) {
                continue;
            }
            if (edit.deterministic()) {
                baked.add(edit);
            } else {
                processed.add(hanging ? turnedOver(edit) : edit);
            }
        }
        List<Double> scales = scales(placement);
        IrisObjectRotation rotation = placement.getRotation() == null ? new IrisObjectRotation() : placement.getRotation();
        Map<Double, Integer> xAngles = angles(rotation.getXAxis(), rotation.isEnabled());
        Map<Double, Integer> zAngles = angles(rotation.getZAxis(), rotation.isEnabled());
        List<YChoice> yChoices = yChoices(angles(rotation.getYAxis(), rotation.isEnabled()));
        List<VariantWarp> warps = warps(placement);
        List<Boolean> images = placement.getMirror() == ObjectMirror.RANDOM ? List.of(false, true) : List.of(false);
        boolean tiltX = rotation.getXAxis() == null || rotation.getXAxis().onlyQuarterTurns();
        boolean tiltZ = rotation.getZAxis() == null || rotation.getZAxis().onlyQuarterTurns();
        List<PlannedVariant> variants = new ArrayList<>();
        List<PlannedVariant> shaped = new ArrayList<>();
        boolean reshaped = false;
        // The image loop is outermost so that a shortened list keeps as many of either side.
        for (boolean mirrored : images) {
            for (double scale : scales) {
                for (Map.Entry<Double, Integer> x : xAngles.entrySet()) {
                    for (Map.Entry<Double, Integer> z : zAngles.entrySet()) {
                        for (YChoice y : yChoices) {
                            for (VariantWarp warp : warps) {
                                VariantSpec.Rotation spin = new VariantSpec.Rotation(x.getKey(), y.residue(), z.getKey());
                                VariantSpec.Builder spec = VariantSpec.builder()
                                        .scale(scale)
                                        .warp(warp)
                                        .snow(Math.max(0, Math.min(1, placement.getSnow())))
                                        .edits(baked)
                                        .preventLeafDecay(preventLeafDecay)
                                        .mirrored(mirrored)
                                        .hanging(hanging);
                                reshaped |= scale != 1 || !spin.none() || warp != null || mirrored;
                                long weight = (long) x.getValue() * z.getValue() * y.weight();
                                variants.add(new PlannedVariant(spec.rotation(spin).build(), y.quarters(), weight));
                                VariantSpec.Rotation square = new VariantSpec.Rotation(tiltX ? x.getKey() : 0, 0, tiltZ ? z.getKey() : 0);
                                shaped.add(new PlannedVariant(spec.rotation(square).build(), y.nearestQuarters(), weight));
                            }
                        }
                    }
                }
            }
        }
        int planned = variants.size();
        if (planned > MAX_VARIANTS) {
            variants = subset(variants);
            shaped = subset(shaped);
        }
        if (reshaped) {
            diagnostics.add(new ExportDiagnostic(ExportDiagnostic.Severity.INFO, ExportLimit.OBJECT_VARIANT, resource,
                    "Rotation, scale, warp and mirror export as " + variants.size() + " fixed variants"
                            + (planned > variants.size() ? " out of " + planned : "")));
        }
        return new Plan(variants, shaped, processed);
    }

    static Map<Double, Integer> angles(IrisAxisRotationClamp clamp, boolean enabled) {
        Map<Double, Integer> angles = new TreeMap<>();
        if (!enabled || clamp == null || !clamp.isEnabled()) {
            angles.put(0.0, 1);
            return angles;
        }
        if (clamp.isForceLock() || clamp.isLocked()) {
            angles.put(normalize(clamp.getMax()), 1);
            return angles;
        }
        boolean unlimited = clamp.isUnlimited();
        double interval = unlimited ? Math.max(1, clamp.getInterval()) : clamp.getInterval() <= 0 ? 1 : clamp.getInterval();
        double low = Math.min(clamp.getMin(), clamp.getMax());
        double high = Math.max(clamp.getMin(), clamp.getMax());
        for (int spin = 0; spin < SPIN_STEPS; spin++) {
            double angle = (interval * Math.ceil(spin / interval)) % FULL_TURN;
            if (!unlimited) {
                angle = Math.max(low, Math.min(high, angle));
            }
            angles.merge(normalize(angle), 1, Integer::sum);
        }
        return angles;
    }

    static List<YChoice> yChoices(Map<Double, Integer> angles) {
        Map<Double, Map<Integer, Integer>> residues = new TreeMap<>();
        for (Map.Entry<Double, Integer> angle : angles.entrySet()) {
            int quarter = (int) Math.floor(angle.getKey() / QUARTER) % 4;
            double residue = round(angle.getKey() - quarter * QUARTER);
            residues.computeIfAbsent(residue, ignored -> new TreeMap<>()).merge(quarter, angle.getValue(), Integer::sum);
        }
        List<YChoice> choices = new ArrayList<>();
        for (Map.Entry<Double, Map<Integer, Integer>> residue : residues.entrySet()) {
            Map<Integer, Integer> quarters = residue.getValue();
            int first = quarters.values().iterator().next();
            boolean even = true;
            int total = 0;
            for (int count : quarters.values()) {
                even &= count == first;
                total += count;
            }
            if (even) {
                choices.add(new YChoice(residue.getKey(), List.copyOf(quarters.keySet()), total));
                continue;
            }
            for (Map.Entry<Integer, Integer> quarter : quarters.entrySet()) {
                choices.add(new YChoice(residue.getKey(), List.of(quarter.getKey()), quarter.getValue()));
            }
        }
        return choices;
    }

    private List<Double> scales(IrisObjectPlacement placement) {
        IrisObjectScale scale = placement.getScale();
        if (scale == null) {
            return List.of(dimension == null ? 1.0 : dimension.getAllObjectScaleFactor());
        }
        if (!scale.shouldScale()) {
            return List.of(1.0);
        }
        if (scale.getSize() != 1) {
            return List.of(scale.getSize());
        }
        if (scale.getMinimumScale() == scale.getMaximumScale()) {
            return List.of(scale.getMinimumScale());
        }
        int count = Math.max(1, Math.min(scale.getVariations(), MAX_SCALE_VARIANTS));
        List<Double> scales = new ArrayList<>(count);
        double step = (scale.getMaximumScale() - scale.getMinimumScale()) / count;
        for (int index = 0; index < count; index++) {
            scales.add(scale.getMinimumScale() + step * index);
        }
        return scales;
    }

    private List<VariantWarp> warps(IrisObjectPlacement placement) {
        IrisGeneratorStyle style = placement.getWarp();
        List<VariantWarp> warps = new ArrayList<>(WARP_VARIANTS);
        if (style == null || style.isFlat()) {
            warps.add(null);
            return warps;
        }
        String key = ContentIds.hash(GSON.toJson(style));
        CNG generator = style.create(new RNG(ContentIds.seed(key)), data.standalonePackRuntime());
        double half = style.getMultiplier() / 2;
        WarpField field = (x, y, z) -> generator.fitDouble(-half, half, x, y, z);
        for (int index = 0; index < WARP_VARIANTS; index++) {
            warps.add(new VariantWarp(key, index, field));
        }
        return warps;
    }

    private static ObjectEdit edit(IrisObjectReplace replace) {
        if (replace == null || replace.getReplace() == null || replace.getReplace().getPalette() == null) {
            return null;
        }
        List<VanillaBlockState> find = new ArrayList<>();
        for (IrisBlockData block : replace.getFind()) {
            VanillaBlockState state = state(block);
            if (state != null) {
                find.add(state);
            }
        }
        List<WeightedState> palette = new ArrayList<>();
        for (IrisBlockData block : replace.getReplace().getPalette()) {
            VanillaBlockState state = state(block);
            if (state != null) {
                palette.add(new WeightedState(state, Math.max(1, block.getWeight())));
            }
        }
        if (find.isEmpty() || palette.isEmpty()) {
            return null;
        }
        return new ObjectEdit(find, replace.isExact(), palette, Math.max(0, Math.min(1, replace.getChance())));
    }

    private static VanillaBlockState state(IrisBlockData block) {
        if (block == null) {
            return null;
        }
        try {
            return VanillaBlockState.parse(block.stateKey());
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static ObjectEdit turnedOver(ObjectEdit edit) {
        return new ObjectEdit(edit.find().stream().map(ObjectVariantBaker::turnedOver).toList(), edit.exact(),
                edit.replace().stream().map(state -> new WeightedState(ObjectVariantBaker.turnedOver(state.state()), state.weight())).toList(),
                edit.chance());
    }

    private static List<PlannedVariant> subset(List<PlannedVariant> variants) {
        List<PlannedVariant> kept = new ArrayList<>(MAX_VARIANTS);
        for (int index = 0; index < MAX_VARIANTS; index++) {
            kept.add(variants.get((int) ((long) index * variants.size() / MAX_VARIANTS)));
        }
        return kept;
    }

    private static double normalize(double angle) {
        return round(((angle % FULL_TURN) + FULL_TURN) % FULL_TURN);
    }

    private static double round(double value) {
        return Math.round(value * ANGLE_PRECISION) / ANGLE_PRECISION;
    }

    /** @param shaped {@code variants} one by one as objects take them that only turn by quarters */
    record Plan(List<PlannedVariant> variants, List<PlannedVariant> shaped, List<ObjectEdit> processorEdits) {
    }

    record PlannedVariant(VariantSpec spec, List<Integer> quarters, long weight) {
    }

    record YChoice(double residue, List<Integer> quarters, int weight) {
        List<Integer> nearestQuarters() {
            int over = IrisObjectRotation.nearestQuarter(residue);
            return quarters.stream().map(quarter -> (quarter + over) % 4).sorted().toList();
        }
    }
}
