package art.arcane.iris.pack.datapack.export.compile.cave;

import art.arcane.iris.pack.datapack.export.ir.DimensionDef;
import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.pack.datapack.export.ir.ExportLimit;
import art.arcane.iris.pack.datapack.export.ir.Field;
import art.arcane.iris.pack.datapack.export.lower.FieldDomains;

import java.util.Objects;
import java.util.Optional;

public final class DeepCaveCompiler {
    static final int LAVA_LINE = -54;
    static final String FIELD = "cave/field";
    static final String OPENING = "cave/deep_opening";
    static final int SEA_WALL = 4;
    private static final double OPEN_MARGIN = Math.nextUp(Float.MIN_VALUE);
    private static final Field OPEN = new Field.Const(1.0);
    private static final Field INSIDE = new Field.Const(0.0);
    private static final Field CLOSED = new Field.Const(CaveProfileCompiler.SOLID);
    private static final Field UNMASKED = new Field.Const(-FieldDomains.CONSTANT_LIMIT);

    private final CaveInputs inputs;
    private final Field blockY;

    public DeepCaveCompiler(CaveInputs inputs) {
        this.inputs = Objects.requireNonNull(inputs);
        this.blockY = inputs.blockY();
    }

    public Optional<DeepCaves> compile(Field.Shared field, CaveSelection selection) {
        Optional<Zone> found = zone(selection);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        Zone zone = found.get();
        inputs.diagnostics().add(new ExportDiagnostic(ExportLimit.DEEP_CAVE_LAYERS, inputs.resource(),
                "Caves between Y " + zone.low() + " and Y " + zone.high() + " open in the material pass, so they get wall palettes but no floor or ceiling layers"));
        Field wall = inputs.lavaSea() ? seaWall() : INSIDE;
        Field closed = new Field.Binary(Field.BinaryOp.MAX, inside(zone, INSIDE, CLOSED), wall);
        Field opened = new Field.Binary(Field.BinaryOp.MAX, field, closed);
        Field.Shared opening = new Field.Shared(OPENING,
                new Field.Gate(new Field.Binary(Field.BinaryOp.SUB, new Field.Const(OPEN_MARGIN), opened), OPEN));
        Field solid = new Field.Binary(Field.BinaryOp.MAX, opening, wall);
        Field mask = new Field.Binary(Field.BinaryOp.ADD, solid, inside(zone, INSIDE, UNMASKED));
        return Optional.of(new DeepCaves(new Field.Binary(Field.BinaryOp.MAX, field, mask), opening));
    }

    /** Keeps the rock under a lava sea closed. An air cave that reaches the sea would leave lava hanging over it. */
    private Field seaWall() {
        Field underSea = new Field.Binary(Field.BinaryOp.SUB, new Field.Const(DimensionDef.seaLevel(inputs.fluidHeight())), inputs.surface());
        Field nearFloor = new Field.Binary(Field.BinaryOp.ADD, new Field.Binary(Field.BinaryOp.SUB, blockY, inputs.surface()), new Field.Const(SEA_WALL));
        return new Field.Gate(underSea, new Field.Gate(nearFloor, CLOSED));
    }

    private Optional<Zone> zone(CaveSelection selection) {
        int high = Math.min(line() - 1, inputs.maxY());
        int low = inputs.minY();
        int deepest = Integer.MAX_VALUE;
        for (CaveSource source : selection.sources()) {
            deepest = Math.min(deepest, CaveProfileCompiler.floor(inputs, source));
            if (source.profile().isAllowLava()) {
                low = Math.max(low, inputs.lavaY() + 1);
            }
        }
        if (high < low || high < deepest) {
            return Optional.empty();
        }
        return Optional.of(new Zone(low, high));
    }

    /** Minecraft fills an opening in the final density with lava below this height. */
    private int line() {
        int seaLevel = DimensionDef.seaLevel(inputs.fluidHeight());
        return inputs.lavaSea() ? seaLevel : Math.min(LAVA_LINE, seaLevel);
    }

    private Field inside(Zone zone, Field inRange, Field outOfRange) {
        return new Field.RangeIf(blockY, zone.low(), zone.high() + 1.0, inRange, outOfRange);
    }

    public record DeepCaves(Field router, Field.Shared opening) {
        public DeepCaves {
            Objects.requireNonNull(router);
            Objects.requireNonNull(opening);
        }
    }

    private record Zone(int low, int high) {
    }
}
