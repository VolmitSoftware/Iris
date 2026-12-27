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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** Where every bone of an arm and its hand lies. The proportions are those of a human hand, as fractions of its size. */
final class HandSkeleton {
    private static final double PALM = 0.45;
    private static final double FINGER = 0.55;
    private static final double THUMB = 0.58;
    private static final double FINGER_RADIUS = 0.05;
    private static final double KNUCKLES_APART = 0.1;
    /** How far apart the thin fingers of a small hand stand at the knuckles, in blocks, so that they can be told from each other. */
    private static final double SMALL_KNUCKLES_APART = 1.5;
    /** Each bone of a finger is about two thirds of the one before it. */
    private static final double[] FINGER_BONES = {0.47, 0.31, 0.22};
    private static final double[] THUMB_BONES = {0.42, 0.33, 0.25};
    private static final double[] NARROWER = {0.88, 0.76, 0.58};
    /** The third finger from the thumb is a little shorter than the second, the last one by far. */
    private static final double[] FINGER_LENGTHS = {0.93, 1, 0.95, 0.76};
    private static final double THIN_RADIUS_BLOCKS = 0.5;
    private static final double SWAY_DEGREES = 26;

    private final HandForm form;
    private final double palmLength;
    private final double knucklesApart;
    private final double fingerRadius;
    private final HandFrame[] arm;
    private final HandFrame wrist;
    /** From the thumb to the last finger, null where one is missing. */
    private final HandDigit[] digits;

    /**
     * Changes to a hand that make it reach something.
     *
     * @param axis    what the arm is turned about at its start; null for not at all
     * @param turn    by how many degrees
     * @param kept    how much of that the wrist makes up for, so that the hand keeps its direction
     * @param elbow   how much further the last elbow bends
     * @param wrist   how much further the wrist bends
     */
    record Turn(double[] axis, double turn, double kept, double elbow, double wrist) {
        static final Turn NONE = new Turn(null, 0, 0, 0, 0);
    }

    HandSkeleton(HandForm form, HandFrame base, Turn turn) {
        this.form = form;
        double usual = form.size() * FINGER_RADIUS;
        double widest = Arrays.stream(form.widths()).skip(1).max().orElse(1);
        fingerRadius = Math.max(THIN_RADIUS_BLOCKS, usual);
        palmLength = form.size() * PALM * form.palmLength();
        knucklesApart = Math.max(form.size() * KNUCKLES_APART * form.palmWidth(),
                Math.max(1.96 * radius(widest), Math.min(SMALL_KNUCKLES_APART, form.size() * 0.2)));
        arm = arm(turn.axis == null ? base : base.turned(turn.axis, turn.turn), turn.elbow);
        HandFrame bent = arm[arm.length - 1].splayed(form.tilt()).flexed(form.wrist() + turn.wrist);
        wrist = turn.axis == null ? bent : bent.turned(turn.axis, -turn.turn * turn.kept);
        digits = grown();
    }

    private HandSkeleton(HandSkeleton from, double[] offset) {
        form = from.form;
        palmLength = from.palmLength;
        knucklesApart = from.knucklesApart;
        fingerRadius = from.fingerRadius;
        arm = Arrays.stream(from.arm).map(frame -> frame.movedBy(offset)).toArray(HandFrame[]::new);
        wrist = from.wrist.movedBy(offset);
        digits = Arrays.stream(from.digits).map(digit -> digit == null ? null : digit.movedBy(offset)).toArray(HandDigit[]::new);
    }

    /** On the same arm with other fingers. */
    private HandSkeleton(HandSkeleton from, HandForm form) {
        this.form = form;
        palmLength = from.palmLength;
        knucklesApart = from.knucklesApart;
        fingerRadius = from.fingerRadius;
        arm = from.arm;
        wrist = from.wrist;
        digits = grown();
    }

    /** With one digit bent further. */
    HandSkeleton bent(int digit, double degrees) {
        return new HandSkeleton(this, form.bent(digit, degrees));
    }

    HandSkeleton movedBy(double[] offset) {
        return new HandSkeleton(this, offset);
    }

    HandForm form() {
        return form;
    }

    /** From the start of the arm to the wrist, evenly apart. */
    HandFrame[] arm() {
        return arm;
    }

    HandFrame wrist() {
        return wrist;
    }

    HandDigit[] digits() {
        return digits;
    }

    private HandDigit[] grown() {
        HandDigit[] grown = new HandDigit[form.fingers() + 1];
        for (int finger = 1; finger < grown.length; finger++) {
            grown[finger] = form.whole()[finger] > 0 ? finger(finger, grown[finger - 1]) : null;
        }
        if (form.whole()[0] > 0) {
            grown[0] = thumb(grown);
        }
        return grown;
    }

    double palmLength() {
        return palmLength;
    }

    double palmWidth() {
        return knucklesApart * Math.max(0, form.fingers() - 1) + 2 * fingerRadius;
    }

    double fingerRadius() {
        return fingerRadius;
    }

    /** From the start of the arm to the longest fingertip. */
    double length() {
        return form.reach() + palmLength + form.size() * FINGER;
    }

    /** How far the fingers go along {@code way}, from the origin. */
    double farthestFinger(double[] way) {
        return Arrays.stream(digits).skip(1).filter(Objects::nonNull).mapToDouble(digit -> digit.farthest(way)).max().orElse(Vectors.dot(wrist.point(0, palmLength, 0), way));
    }

    /** Where the finger beside the thumb ends, or the knuckle where it is missing. */
    double[] firstTip() {
        return digits.length > 1 && digits[1] != null ? digits[1].tip() : wrist.point(0, palmLength, 0);
    }

    double[] middleKnuckle() {
        return form.fingers() == 0 ? wrist.point(0, palmLength, 0) : knuckle(1 + form.fingers() / 2).at();
    }

    /** Where a finger starts: in a row with the others that is highest in its middle. */
    HandFrame knuckle(int finger) {
        double t = across(finger);
        double out = 2 * t - 1;
        double thumbward = knucklesApart * (form.fingers() - 1) * (0.5 - t);
        double onward = palmLength * (1 - Math.pow(2 * t - 0.7, 2) * 0.07);
        double palmward = palmLength * (0.04 + 0.22 * form.cup()) * out * out;
        return wrist.to(wrist.point(thumbward, onward, palmward)).twisted(out * (form.fingers() - 1) * (1.5 + 5 * form.cup()));
    }

    private double across(int finger) {
        return form.fingers() == 1 ? 0.35 : (finger - 1) / (form.fingers() - 1.0);
    }

    private double radius(double width) {
        return Math.max(THIN_RADIUS_BLOCKS, form.size() * FINGER_RADIUS * width);
    }

    private HandFrame[] arm(HandFrame base, double moreElbow) {
        double reach = form.reach();
        int steps = Math.max(1, (int) Math.ceil(reach / Math.max(THIN_RADIUS_BLOCKS, form.size() * 0.045)));
        double step = reach / steps;
        HandFrame[] frames = new HandFrame[steps + 1];
        double[] at = base.at();
        frames[0] = heading(base, 0, moreElbow);
        for (int index = 1; index <= steps; index++) {
            at = Vectors.addScaled(at, heading(base, (index - 0.5) / steps, moreElbow).ahead(), step);
            frames[index] = heading(base, index / (double) steps, moreElbow).to(at);
        }
        double[] start = Vectors.addScaled(frames[(int) Math.round(Math.min(1, form.buried()) * steps)].at(), frames[steps].ahead(),
                Math.max(0, form.buried() - 1) * palmLength);
        double[] offset = Vectors.subtract(base.at(), start);
        return Arrays.stream(frames).map(frame -> frame.movedBy(offset)).toArray(HandFrame[]::new);
    }

    /** Which way the arm goes {@code t} of the way to the wrist. */
    private HandFrame heading(HandFrame base, double t, double moreElbow) {
        double[] elbows = form.elbows();
        double angle = form.lean();
        for (int elbow = 0; elbow < elbows.length; elbow++) {
            double bend = elbows[elbow] + (elbow == elbows.length - 1 ? moreElbow : 0);
            angle += bend * smooth((t * (elbows.length + 1) - elbow - 1) * 2 + 0.5);
        }
        double sway = SWAY_DEGREES * form.sway() * smooth(t * 3) * (1 + (HandForm.loose(form.cup()) - 1) * t);
        return base.flexed(angle + sway * (PartNoise.line(t * 3.3, form.seed() + 1) * 2 - 1))
                .splayed(sway * (PartNoise.line(t * 3.3, form.seed() + 2) * 2 - 1))
                .twisted(form.twist() * smooth((t - 0.15) / 0.8));
    }

    static double smooth(double t) {
        double within = Math.clamp(t, 0, 1);
        return within * within * (3 - 2 * within);
    }

    /** A finger that neither goes through the palm nor through the one before it. */
    private HandDigit finger(int index, HandDigit before) {
        double spread = form.spreads()[index];
        HandDigit finger = finger(index, spread, 1);
        for (int tries = 1; tries <= 30 && isInPalm(finger); tries++) {
            finger = finger(index, spread, 1 - tries * 0.025);
        }
        if (index > 1 && before != null) {
            for (double less = 1.5; less <= 24 && before.touches(finger, 0.8); less += 1.5) {
                finger = finger(index, spread - less, 1);
            }
        }
        return finger;
    }

    private boolean isInPalm(HandDigit finger) {
        double surface = form.size() * 0.055 * form.palmThickness() + fingerRadius;
        for (HandBone bone : finger.bones().subList(Math.min(1, finger.bones().size()), finger.bones().size())) {
            for (double t = 0; t <= 1; t += 0.5) {
                double[] fromWrist = Vectors.subtract(bone.at(t), wrist.at());
                if (Vectors.dot(fromWrist, wrist.ahead()) < palmLength && Vectors.dot(fromWrist, wrist.palm()) < surface) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Eased below 1, it is less bent. */
    private HandDigit finger(int index, double spread, double ease) {
        double curl = form.curls()[index] * ease;
        double[] bends = {form.bends()[index] * ease, curl * 104, curl * (48 + 36 * Math.abs(curl))};
        double length = form.size() * FINGER * form.lengths()[index] * HandHold.along(across(index), FINGER_LENGTHS);
        return digit(knuckle(index).splayed(spread), form.whole()[index], radius(form.widths()[index]), length, FINGER_BONES, bends);
    }

    /** The thumb, moved off the palm until it is clear of the fingers. */
    private HandDigit thumb(HandDigit[] fingers) {
        HandDigit thumb = thumb(0);
        for (double more = 2; more <= 70 && touchesAny(thumb, fingers); more += 2) {
            thumb = thumb(more);
        }
        return thumb;
    }

    private static boolean touchesAny(HandDigit thumb, HandDigit[] fingers) {
        for (HandDigit finger : fingers) {
            if (finger != null && thumb.touches(finger, 0.9)) {
                return true;
            }
        }
        return false;
    }

    private HandDigit thumb(double more) {
        double across = form.bends()[0] + more;
        HandFrame base = wrist.to(wrist.point(palmWidth() * 0.28, palmLength * 0.16, form.size() * 0.03)).splayed(form.spreads()[0] + more * 0.25).flexed(across);
        // It rolls in across the palm.
        double[] inward = Vectors.addScaled(Vectors.scale(wrist.side(), -0.8), wrist.palm(), 0.45 + 0.3 * Math.sin(Math.toRadians(across)));
        HandFrame opposed = HandFrame.of(base.at(), base.ahead(), Vectors.across(base.ahead(), inward), form.right());
        double curl = form.curls()[0];
        return digit(opposed, form.whole()[0], radius(form.widths()[0] * 1.18), form.size() * THUMB * form.lengths()[0], THUMB_BONES, new double[]{0, curl * 78, curl * 50});
    }

    private HandDigit digit(HandFrame knuckle, double whole, double radius, double length, double[] shares, double[] bends) {
        List<HandBone> bones = new ArrayList<>();
        HandFrame at = knuckle;
        double here = radius;
        double left = whole;
        for (int bone = 0; bone < shares.length && left > 1e-3; bone++) {
            at = at.flexed(bends[bone]);
            double part = Math.min(1, left / shares[bone]);
            HandFrame end = at.on(length * shares[bone] * part);
            double next = here + (radius * NARROWER[bone] - here) * part;
            bones.add(new HandBone(at.at(), end.at(), here, next, Vectors.scale(at.palm(), -1)));
            here = next;
            at = end;
            left -= shares[bone];
        }
        double[] back = Vectors.scale(at.palm(), -1);
        if (whole < 1) {
            return new HandDigit(bones, null, new HandBone(at.on(-here).at(), at.on(form.size() * 0.05).at(), here * 0.5, here * 0.35, back));
        }
        return new HandDigit(bones, form.claws() > 0 ? nail(at, here, length, back) : null, null);
    }

    /** It lies on the back of the last bone. On a finger of a single block it only goes on from the tip. */
    private HandBone nail(HandFrame tip, double radius, double length, double[] back) {
        boolean isThin = radius < 0.8;
        double bed = isThin ? 0 : Math.min(length * 0.13, radius * 1.6) + radius * 0.5;
        double[] root = isThin ? tip.at() : Vectors.addScaled(tip.on(radius * 0.5 - bed).at(), back, radius * 0.42);
        HandFrame claw = tip.to(root).flexed(6 + 22 * Math.min(1, form.claws()));
        return new HandBone(root, claw.on(bed + form.size() * 0.12 * form.claws()).at(), radius * 0.66, radius * (form.claws() > 0.3 ? 0.16 : 0.5), back);
    }
}
