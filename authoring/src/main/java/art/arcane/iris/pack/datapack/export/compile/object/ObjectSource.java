package art.arcane.iris.pack.datapack.export.compile.object;

import art.arcane.iris.generation.decoration.tree.TreeGrounding;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.pack.datapack.export.StructureTemplateEncoder;
import art.arcane.iris.pack.datapack.export.TemplateBlock;
import art.arcane.iris.pack.datapack.export.TemplateCell;
import art.arcane.iris.pack.datapack.export.TemplateVolume;
import art.arcane.iris.pack.datapack.export.VanillaBlockState;
import art.arcane.iris.pack.datapack.export.compile.BlockStateResolver;
import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.ObjectFixture;
import art.arcane.volmlib.util.math.Vector3i;
import art.arcane.volmlib.util.nbt.tag.CompoundTag;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.ToIntFunction;

/** @param held what blocks of the volume hold, by where they are */
public record ObjectSource(TemplateVolume volume, int baseY, TreeRoots roots, Map<TemplateCell, HeldContents> held) {
    private static final Comparator<TemplateCell> CELL_ORDER = Comparator
            .comparingInt(TemplateCell::y)
            .thenComparingInt(TemplateCell::x)
            .thenComparingInt(TemplateCell::z);

    public ObjectSource(TemplateVolume volume, int baseY, TreeRoots roots) {
        this(volume, baseY, roots, Map.of());
    }

    public ObjectSource {
        Objects.requireNonNull(volume, "Object volume");
        Objects.requireNonNull(roots, "Object roots");
        held = Map.copyOf(held);
        if (baseY > 0) {
            throw new IllegalArgumentException("Object base offset must not be positive, got " + baseY);
        }
    }

    public static ObjectSource of(IrisObject object, String resource, BlockStateResolver states, FixtureCompiler fixtures,
                                  List<ExportDiagnostic> diagnostics) {
        List<TemplateBlock> blocks = StructureTemplateEncoder.blocks(object, resource, states, diagnostics);
        List<TemplateCell> cleared = StructureTemplateEncoder.cleared(object, blocks);
        Vector3i center = object.getCenter();
        List<TemplateCell> cells = new ArrayList<>(cleared);
        blocks.forEach(block -> cells.add(new TemplateCell(block.x(), block.y(), block.z())));
        Axis x = Axis.of(cells, TemplateCell::x, object.getW(), center.getX());
        Axis z = Axis.of(cells, TemplateCell::z, object.getD(), center.getZ());
        int lowestY = 0;
        int highestY = object.getH() - 1;
        for (TemplateCell cell : cells) {
            lowestY = Math.min(lowestY, cell.y());
            highestY = Math.max(highestY, cell.y());
        }
        Shift shift = new Shift(x, z, lowestY, center);
        Map<TemplateCell, HeldContents> held = held(object, blocks, shift, resource, fixtures, diagnostics);
        List<TemplateBlock> placed = new ArrayList<>(blocks.size());
        Map<Long, TemplateBlock> byPosition = new HashMap<>(blocks.size() * 2);
        for (TemplateBlock block : blocks) {
            TemplateCell cell = shift.apply(new TemplateCell(block.x(), block.y(), block.z()));
            HeldContents contents = held.get(cell);
            CompoundTag nbt = contents != null && contents.fixture().single()
                    ? fixtures.tile(block.state(), contents.fixture(), resource, diagnostics).orElse(null)
                    : block.nbt();
            TemplateBlock shifted = new TemplateBlock(cell.x(), cell.y(), cell.z(), block.state().waterlogged(false), nbt);
            placed.add(shifted);
            byPosition.put(position(shifted.x(), shifted.y(), shifted.z()), shifted);
        }
        TreeRoots roots = roots(object.getTreeGrounding(), center, x, z, lowestY, byPosition);
        TemplateVolume volume = new TemplateVolume(x.size(), highestY - lowestY + 1, z.size(), placed,
                cleared.stream().map(shift::apply).toList(), List.of());
        return new ObjectSource(volume, lowestY, roots, held);
    }

    private static Map<TemplateCell, HeldContents> held(IrisObject object, List<TemplateBlock> blocks, Shift shift, String resource, FixtureCompiler fixtures,
                                                        List<ExportDiagnostic> diagnostics) {
        if (object.getDetails() == null) {
            return Map.of();
        }
        Map<IrisBlockVector, IrisBlockVector> supports = object.getAttachmentSupports();
        Map<TemplateCell, ObjectFixture> ordered = new TreeMap<>(CELL_ORDER);
        object.getDetails().fixtures().forEach((position, fixture) -> ordered.put(shift.cell(position), fixture));
        Map<TemplateCell, VanillaBlockState> states = new HashMap<>();
        blocks.forEach(block -> states.put(shift.apply(new TemplateCell(block.x(), block.y(), block.z())), block.state()));
        Map<TemplateCell, HeldContents> held = new HashMap<>();
        ordered.forEach((cell, fixture) -> {
            IrisBlockVector support = supports == null ? null : supports.get(shift.signed(cell));
            held.put(cell, new HeldContents(fixture, support == null ? null : shift.cell(support),
                    fixture.marker() == null || !states.containsKey(cell) ? List.of()
                            : fixtures.inhabitants(fixture.marker(), cell, states.get(cell), resource, diagnostics)));
        });
        return held;
    }

    private static TreeRoots roots(TreeGrounding grounding, Vector3i center, Axis x, Axis z, int lowestY, Map<Long, TemplateBlock> blocks) {
        if (grounding == null) {
            return TreeRoots.NONE;
        }
        List<TemplateBlock> cells = new ArrayList<>(grounding.roots().size());
        for (TreeGrounding.Root root : grounding.roots()) {
            TemplateBlock block = blocks.get(position(x.shift(root.x() + center.getX()), root.y() + center.getY() - lowestY,
                    z.shift(root.z() + center.getZ())));
            if (block != null) {
                cells.add(block);
            }
        }
        return new TreeRoots(cells, grounding.maxExtension());
    }

    private static long position(int x, int y, int z) {
        return ((long) (x & 0x1FFFFF) << 42) | ((long) (y & 0x1FFFFF) << 21) | (z & 0x1FFFFF);
    }

    /** From the cells of an object to those of its volume. */
    private record Shift(Axis x, Axis z, int lowestY, Vector3i center) {
        TemplateCell apply(TemplateCell cell) {
            return new TemplateCell(x.shift(cell.x()), cell.y() - lowestY, z.shift(cell.z()));
        }

        TemplateCell cell(IrisBlockVector signed) {
            return apply(new TemplateCell(signed.getBlockX() + center.getX(), signed.getBlockY() + center.getY(),
                    signed.getBlockZ() + center.getZ()));
        }

        IrisBlockVector signed(TemplateCell cell) {
            return new IrisBlockVector(cell.x() - x.center(), cell.y() + lowestY - center.getY(), cell.z() - z.center());
        }
    }

    private record Axis(int size, int center, int nominalCenter) {
        static Axis of(List<TemplateCell> cells, ToIntFunction<TemplateCell> coordinate, int size, int center) {
            int low = 0;
            int high = size - 1;
            for (TemplateCell cell : cells) {
                low = Math.min(low, coordinate.applyAsInt(cell));
                high = Math.max(high, coordinate.applyAsInt(cell));
            }
            if (low == 0 && high == size - 1) {
                return new Axis(size, center, center);
            }
            int reach = Math.max(center - low, high - center);
            return new Axis(reach * 2 + 1, reach, center);
        }

        int shift(int value) {
            return value - nominalCenter + center;
        }
    }
}
