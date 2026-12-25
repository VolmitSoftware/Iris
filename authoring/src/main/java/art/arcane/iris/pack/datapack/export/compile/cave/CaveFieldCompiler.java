package art.arcane.iris.pack.datapack.export.compile.cave;

import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.pack.datapack.export.compile.noise.StyleCompiler;
import art.arcane.iris.pack.datapack.export.ir.Field;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class CaveFieldCompiler {
    static final int CELL_XZ = 4;
    static final int CELL_Y = 4;
    static final double WALL_BAND = 0.03125;
    private static final double MIN_GAIN = 1.0 / 64.0;
    private static final double MAX_GAIN = 64.0;

    private static final long ROLL_SALT = 0x632B_E59BL;
    private static final double ROLL_ZOOM = 1.0 / 1.1;
    private static final int MAX_OVERLAP = 8;

    private final StyleCompiler styles;
    private final CaveProfileCompiler profiles;
    private final CaveInputs inputs;

    public CaveFieldCompiler(StyleCompiler styles, CaveInputs inputs) {
        this.styles = styles;
        this.profiles = new CaveProfileCompiler(styles, inputs);
        this.inputs = inputs;
    }

    public Optional<Field> compile(CaveSelection selection) {
        return union(selection).map(union -> new Field.Grid(union, CELL_XZ, CELL_Y));
    }

    private Optional<Field> union(CaveSelection selection) {
        Field union = null;
        for (int position = 0; position < selection.layers().size(); position++) {
            CaveLayer layer = selection.layers().get(position);
            List<Double> gains = layer.profiles().stream().map(this::gain).toList();
            List<Field> fields = new ArrayList<>(gains.size());
            for (CaveSource source : layer.profiles()) {
                fields.add(profiles.compile(source, gains.get(fields.size())));
            }
            Field caves = layer.index() instanceof Field.Const
                    ? layer.select(layer.index(), fields, new Field.Const(CaveProfileCompiler.SOLID))
                    : new CaveBorders("layer_" + position, layer, inputs.noises()).join(fields, gains);
            if (layer.roll() > 0) {
                caves = new Field.Binary(Field.BinaryOp.MAX, caves, roof(layer));
            }
            union = union == null ? caves : new Field.Binary(Field.BinaryOp.MIN, union, caves);
        }
        return Optional.ofNullable(union);
    }

    /** The height where noise ends the caves of a layer, as Iris rolls the top of its highest carving band. */
    private Field roof(CaveLayer layer) {
        Field noise = styles.compile(new IrisGeneratorStyle(NoiseStyle.SIMPLEX).zoomed(ROLL_ZOOM), ROLL_SALT, inputs.noises(), inputs.capabilities());
        double lowest = layer.maxY() - 2.0 * layer.roll() + Math.min(MAX_OVERLAP, layer.roll() / 3);
        Field roof = new Field.Shared("cave/roof", new Field.Curve(noise, List.of(
                new Field.Knot(0.0, new Field.Const(lowest), 2.0 * layer.roll()),
                new Field.Knot(1.0, new Field.Const(lowest + 2.0 * layer.roll()), 2.0 * layer.roll()))));
        return new Field.Binary(Field.BinaryOp.MUL, new Field.Const(WALL_BAND), new Field.Binary(Field.BinaryOp.SUB, inputs.blockY(), roof));
    }

    private double gain(CaveSource source) {
        Optional<CaveInterior> interior = profiles.interior(source);
        if (interior.isEmpty()) {
            return 1.0;
        }
        double band = WallShellCalibrator.band(interior.get(), inputs.noises().byReference(), inputs.capabilities().target());
        return band > 0.0 ? Math.clamp(WALL_BAND / band, MIN_GAIN, MAX_GAIN) : 1.0;
    }
}
