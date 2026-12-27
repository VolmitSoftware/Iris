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

import art.arcane.iris.generation.procedural.part.HandHold.Number;
import art.arcane.iris.pack.PackLimits;
import art.arcane.volmlib.util.math.RNG;

/**
 * The numbers of one hand with every range rolled. Arrays by digit start with the thumb.
 *
 * @param thickness of the arm
 * @param elbows    how far each bends, from the start of the arm
 * @param wrist     how far the hand bends there besides making up for elbows it has more or fewer than one of
 * @param planted   whether the fingertips rest on the ground
 * @param whole     how much of each digit there is, from 0 to 1
 */
record HandForm(double size, boolean right, double thickness, double arm, double[] elbows, double lean, double wrist, double tilt, double twist, double sway,
                double winding, double buried, boolean planted, double palmWidth, double palmLength, double palmThickness, double web, double cup, double flesh,
                double joints, double sinews, double gnarl, double claws, double roughness, double[] lengths, double[] widths, double[] spreads, double[] bends,
                double[] curls, double[] whole, long seed) {
    /** The part of an arm bend that the next elbow of several takes back. */
    private static final double TAKEN_BACK = 0.85;
    /** How far an arm with several elbows bends at least, unless it says how far. */
    private static final double LEAST_ZIGZAG_DEGREES = 40;

    static HandForm of(PartHand hand, HandPose pose, double size, boolean right, double t, RNG rng) {
        double blend = hand.into() == null ? 0 : hand.blend().sample(rng, t);
        HandHold hold = blend == 0 ? pose.hold() : pose.hold().toward(hand.into().hold(), blend);
        Strays strays = new Strays(rng, Math.clamp(hand.gnarl().sample(rng, t), 0, 1));
        double cup = drawn(hand.cup(), rng, t, hold.of(Number.CUP));
        Strays armStrays = new Strays(rng, strays.gnarl * loose(cup));
        int count = (int) Math.round(Math.clamp(hand.fingers().sample(rng, t), 0, PackLimits.MAX_PROCEDURAL_HAND_FINGERS));
        HandArm limb = hand.arm();
        double thickness = Math.max(0, limb.thickness().sample(rng, t) * hand.thickness().fix(rng).at(t));
        double[] elbows = elbows(hand, hold, (int) Math.round(Math.clamp(limb.elbows().sample(rng, t), 0, PackLimits.MAX_PROCEDURAL_HAND_ELBOWS)), armStrays);
        double turned = hold.of(Number.ELBOW);
        for (double elbow : elbows) {
            turned -= elbow;
        }
        double wrist = drawn(hand.wrist(), rng, t, hold.of(Number.WRIST)) + (hand.elbow() == null && elbows.length != 1 ? turned : 0) + armStrays.by(10);
        Digits digits = new Digits(count, hand, hold, strays);
        HandPalm palm = hand.palm();
        return new HandForm(size, right, thickness, Math.max(0, limb.length().sample(rng, t)), elbows,
                drawn(hand.lean(), rng, t, hold.of(Number.LEAN)) + armStrays.by(6), wrist,
                drawn(hand.tilt(), rng, t, hold.of(Number.TILT)) + armStrays.by(10), drawn(hand.twist(), rng, t, hold.of(Number.TWIST)),
                limb.sway().sample(rng, t), limb.winding().sample(rng, t), Math.max(0, drawn(hand.buried(), rng, t, hold.of(Number.BURIED))),
                hold.of(Number.PLANTED) >= 0.5, palm.width().sample(rng, t), palm.length().sample(rng, t), palm.thickness().sample(rng, t),
                Math.clamp(palm.web().sample(rng, t), 0, 1), cup, Math.clamp(hand.flesh().sample(rng, t), 0, 1),
                Math.max(0, hand.joints().sample(rng, t)), Math.max(0, hand.sinews().sample(rng, t)), strays.gnarl,
                Math.max(0, drawn(hand.claws(), rng, t, hold.of(Number.CLAWS))), Math.clamp(hand.roughness().sample(rng, t), 0, 1),
                digits.lengths, digits.widths, digits.spreads, digits.bends, digits.curls, digits.whole, rng.nextLong());
    }

    int fingers() {
        return lengths.length - 1;
    }

    /** How long the arm is in blocks. */
    double reach() {
        return arm * size;
    }

    /** How much of its crookedness an arm keeps that holds a bowl, which has to be level. */
    static double loose(double cup) {
        return 1 - 0.8 * Math.clamp(cup, 0, 1);
    }

    HandForm turnedTo(boolean rightHand) {
        return like(rightHand, bends);
    }

    /** With one digit bent further. */
    HandForm bent(int digit, double degrees) {
        double[] further = bends.clone();
        further[digit] += degrees;
        return like(right, further);
    }

    private HandForm like(boolean rightHand, double[] bent) {
        return new HandForm(size, rightHand, thickness, arm, elbows, lean, wrist, tilt, twist, sway, winding, buried, planted, palmWidth, palmLength, palmThickness,
                web, cup, flesh, joints, sinews, gnarl, claws, roughness, lengths, widths, spreads, bent, curls, whole, seed);
    }

    private static double[] elbows(PartHand hand, HandHold hold, int count, Strays strays) {
        double usual = hold.of(Number.ELBOW);
        double zigzag = usual < 0 ? Math.min(usual, -LEAST_ZIGZAG_DEGREES) : Math.max(usual, LEAST_ZIGZAG_DEGREES);
        double[] elbows = new double[count];
        for (int elbow = 0; elbow < count; elbow++) {
            double own = count == 1 ? usual : elbow % 2 == 0 ? zigzag : -zigzag * TAKEN_BACK;
            elbows[elbow] = drawn(hand.elbow(), strays.rng, count == 1 ? 0 : elbow / (count - 1.0), own) + strays.by(10);
        }
        return elbows;
    }

    private static double drawn(ProceduralValue set, RNG rng, double t, double usual) {
        return set == null ? usual : set.sample(rng, t);
    }

    /** How far the joints of a crooked hand stray from their pose. */
    private record Strays(RNG rng, double gnarl) {
        double by(double most) {
            return rng.d(-1, 1) * most * gnarl;
        }
    }

    private static final class Digits {
        private final double[] lengths;
        private final double[] widths;
        private final double[] spreads;
        private final double[] bends;
        private final double[] curls;
        private final double[] whole;
        private final RNG rng;

        private Digits(int count, PartHand hand, HandHold hold, Strays strays) {
            lengths = new double[count + 1];
            widths = new double[count + 1];
            spreads = new double[count + 1];
            bends = new double[count + 1];
            curls = new double[count + 1];
            whole = new double[count + 1];
            rng = strays.rng;
            HandThumb thumb = hand.thumb();
            lengths[0] = thumb.length().sample(rng, 0) + strays.by(0.12);
            widths[0] = (thumb.thickness().sample(rng, 0) + strays.by(0.12)) * hand.thickness().sample(rng, 0);
            spreads[0] = drawn(thumb.spread(), rng, 0, hold.of(Number.THUMB_SPREAD)) + strays.by(12);
            bends[0] = drawn(thumb.bend(), rng, 0, hold.of(Number.THUMB_BEND)) + strays.by(14);
            curls[0] = drawn(thumb.curl(), rng, 0, hold.of(Number.THUMB_CURL)) + strays.by(0.16);
            whole[0] = left(thumb.missing().sample(rng, 0), thumb.broken().sample(rng, 0));
            for (int digit = 1; digit <= count; digit++) {
                double t = count == 1 ? 0 : (digit - 1) / (count - 1.0);
                lengths[digit] = hand.length().sample(rng, t);
                widths[digit] = hand.thickness().sample(rng, t);
                spreads[digit] = drawn(hand.spread(), rng, t, hold.of(Number.SPREAD)) * (0.5 - t) * (count - 1);
                bends[digit] = drawn(hand.bend(), rng, t, hold.of(Number.BEND, t));
                curls[digit] = drawn(hand.curl(), rng, t, hold.of(Number.CURL, t));
                double missing = hand.missing().sample(rng, t);
                double broken = hand.broken().sample(rng, t);
                for (HandFinger own : hand.each()) {
                    if (own != null && own.finger() == digit) {
                        lengths[digit] = drawn(own.length(), rng, t, lengths[digit]);
                        widths[digit] = drawn(own.thickness(), rng, t, widths[digit]);
                        spreads[digit] = drawn(own.spread(), rng, t, spreads[digit]);
                        bends[digit] = drawn(own.bend(), rng, t, bends[digit]);
                        curls[digit] = drawn(own.curl(), rng, t, curls[digit]);
                        missing = drawn(own.missing(), rng, t, missing);
                        broken = drawn(own.broken(), rng, t, broken);
                    }
                }
                lengths[digit] *= 1 + strays.by(0.12);
                widths[digit] *= 1 + strays.by(0.12);
                spreads[digit] += strays.by(7);
                bends[digit] += strays.by(18);
                curls[digit] += strays.by(0.2);
                whole[digit] = left(missing, broken);
            }
        }

        private double left(double missing, double broken) {
            boolean gone = rng.nextDouble() < missing;
            boolean cut = rng.nextDouble() < broken;
            double stump = rng.d(0.3, 0.8);
            return gone ? 0 : cut ? stump : 1;
        }
    }
}
