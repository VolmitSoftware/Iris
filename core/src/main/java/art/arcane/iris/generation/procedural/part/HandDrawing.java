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

/** Draws an arm with its hand: first the arm, then the palm and the fingers, and over them the joints, sinews and nails. */
final class HandDrawing {
    private static final double ARM_RADIUS = 0.083;
    private static final double THIN_RADIUS_BLOCKS = 0.45;
    private static final int LEAST_SINEWS = 3;
    /** How far to each side of the back of the wrist the sinews lie, in degrees. */
    private static final double SINEWS_AT_WRIST = 110;
    /** How much of the start of an arm widens like the foot of a tree. */
    private static final double FOOT = 0.14;
    /** An elbow that bends less than this does not show. */
    private static final double LEAST_BEND_DEGREES = 12;
    /** From this gnarl on sinews are as uneven as they get. */
    private static final double CROOKED = 0.3;

    private final HandSkeleton hand;
    private final HandForm form;
    private final HandRoles roles;
    private final HandCells cells;
    private final HandFrame[] arm;
    private final int last;
    private final double armRadius;
    private final HandPalmBody palm;
    /** The first piece of the arm that is drawn. Not all of what is buried has to be there. */
    private final int first;

    HandDrawing(HandSkeleton hand, HandRoles roles, HandCells cells) {
        this.hand = hand;
        this.roles = roles;
        this.cells = cells;
        form = hand.form();
        arm = hand.arm();
        last = arm.length - 1;
        armRadius = Math.max(0.5, form.size() * ARM_RADIUS * form.thickness());
        palm = new HandPalmBody(hand, armRadius);
        double spare = 2 + form.size() * 0.15;
        first = form.buried() <= 0 || form.reach() <= 0 ? 0
                : (int) Math.max(0, Math.floor((Math.min(1, form.buried()) * form.reach() - spare) / form.reach() * last));
    }

    HandPalmBody palm() {
        return palm;
    }

    void draw() {
        boolean hasArm = form.reach() >= 1;
        if (hasArm && HandPalmBody.isBare(form)) {
            armBones();
        } else if (hasArm) {
            arm();
        }
        if (hasArm) {
            elbows();
        }
        palm.draw(cells, roles, along(form.reach()), along(form.reach() + hand.palmLength()));
        for (int digit = 0; digit <= form.fingers(); digit++) {
            if (hand.digits()[digit] != null) {
                digit(hand.digits()[digit], digit);
            }
        }
        if (form.sinews() > 0 && !HandPalmBody.isBare(form)) {
            sinews(hasArm);
        }
        for (HandDigit digit : hand.digits()) {
            if (digit != null && digit.nail() != null) {
                cells.bone(digit.nail(), 0, new Paint(roles.nail(), 1));
            }
        }
    }

    /** The part of the whole length that is reached after so many blocks. */
    private double along(double blocks) {
        return Math.min(1, blocks / hand.length());
    }

    private double alongArm(int piece) {
        return along(form.reach() * piece / last);
    }

    /** How thick the arm is there. It swells below the elbow, narrows to the wrist and widens where it starts from the ground. */
    private double radius(int piece) {
        double t = piece / (double) last;
        int parts = form.elbows().length + 1;
        int part = Math.min(parts - 1, (int) (t * parts));
        double v = t * parts - part;
        double muscle = 0.35 + form.flesh();
        double foot = form.buried() > 0 ? 0 : Math.pow(Math.max(0, 1 - t / FOOT), 2) * 0.55;
        double swelling = part < parts - 1 ? 0.32 + 0.22 * Math.sin(Math.PI * v)
                : v < 0.3 ? 0.32 + 0.18 * HandSkeleton.smooth(v / 0.3) : 0.5 * (1 - HandSkeleton.smooth((v - 0.3) / 0.6));
        return armRadius * (1 + muscle * swelling + foot);
    }

    private void arm() {
        for (int piece = first + 1; piece <= last; piece++) {
            HandFrame from = arm[piece - 1];
            HandBone bone = new HandBone(from.at(), arm[piece].at(), radius(piece - 1), radius(piece), from.palm());
            cells.slice(bone, from.side(), form.reach() * (piece - 1) / last, new Paint(roles.arm(), alongArm(piece - 1), alongArm(piece), form.roughness(), form.seed() + 40));
        }
        if (form.joints() > 0 && armRadius > 1.4) {
            // The end of the arm bone that shows on the back of a wrist, on the side of the last finger.
            cells.ball(arm[last].point(-armRadius * 0.75, -armRadius * 0.5, -armRadius * 0.5), armRadius * 0.5 * Math.min(1.4, form.joints()), joint(alongArm(last), 61));
        }
    }

    /** Two thin bones side by side, thicker at their ends. */
    private void armBones() {
        for (int side = -1; side <= 1; side += 2) {
            double[] before = null;
            for (int piece = first; piece <= last; piece++) {
                double t = piece / (double) last;
                double turn = (t - 1) * form.winding() * 2 * Math.PI;
                double apart = side * armRadius * (0.55 + 0.3 * Math.sin(Math.PI * t));
                double[] at = arm[piece].point(Math.cos(turn) * apart, 0, Math.sin(turn) * apart);
                double end = Math.pow(1 - Math.min(1, Math.min(t, 1 - t) / 0.12), 2);
                double radius = Math.max(0.5, armRadius * (0.4 + 0.22 * end));
                if (before != null) {
                    cells.bone(new HandBone(before, at, radius, radius, arm[piece].palm()), 0,
                            new Paint(roles.arm(), alongArm(piece - 1), alongArm(piece), form.roughness() * 0.5, form.seed() + 50 + side));
                }
                before = at;
            }
            cells.line(before, hand.wrist().at(), new Paint(roles.arm(), alongArm(last)));
        }
        for (int piece = first + 1; piece <= last; piece++) {
            cells.line(arm[piece - 1].at(), arm[piece].at(), new Paint(roles.arm(), alongArm(piece)));
        }
    }

    private void elbows() {
        double[] elbows = form.elbows();
        for (int elbow = 0; elbow < elbows.length; elbow++) {
            int piece = (int) Math.round((elbow + 1) / (elbows.length + 1.0) * last);
            if (Math.abs(elbows[elbow]) >= LEAST_BEND_DEGREES && piece > first) {
                double radius = HandPalmBody.isBare(form) ? armRadius : radius(piece);
                cells.ball(arm[piece].point(0, 0, -Math.signum(elbows[elbow]) * radius * 0.3 * form.joints()), radius * (0.78 + 0.12 * form.joints()), joint(alongArm(piece), 60));
            }
        }
    }

    private Paint joint(double along, int salt) {
        return new Paint(roles.joint(), along, along, form.roughness(), form.seed() + salt);
    }

    private void digit(HandDigit digit, int index) {
        double start = form.reach() + hand.palmLength() * (index == 0 ? 0.2 : 1);
        double waist = 0.1 + 0.12 * form.joints() * (1.3 - form.flesh());
        long seed = form.seed() + 100 + index * 10L;
        double done = 0;
        for (HandBone bone : digit.bones()) {
            double length = bone.length();
            cells.bone(bone, waist, new Paint(roles.finger(), along(start + done), along(start + done + length), form.roughness(), seed++));
            done += length;
        }
        done = 0;
        for (HandBone bone : digit.bones()) {
            double[] back = Vectors.addScaled(bone.from(), bone.back(), bone.radiusFrom() * 0.2 * form.joints());
            cells.ball(back, bone.radiusFrom() * (1.02 + 0.16 * form.joints()), joint(along(start + done), 7));
            done += bone.length();
        }
        if (digit.stump() != null) {
            cells.bone(digit.stump(), 0, joint(along(start + done), 9));
        }
    }

    /** Strands from the foot, winding up the arm and side by side over the back of the hand to the knuckles. */
    private void sinews(boolean hasArm) {
        int count = Math.max(LEAST_SINEWS, form.fingers());
        double onHand = form.size() * (0.012 + 0.022 * form.sinews());
        double[] back = Vectors.scale(hand.wrist().palm(), -1);
        for (int sinew = 0; sinew < count; sinew++) {
            double share = sinew / (count - 1.0);
            double[] at = hasArm ? sinewOnArm(sinew, share, count) : null;
            if (sinew >= form.fingers() || onHand < THIN_RADIUS_BLOCKS) {
                continue;
            }
            double[] knuckle = hand.knuckle(sinew + 1).at();
            double[] middle = Vectors.addScaled(Vectors.addScaled(hand.wrist().at(), Vectors.subtract(knuckle, hand.wrist().at()), 0.45), back,
                    form.size() * 0.056 * form.palmThickness());
            Paint paint = new Paint(roles.sinew(), along(form.reach()), along(form.reach() + hand.palmLength()), form.roughness(), form.seed() + 72);
            if (at != null) {
                cells.bone(new HandBone(at, middle, onHand, onHand, back), 0, paint);
            }
            cells.bone(new HandBone(middle, Vectors.addScaled(knuckle, back, hand.fingerRadius() * 0.85), onHand, onHand * 0.9, back), 0, paint);
        }
    }

    /** Returns where it ends at the wrist. */
    private double[] sinewOnArm(int sinew, double share, int count) {
        double[] before = null;
        double thickBefore = 0;
        double uneven = Math.min(1, form.gnarl() / CROOKED);
        for (int piece = first; piece <= last; piece++) {
            double t = piece / (double) last;
            double loose = 1 - HandSkeleton.smooth((t - 0.5) / 0.5);
            double strays = 60 * uneven * (PartNoise.patches(t * 5, sinew * 9, 0, 1, form.seed() + 70) - 0.5);
            double allAround = (0.5 - share) * 360 * (count - 1) / count + strays;
            double atWrist = (0.5 - share) * SINEWS_AT_WRIST;
            double angle = Math.toRadians(atWrist + (allAround - atWrist) * loose + 360 * form.winding() * (1 - t));
            double radius = radius(piece);
            double thick = form.size() * (0.012 + 0.026 * form.sinews()) * (1 + 1.2 * Math.max(0, 1 - t / FOOT))
                    * (1 + 0.5 * uneven * (PartNoise.patches(t * 9, sinew * 5, 7, 1, form.seed() + 71) - 0.5));
            double[] at = arm[piece].point(Math.sin(angle) * radius * HandCells.ARM_WIDTH, 0, -Math.cos(angle) * radius * HandCells.ARM_DEPTH);
            if (before != null && thick >= THIN_RADIUS_BLOCKS) {
                cells.bone(new HandBone(before, at, thickBefore, thick, arm[piece].palm()), 0,
                        new Paint(roles.sinew(), alongArm(piece - 1), alongArm(piece), form.roughness(), form.seed() + 72));
            }
            before = at;
            thickBefore = thick;
        }
        return before;
    }
}
