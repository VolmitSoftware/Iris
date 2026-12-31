/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.built.BuildBox;
import art.arcane.iris.generation.procedural.built.BuildSite;
import art.arcane.iris.pack.PackLimits;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Grows a part tree onto a canvas: each part is drawn from where it sits on its parent, then its children grow from it.
 * Every part draws from its own seed, taken from its parent's in order, so adding a part only changes what grows after it.
 */
final class PartGrower {
    private int remainingParts = PackLimits.MAX_PROCEDURAL_PARTS;
    private final PartCanvas canvas;
    private final VariantRecipe recipe;
    private final EmbeddedObjects.Drawn objects;
    private final List<ProceduralChoice> open = new ArrayList<>();
    private final Set<Integer> rolledChoices = new HashSet<>();

    PartGrower(PartCanvas canvas, VariantRecipe recipe, EmbeddedObjects.Drawn objects) {
        this.canvas = canvas;
        this.recipe = recipe;
        this.objects = objects;
    }

    void growRoots(long seed) {
        RNG seeds = new RNG(seed);
        Handed root = new Handed(canvas.role(recipe.definition().defaultRole()), recipe.definition().joined() ? Boolean.TRUE : null);
        for (ProceduralPart part : recipe.definition().parts()) {
            growChild(part, PartShape.ROOT, root, seeds.nextLong(), 0);
        }
        if (!recipe.definition().warps().isEmpty() && !canvas.isEmpty()) {
            CanvasWarp.apply(canvas, recipe, seed);
        }
    }

    /** Grows a part that sits on its parent where its own 'at' and 'offset' say. */
    private void growChild(ProceduralPart part, PartShape parent, Handed handed, long seed, int nesting) {
        if (part == null) {
            return;
        }
        RNG rng = new RNG(seed + part.salt() * 65537L);
        double at = part.at() == null ? parent.defaultAt() : part.at().sample(rng, 0);
        PartSpot spot = parent.spotAt(at);
        if (part.offset() != null) {
            spot = spot.movedBy(part.offset().roll(rng));
        }
        boolean ownSpot = part.at() != null || part.offset() != null;
        grow(part, new Place(parent, spot, ownSpot, parent, parent.spotAt(at)), handed, rng, List.of(), nesting);
    }

    /** Grows a copy or an alternative at a spot its host picked, moved by its own 'at' and 'offset'. */
    private PartShape growPlaced(ProceduralPart part, Place place, Handed handed, RNG rng, List<Repeat> repeats, int nesting) {
        if (part.salt() != 0) rng = new RNG(rng.nextLong() + part.salt() * 65537L);
        Place own = part.at() == null ? place : place.slidTo(part.at().sample(rng, 0));
        if (part.offset() != null) {
            own = own.movedBy(part.offset().roll(rng));
        }
        return grow(part, own, handed, rng, repeats, nesting);
    }

    /**
     * Grows a part, then its children, then any branching it repeats from its own copy. Returns what others can grow
     * from; null when the part did not grow.
     */
    private PartShape grow(ProceduralPart part, Place place, Handed handed, RNG rng, List<Repeat> repeats, int nesting) {
        if (nesting > PackLimits.MAX_PROCEDURAL_PART_DEPTH || --remainingParts < 0) {
            throw new IllegalArgumentException("Procedural object exceeds nesting or copy budget");
        }
        if (!part.enabled() || !recipe.holds(part.when())) {
            return null;
        }
        double chance = part.chance().sample(rng, place.spot().parentT());
        if (chance < 1 && rng.nextDouble() >= chance) {
            return null;
        }
        Handed own = new Handed(part.role() == null || part.role().isBlank() ? handed.role() : canvas.role(part.role()),
                part.joined() == null ? handed.joined() : part.joined());
        PartFill fill = PartFill.of(canvas, part, own.role(), own.joined(), place.spot().parentT(), rng);
        if (!part.anchor().isBlank()) {
            double[] spot = place.spot().origin();
            canvas.anchor(new PartCanvas.CanvasAnchor(part.anchor(), PartCanvas.key((int) Math.round(spot[0]), (int) Math.round(spot[1]), (int) Math.round(spot[2])), BlockFace.SOUTH));
        }
        PartShape shape = shape(part, place, fill, rng, nesting);
        if (shape == null) {
            return null;
        }

        for (ProceduralPart child : part.children()) {
            growChild(child, shape, own, rng.nextLong(), nesting + 1);
        }
        for (Repeat repeat : repeats) {
            branch(repeat.branches(), shape, own, rng, repeat.depthLeft(), nesting);
        }
        return shape;
    }

    /** Draws the part's own shape. Without one, or with one that only places copies, others grow on its parent or its own spot. */
    private PartShape shape(ProceduralPart part, Place place, PartFill fill, RNG rng, int nesting) {
        PartSpot spot = place.spot();
        if (part.stem() != null) {
            return StemShape.grow(part.stem(), spot, fill, rng);
        }
        if (part.blob() != null) {
            return BlobShape.grow(part.blob(), spot, fill, rng);
        }
        if (part.field() != null) {
            return FieldShape.grow(part.field(), spot, fill, rng);
        }
        if (part.colony() != null) {
            return colony(part.colony(), spot, fill, rng, nesting);
        }
        if (part.hand() != null) {
            return hand(part.hand(), spot, fill, rng, nesting);
        }
        if (part.object() != null) {
            return objects.place(part.object(), part.role(), spot, fill, rng);
        }
        var built = part.built();
        if (built != null) {
            CanvasSite site = CanvasSite.at(spot, canvas, fill, place.parent().box(), recipe::holds);
            int quarters = part.quarterTurns();
            BuildSite turned = site.turned(quarters);
            BuildBox box = part.mirror() ? built.build(turned.mirrored(), rng).mirrored() : built.build(turned, rng);
            return new BuiltShape(site.onCanvas(box.turned(quarters)));
        }
        List<ProceduralChoice> choices = part.choose();
        if (!choices.isEmpty()) {
            // Finish this draw before recursing. A nested draw can reuse the same scratch list.
            open.clear();
            for (ProceduralChoice choice : choices) {
                ProceduralPart option = choice.part();
                if (option != null && option.enabled() && recipe.holds(option.when())) {
                    open.add(choice);
                }
            }
            return choose(part, place, Handed.by(fill), rng, nesting);
        }
        if (part.branches() != null) {
            branch(part.branches(), place.parent(), Handed.by(fill), rng, part.branches().depth(), nesting);
        } else if (part.cluster() != null) {
            cluster(part.cluster(), place, fill, rng, nesting);
        }
        return place.ownSpot() ? new SpotShape(spot) : place.parent();
    }

    /** Grows one of the alternatives whose conditions hold. */
    private PartShape choose(ProceduralPart part, Place place, Handed handed, RNG rng, int nesting) {
        double roll = rng.nextDouble();
        int partId = recipe.outline().idOf(part);
        if (rolledChoices.add(partId)) {
            roll = recipe.choiceRoll(partId, part.salt());
        }
        ProceduralChoice chosen = VariantRecipe.drawn(open, ProceduralChoice::weight, roll);
        if (chosen == null || chosen.part().isEmpty()) {
            return null;
        }
        return growPlaced(chosen.part(), place, handed, new RNG(rng.nextLong()), List.of(), nesting + 1);
    }

    private PartShape colony(PartColony colony, PartSpot spot, PartFill fill, RNG rng, int nesting) {
        ColonyShape shape = ColonyShape.grow(colony, spot, fill, rng);
        onEach(shape.twigs(), colony.part(), fill, rng, nesting);
        return shape;
    }

    private PartShape hand(PartHand hand, PartSpot spot, PartFill fill, RNG rng, int nesting) {
        HandShape shape = HandShape.grow(hand, spot, fill, rng);
        onEach(shape.digits(), hand.part(), fill, rng, nesting);
        return shape;
    }

    /** Grows a copy at the tip of every twig or finger. */
    private void onEach(List<PartShape> twigs, ProceduralPart part, PartFill fill, RNG rng, int nesting) {
        if (part != null) {
            for (PartShape twig : twigs) {
                growPlaced(part, Place.on(twig, twig.spotAt(1)), Handed.by(fill), new RNG(rng.nextLong()), List.of(), nesting + 1);
            }
        }
    }

    private void branch(PartBranches branches, PartShape parent, Handed handed, RNG rng, int depthLeft, int nesting) {
        if (branches.part() == null || depthLeft <= 0) {
            return;
        }
        List<Double> positions = BranchCopies.positions(branches, parent, rng);
        List<Repeat> repeats = depthLeft > 1 ? List.of(new Repeat(branches, depthLeft - 1)) : List.of();
        double azimuthOffset = branches.azimuthOffset().sample(rng, 0);
        for (int index = 0; index < positions.size(); index++) {
            double t = positions.get(index);
            PartSpot onParent = parent.spotAt(t);
            double pitch = branches.pitch().sample(rng, t);
            double[] heading = BranchCopies.heading(branches, onParent, index, positions.size(), azimuthOffset, pitch, rng);
            PartSpot spot = new PartSpot(onParent.origin(), heading, t, parent.length(), Vectors.azimuth(heading));
            growPlaced(branches.part(), new Place(parent, spot, true, parent, onParent), handed, new RNG(rng.nextLong()), repeats, nesting + 1);
        }
    }

    private void cluster(PartCluster cluster, Place place, PartFill fill, RNG rng, int nesting) {
        if (cluster.part() == null) {
            return;
        }
        ClusterCopies copies = ClusterCopies.of(cluster, place.spot(), canvas, rng);
        int host = canvas.stands().current();
        for (int index = 0; index < copies.count(); index++) {
            canvas.stands().begin(host);
            ClusterCopies.Placed placed = copies.placed(index, rng);
            RNG copyRng = new RNG(rng.nextLong());
            PartSpot copySpot = placed.spot(cluster.tilt().sample(copyRng, placed.fromCenter()), copies.radius());
            Place copy = new Place(new SpotShape(copySpot), copySpot, true, place.host(), place.onHost());
            growPlaced(cluster.part(), copy, Handed.by(fill), copyRng, List.of(), nesting + 1);
        }
        canvas.stands().resume(host);
    }

    /**
     * Where a part grows.
     *
     * @param ownSpot whether the spot was picked for the part, so what grows on it stays there when it has no shape
     * @param host    what the part's 'at' is measured along
     * @param onHost  the spot on the host this place was picked from
     */
    private record Place(PartShape parent, PartSpot spot, boolean ownSpot, PartShape host, PartSpot onHost) {
        /** A spot of its own on {@code host}. */
        static Place on(PartShape host, PartSpot spot) {
            return new Place(new SpotShape(spot), spot, true, host, spot);
        }

        /** The same place {@code at} of the way along the host, keeping how far it stood off and any heading it was given. */
        Place slidTo(double at) {
            PartSpot next = host.spotAt(at);
            double[] origin = Vectors.add(next.origin(), Vectors.subtract(spot.origin(), onHost.origin()));
            boolean turned = !Arrays.equals(spot.heading(), onHost.heading());
            PartSpot slid = new PartSpot(origin, turned ? spot.heading() : next.heading(), next.parentT(), next.parentLength(),
                    turned ? spot.outward() : next.outward());
            return new Place(parent == host ? host : new SpotShape(slid), slid, true, host, next);
        }

        Place movedBy(double[] offset) {
            return new Place(parent, spot.movedBy(offset), true, host, onHost);
        }
    }

    /** What a part gives those that grow from it and set nothing of their own. */
    private record Handed(int role, Boolean joined) {
        static Handed by(PartFill fill) {
            return new Handed(fill.role(), fill.joined());
        }
    }

    /** A branching that repeats on the copies it grows, with how many more times it may. */
    private record Repeat(PartBranches branches, int depthLeft) {
    }
}
