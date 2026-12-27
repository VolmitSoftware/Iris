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

import art.arcane.iris.pack.PackLimits;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.List;

/** One hand on its arm, or two that meet. */
final class HandShape implements PartShape {
    private final List<HandSkeleton> hands;
    private final HandFrame base;
    private final double facing;
    private final PartSpot held;

    private HandShape(List<HandSkeleton> hands, HandFrame base, double facing, PartSpot held) {
        this.hands = hands;
        this.base = base;
        this.facing = facing;
        this.held = held;
    }

    static HandShape grow(PartHand part, PartSpot spot, PartFill fill, RNG rng) {
        double t = spot.parentT();
        double facing = part.facing() != null ? part.facing().sample(rng, t) : spot.hasOutward() ? spot.outward() : rng.d(0, 360);
        double[] heading = heading(part, spot, facing, rng);
        double size = size(part, spot, rng);
        boolean rolledRight = rng.nextDouble() < 0.5;
        boolean right = part.side() == HandSide.RIGHT || part.side() == HandSide.EITHER && rolledRight;
        HandFrame base = HandFrame.of(spot.origin(), heading, Vectors.across(heading, Vectors.direction(facing, 0)), right);
        HandPair pair = part.pair() == null ? part.pose().pair() : part.pair();
        HandForm form = HandForm.of(part, part.pose(), size, right, t, rng);
        List<HandSkeleton> hands;
        if (pair == HandPair.NONE) {
            hands = List.of(HandPlacement.single(form, base));
        } else {
            HandForm other = HandForm.of(part, part.otherPose() == null ? part.pose().partner() : part.otherPose(), size, !right, t, rng);
            double gap = part.gap() != null ? part.gap().sample(rng, t) : pair == HandPair.TIPS ? Math.max(1, size * 0.06) : 0;
            double apart = part.apart() == null ? Double.NaN : part.apart().sample(rng, t) * size;
            hands = HandPlacement.pair(form, other, base, pair, Math.max(0, gap), apart);
        }
        HandCells cells = new HandCells(fill);
        HandRoles roles = HandRoles.of(part, fill);
        List<HandDrawing> drawings = hands.stream().map(hand -> new HandDrawing(hand, roles, cells)).toList();
        drawings.forEach(HandDrawing::draw);
        cells.keepJoined(hands.stream().map(hand -> hand.wrist().at()).toList());
        List<HandFrame> palms = drawings.stream().map(drawing -> drawing.palm().surface()).toList();
        if (isSet(part.poolRole())) {
            int role = fill.canvas().role(part.poolRole());
            Integer fallRole = isSet(part.fallRole()) ? fill.canvas().role(part.fallRole()) : null;
            if (fill.measures()) {
                HandPool.measure(cells, fill, role, fallRole);
            } else {
                drawings.forEach(drawing -> new HandPool(cells, size).fill(drawing.palm().hollow(), role, fallRole));
            }
        }
        cells.place();
        HandShape shape = new HandShape(hands, base, facing, held(hands, palms, pair, base, facing));
        shape.addTips(fill, roles);
        return shape;
    }

    private static boolean isSet(String role) {
        return role != null && !role.isBlank();
    }

    /** How many blocks drawing hands of this size looks at, at most. */
    static double samples(double size, double arm, double thickness) {
        return size * size * size * (1 + arm) * Math.max(1, thickness * thickness);
    }

    /** How far hands of this size and their arms get. */
    static double reach(double size, double arm) {
        return size * (1 + arm);
    }

    private static double size(PartHand part, PartSpot spot, RNG rng) {
        double scale = part.sizeScale().sample(rng, spot.parentT());
        double size = scale > 0 && spot.parentLength() > 0 ? spot.parentLength() * scale : part.size().sample(rng, spot.parentT());
        return Math.clamp(size, PackLimits.MIN_PROCEDURAL_HAND_SIZE, PackLimits.MAX_PROCEDURAL_HAND_SIZE);
    }

    private static double[] heading(PartHand part, PartSpot spot, double facing, RNG rng) {
        if (part.pitch() == null && part.azimuth() == null) {
            return spot.heading().clone();
        }
        double pitch = part.pitch() != null ? part.pitch().sample(rng, spot.parentT()) : Vectors.pitch(spot.heading());
        return Vectors.direction(part.azimuth() != null ? part.azimuth().sample(rng, spot.parentT()) : facing, pitch);
    }

    /** The surface of the palm, or the middle between two hands that touch. */
    private static PartSpot held(List<HandSkeleton> hands, List<HandFrame> palms, HandPair pair, HandFrame base, double facing) {
        double length = visibleLength(hands.getFirst());
        if (pair == HandPair.NONE || pair == HandPair.CROSSED) {
            double[] way = palms.getFirst().ahead();
            return new PartSpot(palms.getFirst().on(-0.5).at(), way, TIP, length, Vectors.isVertical(way) ? facing : Vectors.azimuth(way));
        }
        double[] one = pair == HandPair.TIPS ? hands.getFirst().firstTip() : palms.getFirst().on(-0.5).at();
        double[] other = pair == HandPair.TIPS ? hands.getLast().firstTip() : palms.getLast().on(-0.5).at();
        return new PartSpot(Vectors.scale(Vectors.add(one, other), 0.5), base.ahead(), TIP, length, facing);
    }

    private static double visibleLength(HandSkeleton hand) {
        return hand.length() - Math.min(1, hand.form().buried()) * hand.form().reach();
    }

    private void addTips(PartFill fill, HandRoles roles) {
        for (HandSkeleton hand : hands) {
            for (HandDigit digit : hand.digits()) {
                if (digit != null) {
                    HandBone end = digit.end();
                    int role = digit.nail() != null ? roles.nail() : digit.stump() != null ? roles.joint() : roles.finger();
                    fill.canvas().addTip(new PartCanvas.Tip(BlockLine.round(end.to()[0]), BlockLine.round(end.to()[1]), BlockLine.round(end.to()[2]),
                            Vectors.normalize(Vectors.subtract(end.to(), end.from()), base.ahead()), role));
                }
            }
        }
    }

    /** The digits of each hand from the thumb to the last finger, for the parts that grow on them. */
    List<PartShape> digits() {
        List<PartShape> digits = new ArrayList<>();
        for (HandSkeleton hand : hands) {
            for (int digit = 0; digit < hand.digits().length; digit++) {
                if (hand.digits()[digit] != null) {
                    digits.add(new Finger(hand.digits()[digit], digit / (double) Math.max(1, hand.form().fingers())));
                }
            }
        }
        return digits;
    }

    /** @param share where it is among the digits, from the thumb (0) to the last finger (1) */
    private record Finger(HandDigit digit, double share) implements PartShape {
        @Override
        public PartSpot spotAt(double t) {
            HandBone bone = digit.upTo(Math.max(1e-3, t));
            double[] heading = Vectors.normalize(Vectors.subtract(bone.to(), bone.from()), Vectors.UP);
            double[] outward = Vectors.isVertical(heading) ? bone.back() : heading;
            return new PartSpot(bone.to(), heading, share, digit.length(), Vectors.azimuth(outward));
        }

        @Override
        public double length() {
            return digit.length();
        }

        @Override
        public double defaultAt() {
            return TIP;
        }
    }

    /** On the first arm from where it leaves the ground to the wrist, and at the tip in the palm. */
    @Override
    public PartSpot spotAt(double t) {
        if (t >= TIP) {
            return held;
        }
        HandSkeleton hand = hands.getFirst();
        HandFrame[] arm = hand.arm();
        double start = Math.min(1, hand.form().buried());
        double position = (start + Math.max(0, t) * (1 - start)) * (arm.length - 1);
        int index = (int) position;
        HandFrame from = arm[index];
        double[] at = Vectors.addScaled(from.at(), Vectors.subtract(arm[Math.min(arm.length - 1, index + 1)].at(), from.at()), position - index);
        return new PartSpot(at, from.ahead().clone(), t, length(), Vectors.isVertical(from.ahead()) ? facing : Vectors.azimuth(from.ahead()));
    }

    @Override
    public double length() {
        return visibleLength(hands.getFirst());
    }

    @Override
    public double defaultAt() {
        return TIP;
    }
}
