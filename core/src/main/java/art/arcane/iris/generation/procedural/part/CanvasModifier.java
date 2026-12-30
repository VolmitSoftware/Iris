package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.generation.procedural.built.BuildRole;
import art.arcane.iris.pack.PackLimits;
import art.arcane.volmlib.util.math.RNG;
import it.unimi.dsi.fastutil.longs.*;

import java.util.Arrays;
import java.util.function.LongUnaryOperator;
import java.util.function.LongPredicate;

import static art.arcane.iris.generation.procedural.part.PartCanvas.*;

/** Evaluate selections against a snapshot, so traversal order cannot change a mask. */
final class CanvasModifier {
    private final PartCanvas canvas;
    private final ProceduralWarp settings;
    private final WarpMode mode;
    private final CanvasWarp noise;
    private final double amount, span;
    private final int px, py, pz;
    private final LongSet selected;
    private final LongSet connected;
    private final LongSet reserved;

    CanvasModifier(PartCanvas canvas, ProceduralWarp settings, CanvasWarp noise, RNG rng) {
        this.canvas = canvas;
        this.settings = settings;
        this.mode = settings.mode();
        this.noise = noise;
        amount = Math.clamp(settings.amount().sample(rng, 0), -180, 180);
        span = Math.clamp(settings.span().sample(rng, 0), 1, PackLimits.MAX_PROCEDURAL_REACH);
        px = settings.pivotX();
        py = settings.pivotY();
        pz = settings.pivotZ();
        WarpMask mask = settings.mask();
        reserved = mask != null && mask.protectAccess() ? access() : LongSets.EMPTY_SET;
        connected = mask != null && mask.region() == WarpRegion.CONNECTED ? flood() : null;
        selected = mask == null ? null : new LongOpenHashSet();
        if (mask != null) {
            LongPredicate paint = stencil(mask);
            canvas.cells().forEach((at, cell) -> {
                if (!reserved.contains(at) && (paint.test(at) && matches(at, cell, mask)) != mask.invert()) selected.add(at);
            });
        }
    }

    private LongSet access() {
        LongSet access = protectedCells();
        access.addAll(canvas.cleared());
        access.addAll(canvas.supports().keySet());
        access.addAll(canvas.supports().values());
        canvas.cells().forEach((at, cell) -> {
            BuildRole role = BuildRole.of(canvas.roleName(cell.role()));
            if (canvas.isIndoors(at) || role != null && role.protectsAccess()) {
                access.add(at);
                if (role == BuildRole.DOOR) {
                    access.add(key(x(at) + 1, y(at), z(at)));
                    access.add(key(x(at) - 1, y(at), z(at)));
                    access.add(key(x(at), y(at), z(at) + 1));
                    access.add(key(x(at), y(at), z(at) - 1));
                }
            }
        });
        return access;
    }

    private LongPredicate stencil(WarpMask mask) {
        var rows = mask.stencil();
        if (rows.isEmpty()) return at -> true;
        if (!mask.validStencil()) throw new IllegalArgumentException("Invalid painted mask");
        var across = new java.util.IntSummaryStatistics();
        var down = new java.util.IntSummaryStatistics();
        for (long at : canvas.cells().keySet()) {
            across.accept(x(at));
            down.accept(mask.overhead() ? z(at) : -y(at));
        }
        return at -> {
            int row = ModifierMath.pixel(mask.overhead() ? z(at) : -y(at), down.getMin(), down.getMax(), rows.size());
            String line = rows.get(row);
            return line.charAt(ModifierMath.pixel(x(at), across.getMin(), across.getMax(), line.length())) == '1';
        };
    }

    private boolean matches(long at, Cell cell, WarpMask mask) {
        return y(at) >= mask.bottom() && y(at) <= mask.top()
                && (mask.on().isEmpty() || mask.on().contains(canvas.roleName(cell.role())))
                && (connected == null || connected.contains(at))
                && region(at, mask.region(), canvas.cells().keySet())
                && (mask.threshold() <= 0 || noise.sample(x(at), z(at)) >= mask.threshold());
    }

    private LongSet flood() {
        LongSet seen = new LongOpenHashSet();
        LongArrayFIFOQueue pending = new LongArrayFIFOQueue();
        long origin = key(px, py, pz);
        if (canvas.get(origin) != null) {
            pending.enqueue(origin);
            seen.add(origin);
        }
        while (!pending.isEmpty()) {
            long at = pending.dequeueLong();
            for (int axis = 0; axis < 3; axis++) {
                for (int sign = -1; sign <= 1; sign += 2) {
                    long next = key(x(at) + (axis == 0 ? sign : 0), y(at) + (axis == 1 ? sign : 0), z(at) + (axis == 2 ? sign : 0));
                    if (canvas.get(next) != null && seen.add(next)) pending.enqueue(next);
                }
            }
        }
        return seen;
    }

    private boolean region(long at, WarpRegion rule, LongSet blocks) {
        if (rule == WarpRegion.ALL || rule == WarpRegion.CONNECTED) return true;
        int x = x(at), y = y(at), z = z(at);
        return ModifierMath.region(rule,
                !blocks.contains(key(x - 1, y, z)) || !blocks.contains(key(x + 1, y, z)),
                !blocks.contains(key(x, y + 1, z)), !blocks.contains(key(x, y - 1, z)),
                !blocks.contains(key(x, y, z - 1)) || !blocks.contains(key(x, y, z + 1)),
                x - px, y - py, z - pz, span);
    }

    private boolean accepts(long at) { return selected == null || selected.contains(at); }

    void apply() {
        int steps = ModifierMath.count(mode, amount);
        if (mode == WarpMode.COLLAPSE) {
            collapse();
        } else if (ModifierMath.cuts(mode)) {
            if (steps != 0) cut(steps);
        } else if (ModifierMath.copies(mode)) {
            long[] keys = canvas.cells().keySet().toLongArray();
            canvas.sample((long) keys.length * steps);
            Arrays.sort(keys);
            for (long at : keys) {
                if (!accepts(at)) continue;
                for (int i = 1; i <= steps; i++) canvas.copy(at, transform(at, i));
            }
        } else {
            canvas.warp(resolve());
        }
    }

    private void collapse() {
        long[] points = canvas.cells().keySet().toLongArray();
        LongArrays.quickSort(points, (a, b) -> Integer.compare(y(a), y(b)));
        Long2IntOpenHashMap tops = new Long2IntOpenHashMap();
        Long2LongOpenHashMap moved = new Long2LongOpenHashMap();
        for (long at : points) {
            long column = key(x(at), 0, z(at));
            int level = accepts(at) ? ModifierMath.fallen(y(at), py, tops.getOrDefault(column, py - 1), amount) : y(at);
            if (reserved.contains(key(x(at), level, z(at)))) level = y(at);
            tops.put(column, level);
            if (level != y(at)) moved.put(at, key(x(at), level, z(at)));
        }
        canvas.warp(at -> moved.getOrDefault(at, at));
    }

    private long transform(long at, int copy) {
        if (!accepts(at)) return at;
        long target = destination(at, copy);
        return reserved.contains(target) ? at : target;
    }

    private long destination(long at, int copy) {
        if (mode == WarpMode.NOISE) return noise.move(at);
        ModifierMath point = new ModifierMath(x(at), y(at), z(at));
        point.move(mode, amount, span, px, py, pz, noise.east, noise.up, noise.south, copy);
        return key(point.x(), point.y(), point.z());
    }

    /** A fixed block always wins. A blocked move also blocks anything that wanted its old position. */
    private LongUnaryOperator resolve() {
        boolean compress = ModifierMath.compresses(mode);
        LongSet protectedCells = compress ? protectedCells() : null;
        Long2LongOpenHashMap incoming = new Long2LongOpenHashMap();
        LongArrayFIFOQueue blocked = new LongArrayFIFOQueue();
        for (long at : canvas.cells().keySet()) {
            long to = transform(at, 0);
            if (to == at || compress && protectedCells.contains(at)) {
                blocked.enqueue(at);
            } else if (!incoming.containsKey(to)) {
                incoming.put(to, at);
            } else {
                long old = incoming.get(to);
                incoming.put(to, Math.min(old, at));
                if (!compress) blocked.enqueue(Math.max(old, at));
            }
        }
        while (!blocked.isEmpty()) {
            long at = blocked.dequeueLong();
            if (incoming.containsKey(at)) {
                long source = incoming.remove(at);
                if (!compress) blocked.enqueue(source);
            }
        }
        Long2LongOpenHashMap moves = new Long2LongOpenHashMap();
        incoming.forEach((to, at) -> moves.put(at, to));
        // Contraction merges ordinary voxels. Anchors, stored items, and the unselected
        // part of the object retain their original locations even when a point folds onto them.
        if (compress) {
            for (long at : canvas.cells().keySet().toLongArray()) {
                if (!protectedCells.contains(at) && !moves.containsKey(at) && transform(at, 0) != at) canvas.remove(at);
            }
        }
        LongSet occupied = new LongOpenHashSet(canvas.cells().keySet());
        return at -> occupied.contains(at) ? moves.getOrDefault(at, at) : transform(at, 0);
    }

    private LongSet protectedCells() {
        LongSet fixed = new LongOpenHashSet(canvas.held().keySet());
        fixed.addAll(canvas.tiles().keySet());
        canvas.anchors().forEach(a -> fixed.add(a.key()));
        return fixed;
    }

    private void cut(int layers) {
        LongSet rest = new LongOpenHashSet(canvas.cells().keySet());
        LongSet edge = new LongOpenHashSet();
        LongSet protectedCells = protectedCells();
        for (int i = 0; i < layers; i++) {
            canvas.sample(rest.size());
            edge.clear();
            for (long at : rest) {
                if (mode != WarpMode.HOLLOW && (!accepts(at) || protectedCells.contains(at))) continue;
                if (region(at, ModifierMath.cutRegion(mode), rest)
                        && (mode != WarpMode.ERODE || noise.sample(x(at), z(at) + y(at)) >= 0.5)) edge.add(at);
            }
            if (edge.isEmpty()) break;
            rest.removeAll(edge);
        }
        for (long at : canvas.cells().keySet().toLongArray()) {
            if (accepts(at) && !protectedCells.contains(at) && rest.contains(at) == (mode == WarpMode.HOLLOW)) canvas.remove(at);
        }
    }
}
