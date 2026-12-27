/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.generation.procedural.VariantSize;
import art.arcane.iris.pack.PackLimits;
import art.arcane.volmlib.util.math.RNG;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import it.unimi.dsi.fastutil.ints.IntSets;

import java.util.List;
import java.util.Optional;

/**
 * Works out the room a variant can take at most, from its parts and decorations and without a block of it. Whatever
 * only takes blocks away is left out, so the variant is never larger.
 */
final class SizeBound {
    /** How far from the blocks of its role one that joins two others may lie: beside one that joins two itself. */
    private static final int JOINT_REACH = 2;

    private final PartCanvas canvas;
    private final VariantRecipe recipe;
    private final ReachedLayers parts;
    /** Whether rubble may put blocks of any role anywhere inside the object. */
    private final boolean scattered;
    private final int joints;
    private final ReachedBox whole;
    private final ReachedBox all = new ReachedBox();
    /** The columns something may stand in on the ground, where GROUND decorations spread from. */
    private final ReachedBox foot = new ReachedBox();
    /** The lowest layer above the ground lies somewhere from 0 up to here. */
    private final int deepest;

    private SizeBound(PartCanvas canvas, VariantRecipe recipe, long variantSeed) {
        this.canvas = canvas;
        this.recipe = recipe;
        this.parts = canvas.reached();
        this.scattered = recipe.decay() > 0;
        this.joints = recipe.definition().joinsAnything() ? JOINT_REACH : 0;
        this.whole = parts.between(IntSets.emptySet(), Integer.MIN_VALUE, Integer.MAX_VALUE);
        this.deepest = ObjectBaker.sinkDepth(whole.height(), recipe.definition().sink().sample(new RNG(variantSeed + ObjectBaker.SINK_SEED_SALT), 0));
        all.add(whole);
        ReachedBox cleared = ReachedBox.around(canvas.cleared());
        all.add(cleared.minX(), recipe.decay() > 0 ? Math.min(cleared.minY(), whole.minY()) : whole.minY(), cleared.minZ(),
                cleared.maxX(), whole.maxY(), cleared.maxZ());
        foot.add(0, 0, 0, 0, 0, 0);
        foot.add(around(IntSets.emptySet(), 0, deepest));
    }

    /** The box around the blocks of these roles in the layers from {@code low} to {@code high}; no roles means all of them. */
    private ReachedBox around(IntSet roles, int low, int high) {
        ReachedBox box = scattered ? whole : parts.between(roles, low - joints, high + joints).widened(joints, joints);
        return box.cut(whole, low, high);
    }

    /** Empty when it has no blocks. */
    static Optional<VariantSize> of(VariantRecipe recipe, EmbeddedObjects.Drawn objects, RNG rng) {
        long variantSeed = rng.nextLong();
        // Built parts, objects and copies on a surface look at the blocks that are there already.
        PartCanvas canvas = recipe.definition().looksAtBlocks() ? new PartCanvas() : new MeasuringCanvas();
        new PartGrower(canvas, recipe, objects).growRoots(variantSeed);
        SizeBound bound = new SizeBound(canvas, recipe, variantSeed);
        if (bound.all.isEmpty()) {
            return Optional.empty();
        }
        ProceduralWear wear = recipe.definition().wear();
        if (recipe.decay() > 0 && wear != null) {
            bound.decorate(wear.overgrowth(), variantSeed + ObjectBaker.WEAR_SEED_SALT + WearPass.OVERGROWTH_SEED_SALT);
        }
        bound.decorate(recipe.definition().decorations(), variantSeed + ObjectBaker.DECORATION_SEED_SALT);
        return Optional.of(bound.size());
    }

    private void decorate(List<ProceduralDecoration> decorations, long seed) {
        for (int index = 0; index < decorations.size(); index++) {
            ProceduralDecoration decoration = decorations.get(index);
            if (!recipe.choice(decoration).isSet() || !recipe.holds(decoration.when())) {
                continue;
            }
            IntSet roles = new IntOpenHashSet();
            for (String role : decoration.on()) {
                roles.add(canvas.role(role));
            }
            switch (decoration.at()) {
                case ABOVE, TOP -> beside(roles, 0, 1, 1);
                case BELOW, BOTTOM -> beside(roles, 0, -strand(decoration), -1);
                case SIDE -> beside(roles, 1, 1 - strand(decoration), 0);
                case TIPS -> tips(roles);
                case GROUND -> ground(decoration.radius().sample(new RNG(seed + index * Decorator.DECORATION_SEED_STRIDE), 0));
            }
        }
    }

    /** How long a strand gets at most; none grows into the ground. */
    private int strand(ProceduralDecoration decoration) {
        return (int) Math.max(1, Math.round(Math.min(whole.maxY() + 1, decoration.length().highestAtStart())));
    }

    /** Takes in what is put {@code low} to {@code high} layers from the blocks of these roles, so far to each side; none of it lies below the ground. */
    private void beside(IntSet roles, int sideways, int low, int high) {
        ReachedBox decorated = around(roles, -high, whole.maxY()).widened(sideways, 0);
        if (!decorated.isEmpty()) {
            all.add(decorated.minX(), Math.max(0, decorated.minY() + low), decorated.minZ(), decorated.maxX(), decorated.maxY() + high, decorated.maxZ());
        }
        foot.add(around(roles, -high, deepest - low).widened(sideways, 0));
    }

    private void tips(IntSet roles) {
        for (PartCanvas.Tip tip : canvas.tips()) {
            if (roles.isEmpty() || roles.contains(tip.role())) {
                int x = tip.x() + (int) Math.round(tip.heading()[0]);
                int y = tip.y() + (int) Math.round(tip.heading()[1]);
                int z = tip.z() + (int) Math.round(tip.heading()[2]);
                if (y >= 0) {
                    all.add(x, y, z, x, y, z);
                }
                if (y >= 0 && y <= deepest) {
                    foot.add(x, y, z, x, y, z);
                }
            }
        }
    }

    private void ground(double radius) {
        if (radius > PackLimits.MAX_PROCEDURAL_GROUND_RADIUS) throw new IllegalArgumentException("Ground decoration radius too large");
        ReachedBox spread = foot.widened((int) Math.floor(Math.max(0, radius)), 0);
        foot.add(spread);
        all.add(spread.minX(), 0, spread.minZ(), spread.maxX(), deepest, spread.maxZ());
    }

    /** Where {@link ObjectBaker} puts the box around the origin of the object, with every layer it could be lower or higher. */
    private VariantSize size() {
        int height = all.height();
        return new VariantSize(all.width(), height, all.depth(), all.minY() - deepest - height / 2 + 1, all.maxY() + 1, false);
    }
}
