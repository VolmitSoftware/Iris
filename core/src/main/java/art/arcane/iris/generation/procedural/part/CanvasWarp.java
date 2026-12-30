package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.pack.PackLimits;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;

import static art.arcane.iris.generation.procedural.part.PartCanvas.*;

/** A warp works on the occupied cells, even for the size pass. No sampling of the empty volume between them. */
final class CanvasWarp {
    private final CNG field;
    final double east, up, south;
    private final double fade;
    private final LongSet rooted;
    private final Long2FloatOpenHashMap samples = new Long2FloatOpenHashMap();

    private CanvasWarp(PartCanvas canvas, VariantRecipe recipe, ProceduralWarp warp, RNG rng) {
        east = strength(warp.x(), rng);
        up = strength(warp.y(), rng);
        south = strength(warp.z(), rng);
        fade = Math.clamp(warp.fade().sample(rng, 0), 0, PackLimits.MAX_PROCEDURAL_REACH);
        field = warp.mode() == WarpMode.NOISE || warp.mode() == WarpMode.ERODE || warp.mask() != null && warp.mask().threshold() > 0
                ? warp.noise().create(recipe.definition().seed() + warp.salt(), recipe.noise()) : null;
        String root = recipe.definition().rootRole();
        if (root != null && up != 0) {
            rooted = new LongOpenHashSet();
            canvas.cells().forEach((at, cell) -> {
                if (y(at) <= 0 && root.equals(canvas.roleName(cell.role()))) rooted.add(key(x(at), 0, z(at)));
            });
        } else {
            rooted = LongSets.EMPTY_SET;
        }
    }

    private static double strength(ProceduralValue amount, RNG rng) {
        return Math.clamp(amount.sample(rng, 0), -PackLimits.MAX_PROCEDURAL_SHIFT, PackLimits.MAX_PROCEDURAL_SHIFT);
    }

    static void apply(PartCanvas canvas, VariantRecipe recipe, long seed) {
        var warps = recipe.definition().warps();
        if (warps.size() > PackLimits.MAX_PROCEDURAL_WARPS) throw new IllegalArgumentException("Too many warps");
        for (int i = 0; i < warps.size(); i++) {
            ProceduralWarp warp = warps.get(i);
            if (!warp.enabled() || !recipe.holds(warp.when()) || warp.mode() == WarpMode.NOISE && warp.noise().isFlat()) continue;
            CanvasWarp step = new CanvasWarp(canvas, recipe, warp, new RNG(seed + 91009L + i + 65537L * warp.salt()));
            if (warp.mode() == WarpMode.NOISE && step.east == 0 && step.up == 0 && step.south == 0) continue;
            canvas.sample((long) WarpStep.PASSES * (canvas.cells().size() + canvas.cleared().size()));
            if (warp.mode() == WarpMode.NOISE && warp.mask() == null) {
                canvas.warp(step::move);
            } else {
                new CanvasModifier(canvas, warp, step, new RNG(seed + 91031L + i + 65537L * warp.salt())).apply();
            }
        }
    }

    float sample(int u, int v) {
        long address = key(u, 0, v);
        float value = samples.getOrDefault(address, Float.NaN);
        if (Float.isNaN(value)) {
            value = (float) field.noise(u, v);
            if (!Float.isFinite(value)) throw new IllegalArgumentException("Non-finite object warp noise");
            samples.put(address, value);
        }
        return value;
    }

    long move(long key) {
        WarpStep point = new WarpStep(x(key), y(key), z(key));
        boolean fixed = up != 0 && rooted.contains(key(point.x(), 0, point.z()));
        for (int pass = 0; pass < WarpStep.PASSES; pass++) {
            double amount = point.strength(pass, east, up, south, fade, fixed);
            if (amount == 0) continue;
            int u = point.u(pass), v = point.v(pass);
            float value = sample(u, v);
            point.shift(pass, amount, value);
        }
        return key(point.x(), point.y(), point.z());
    }
}
