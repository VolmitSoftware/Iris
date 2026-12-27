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

import art.arcane.iris.generation.procedural.part.HandCells.Paint;

import java.util.ArrayList;
import java.util.List;

/** The palm: the bones to the knuckles, the pads of the thumb and the hand's edge and the skin between the fingers, grown together to one body. */
final class HandPalmBody {
    private static final double HALF_THICKNESS = 0.05;
    /** How far the bones' surfaces flow into each other. */
    private static final double SOFTNESS = 0.042;
    /** What lies this many times that far off no longer matters. */
    private static final double FARTHEST_FLOW = 6;
    private static final double BARE = 0.15;
    private static final int NUMBERS = 9;
    /** The first piece of skin between two fingers belongs to the body. */
    private static final double SKIN_THICKNESS = 0.6;
    /** A palm that is cupped no more than this holds nothing. */
    private static final double FLAT = 0.25;
    /** The edge of a small bowl still stands this many blocks over the palm. */
    private static final double LOWEST_RIM = 1.6;
    /** How far the middle of a bowl lies lower, as a multiple of the palm's length. */
    private static final double SAG = 0.1;
    /** How high the fingers' roots close a bowl, as a share of its edge. */
    private static final double ROOTS = 0.75;

    /** Where the edge of a bowl swells, as multiples of the palm's width and length, the height of the edge and half the palm's thickness. */
    private record Swelling(double thumbward, double onward, double high, double thick) {
    }

    /** From the first finger around the ball of the thumb and the heel of the hand to the last finger. It is lowest beside the first finger. */
    private static final Swelling[] EDGE = {
            new Swelling(0.48, 0.74, 0.55, 0.85), new Swelling(0.47, 0.5, 0.9, 1.15), new Swelling(0.4, 0.26, 1.15, 1.35), new Swelling(0.22, 0.08, 0.8, 1.1),
            new Swelling(-0.04, 0.03, 0.65, 0.95), new Swelling(-0.28, 0.1, 0.8, 1.1), new Swelling(-0.45, 0.34, 1.05, 1.3), new Swelling(-0.5, 0.64, 0.65, 0.95)};

    private final HandSkeleton hand;
    private final HandForm form;
    private final HandFrame wrist;
    private final double halfThickness;
    private final double softness;
    /** From 0 for a flat palm to 1 for a bowl. */
    private final double deep;
    private final List<HandBone> bones = new ArrayList<>();
    /** The bones as numbers, {@link #NUMBERS} for each: where it starts, the way to its end, the square of its length, its radius there and how much wider it ends. */
    private final double[] numbers;

    HandPalmBody(HandSkeleton hand, double armRadius) {
        this.hand = hand;
        form = hand.form();
        wrist = hand.wrist();
        double size = form.size();
        halfThickness = size * HALF_THICKNESS * form.palmThickness() * (0.72 + 0.56 * form.flesh());
        softness = size * SOFTNESS * form.flesh();
        deep = Math.clamp((form.cup() - FLAT) / (1 - FLAT), 0, 1);
        double[] back = Vectors.scale(wrist.palm(), -1);
        double length = hand.palmLength();
        double radius = isBare(form) ? hand.fingerRadius() * 0.8 : halfThickness;
        for (int finger = 1; finger <= form.fingers(); finger++) {
            double[] knuckle = hand.knuckle(finger).at();
            double thumbward = Vectors.dot(Vectors.subtract(knuckle, wrist.at()), wrist.side());
            double[] from = wrist.point(thumbward * 0.5, length * 0.1, 0);
            double thin = Math.min(radius, hand.fingerRadius());
            if (deep > 0) {
                double[] middle = wrist.point(thumbward * 0.85, length * 0.55, -length * SAG * deep);
                bones.add(new HandBone(from, middle, radius, radius, back));
                bones.add(new HandBone(middle, knuckle, radius, thin, back));
            } else {
                bones.add(new HandBone(from, knuckle, radius, thin, back));
            }
        }
        if (bones.isEmpty()) {
            bones.add(new HandBone(wrist.at(), wrist.on(length).at(), radius, radius, back));
        }
        if (!isBare(form)) {
            pads(armRadius, back);
        }
        numbers = new double[bones.size() * NUMBERS];
        for (int index = 0; index < bones.size(); index++) {
            HandBone bone = bones.get(index);
            double[] way = Vectors.subtract(bone.to(), bone.from());
            System.arraycopy(bone.from(), 0, numbers, index * NUMBERS, 3);
            System.arraycopy(way, 0, numbers, index * NUMBERS + 3, 3);
            numbers[index * NUMBERS + 6] = Math.max(1e-9, Vectors.dot(way, way));
            numbers[index * NUMBERS + 7] = bone.radiusFrom();
            numbers[index * NUMBERS + 8] = bone.radiusTo() - bone.radiusFrom();
        }
    }

    static boolean isBare(HandForm form) {
        return form.flesh() < BARE;
    }

    private void pads(double armRadius, double[] back) {
        double size = form.size();
        double length = hand.palmLength();
        double width = hand.palmWidth();
        bones.add(new HandBone(wrist.on(-armRadius * 0.4).at(), wrist.point(0, length * 0.22, 0), Math.max(halfThickness, armRadius * 0.92), halfThickness, back));
        HandDigit thumb = hand.digits()[0];
        if (thumb != null) {
            HandBone first = thumb.bones().getFirst();
            bones.add(new HandBone(wrist.point(width * 0.1, length * 0.12, 0), first.from(), halfThickness, halfThickness, first.back()));
            bones.add(new HandBone(first.from(), first.at(0.55), halfThickness * (1 + 0.35 * form.flesh()), first.radiusFrom() * 0.9, first.back()));
            if (form.fingers() > 0) {
                double[] knuckle = hand.knuckle(1).at();
                bones.add(new HandBone(first.at(0.5), Vectors.addScaled(wrist.at(), Vectors.subtract(knuckle, wrist.at()), 0.8), halfThickness * 0.5, halfThickness * 0.6, first.back()));
            }
        }
        bones.add(new HandBone(wrist.point(-width * 0.26, length * 0.18, size * 0.02), wrist.point(-width * 0.33, length * 0.55, size * 0.025),
                halfThickness * 1.1, halfThickness * 0.8, back));
        if (deep > 0) {
            rim(back);
        }
        if (form.web() > 0) {
            bones.addAll(skin(Math.min(form.web(), 0.1)));
        }
    }

    /**
     * The raised edge of a bowl: the ball of the thumb and the outer edge of the hand swell the most, and the roots of the fingers close its front.
     */
    private void rim(double[] back) {
        double height = Math.max(LOWEST_RIM, hand.palmLength() * 0.24) * deep;
        double thin = hand.fingerRadius() * 0.8;
        double[] before = form.fingers() > 0 ? root(1, height * ROOTS) : null;
        double radius = thin;
        for (int index = 0; index < EDGE.length; index++) {
            Swelling swelling = EDGE[index];
            double uneven = 1 + form.gnarl() * (PartNoise.patches(index * 3, 5, 7, 1, form.seed() + 81) - 0.5);
            double[] at = wrist.point(hand.palmWidth() * swelling.thumbward, hand.palmLength() * swelling.onward, height * swelling.high * uneven);
            double thick = halfThickness * swelling.thick * uneven;
            if (before != null) {
                bones.add(new HandBone(before, at, radius, thick, back));
            }
            before = at;
            radius = thick;
        }
        if (form.fingers() > 0) {
            bones.add(new HandBone(before, root(form.fingers(), height * ROOTS), radius, thin, back));
        }
        for (int finger = 1; finger < form.fingers(); finger++) {
            for (double up = thin - hand.fingerRadius(); up <= height * ROOTS; up += thin) {
                bones.add(new HandBone(root(finger, up), root(finger + 1, up), thin, thin, back));
            }
        }
    }

    private double[] root(int finger, double up) {
        return Vectors.addScaled(hand.knuckle(finger).at(), wrist.palm(), up);
    }

    /** What joins the fingers this far up. */
    private List<HandBone> skin(double t) {
        List<HandBone> skin = new ArrayList<>();
        for (int finger = 1; finger < form.fingers(); finger++) {
            HandDigit one = hand.digits()[finger];
            HandDigit next = hand.digits()[finger + 1];
            if (one != null && next != null) {
                double thin = Math.max(0.5, hand.fingerRadius() * SKIN_THICKNESS * (1 - t));
                skin.add(new HandBone(one.upTo(t).to(), next.upTo(t).to(), thin, thin, one.bones().getFirst().back()));
            }
        }
        return skin;
    }

    /** The middle of the palm's surface and the way out of it. */
    HandFrame surface() {
        HandFrame middle = wrist.to(wrist.point(0, hand.palmLength() * 0.55, 0));
        double out = 0;
        while (out < form.size() && distance(middle.point(0, 0, out)) < 0) {
            out += 0.1;
        }
        return new HandFrame(middle.point(0, 0, out), wrist.palm(), wrist.ahead(), wrist.side());
    }

    /** Points close over the palm, where water would lie. */
    List<double[]> hollow() {
        double over = Vectors.dot(Vectors.subtract(surface().at(), wrist.at()), wrist.palm()) + Math.max(1, form.size() * 0.04);
        List<double[]> points = new ArrayList<>();
        for (int onward = 3; onward <= 11; onward++) {
            for (int thumbward = -3; thumbward <= 3; thumbward++) {
                points.add(wrist.point(hand.palmWidth() * thumbward / 10, hand.palmLength() * onward / 10, over));
            }
        }
        return points;
    }

    void draw(HandCells cells, HandRoles roles, double along, double alongEnd) {
        Paint paint = new Paint(roles.palm(), along, alongEnd, form.roughness(), form.seed() + 80);
        if (isBare(form)) {
            for (HandBone bone : bones) {
                cells.line(wrist.at(), bone.from(), paint);
                cells.bone(bone, 0.25, paint);
            }
        } else {
            blend(cells, roles, paint);
            for (HandBone bone : bones) {
                cells.line(wrist.at(), bone.from(), paint);
                cells.line(bone.from(), bone.to(), paint);
            }
        }
        if (hand.digits()[0] != null) {
            cells.line(wrist.at(), hand.digits()[0].bones().getFirst().from(), paint);
        }
        double step = hand.fingerRadius() * 0.7 / (form.size() * 0.55);
        for (double t = 0.1 + step; t <= form.web(); t += step) {
            for (HandBone bone : skin(t)) {
                cells.bone(bone, 0, paint);
            }
        }
    }

    private void blend(HandCells cells, HandRoles roles, Paint paint) {
        double[] low = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE};
        double[] high = {-Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        double swelling = softness * Math.log(bones.size()) + form.roughness() * hand.fingerRadius() * 0.3;
        for (HandBone bone : bones) {
            for (int side = 0; side < low.length; side++) {
                low[side] = Math.min(low[side], Math.min(bone.from()[side] - bone.radiusFrom(), bone.to()[side] - bone.radiusTo()) - swelling);
                high[side] = Math.max(high[side], Math.max(bone.from()[side] + bone.radiusFrom(), bone.to()[side] + bone.radiusTo()) + swelling);
            }
        }
        boolean isPalmOnlyBox = cells.isOnlyBox(roles.palm(), low, high, 0);
        if (isPalmOnlyBox) {
            cells.isOnlyBox(roles.own(), low, high, 0);
            return;
        }
        PartCanvas.Axis axis = PartCanvas.Axis.along(wrist.ahead());
        double stride = 1 / steepest();
        double[] point = new double[3];
        for (int x = (int) Math.ceil(low[0]); x <= high[0]; x++) {
            point[0] = x;
            for (int y = (int) Math.ceil(low[1]); y <= high[1]; y++) {
                point[1] = y;
                for (int z = (int) Math.ceil(low[2]); z <= high[2]; z++) {
                    point[2] = z;
                    double distance = distance(point);
                    if (distance > swelling) {
                        // As far as it is from the body, nothing of it can lie closer along the row.
                        z += Math.max(0, (int) ((distance - swelling) * stride) - 1);
                        continue;
                    }
                    double[] fromWrist = Vectors.subtract(point, wrist.at());
                    double onward = Vectors.dot(fromWrist, wrist.ahead());
                    double palmward = Vectors.dot(fromWrist, wrist.palm());
                    if (form.roughness() > 0) {
                        double furrow = PartNoise.patches(onward * 0.35, Vectors.dot(fromWrist, wrist.side()), palmward, hand.fingerRadius() * 0.5, paint.seed());
                        distance -= form.roughness() * hand.fingerRadius() * 0.5 * (furrow - 0.55);
                    }
                    if (distance <= 0) {
                        cells.put(x, y, z, palmward > 0 ? roles.palm() : roles.own(), 1 / (1 - distance), paint.along(onward / hand.palmLength()), axis,
                                wrist.at(), wrist.ahead(), onward);
                    }
                }
            }
        }
    }

    /** The most the {@link #distance} changes from one block to the next: more than 1 where a bone gets thicker along its way. */
    private double steepest() {
        double steepest = 1;
        for (int bone = 0; bone < numbers.length; bone += NUMBERS) {
            steepest = Math.max(steepest, 1 + Math.abs(numbers[bone + 8]) / Math.sqrt(numbers[bone + 6]));
        }
        return steepest;
    }

    /** How far a point is outside the body, below 0 inside. */
    private double distance(double[] point) {
        double nearest = Double.MAX_VALUE;
        double flow = 0;
        for (int bone = 0; bone < numbers.length; bone += NUMBERS) {
            double wayX = numbers[bone + 3], wayY = numbers[bone + 4], wayZ = numbers[bone + 5];
            double dx = point[0] - numbers[bone], dy = point[1] - numbers[bone + 1], dz = point[2] - numbers[bone + 2];
            double t = Math.clamp((dx * wayX + dy * wayY + dz * wayZ) / numbers[bone + 6], 0, 1);
            dx -= wayX * t;
            dy -= wayY * t;
            dz -= wayZ * t;
            double gap = Math.sqrt(dx * dx + dy * dy + dz * dz) - numbers[bone + 7] - numbers[bone + 8] * t;
            nearest = Math.min(nearest, gap);
            if (gap < softness * FARTHEST_FLOW) {
                flow += Math.exp(-gap / softness);
            }
        }
        return flow == 0 || softness <= 0 ? nearest : Math.min(nearest, -softness * Math.log(flow));
    }
}
