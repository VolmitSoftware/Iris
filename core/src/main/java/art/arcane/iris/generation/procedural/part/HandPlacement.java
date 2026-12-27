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

import art.arcane.iris.generation.procedural.part.HandSkeleton.Turn;

import java.util.List;
import java.util.function.DoubleFunction;
import java.util.function.ToDoubleFunction;

/** Moves arms so that hands rest on the ground or meet each other. */
final class HandPlacement {
    private static final double[] DOWN = {0, -1, 0};
    /** How far the lowest fingertip sinks into the block it rests on. */
    private static final double SUNK = 0.3;
    private static final int HALVINGS = 12;
    /** By how many degrees at a time a finger looks for the ground, and how far it bends for that. */
    private static final double BEND_STEP = 5;
    private static final double MOST_BENT_DOWN = 45;
    private static final double MOST_BENT_UP = 90;
    private static final int BEND_HALVINGS = 4;
    /** How often two arms of a set distance are bent toward each other, and by how many blocks they may miss. */
    private static final int ROUNDS = 6;
    private static final double NEAR_ENOUGH = 0.1;
    /** By how many degrees an arm turns on at its foot to be level with the other one. */
    private static final double MOST_TURNED_ON = 12;

    private HandPlacement() {
    }

    static HandSkeleton single(HandForm form, HandFrame base) {
        boolean isUpright = base.ahead()[1] > 0.5;
        return form.planted() && isUpright ? planted(form, base) : new HandSkeleton(form, base, Turn.NONE);
    }

    /**
     * With its fingertips on the ground: the last elbow turns until the first one is, or the wrist where that elbow is below the ground, and then
     * every digit bends to it.
     */
    private static HandSkeleton planted(HandForm form, HandFrame base) {
        int elbows = form.elbows().length;
        boolean isElbowOut = elbows > 0 && form.buried() < elbows / (elbows + 1.0);
        DoubleFunction<HandSkeleton> turned = degrees -> new HandSkeleton(form, base, new Turn(null, 0, 0, isElbowOut ? degrees : 0, isElbowOut ? -degrees : degrees));
        double level = Vectors.dot(base.at(), DOWN) + SUNK;
        double low = -50;
        double high = 70;
        for (int halving = 0; halving < HALVINGS; halving++) {
            double middle = (low + high) / 2;
            if (turned.apply(middle).farthestFinger(DOWN) < level) {
                low = middle;
            } else {
                high = middle;
            }
        }
        HandSkeleton hand = turned.apply(high);
        for (int digit = 0; digit < hand.digits().length; digit++) {
            if (hand.digits()[digit] != null) {
                hand = rested(hand, digit, level);
            }
        }
        return hand;
    }

    /** With one digit bent until it ends at the level, as far as it gets. */
    private static HandSkeleton rested(HandSkeleton hand, int digit, double level) {
        boolean isAbove = isAbove(hand, digit, level);
        double step = isAbove ? BEND_STEP : -BEND_STEP;
        double most = isAbove ? MOST_BENT_DOWN : MOST_BENT_UP;
        double passed = 0;
        while (Math.abs(passed) < most && isAbove(hand.bent(digit, passed + step), digit, level) == isAbove) {
            passed += step;
        }
        if (Math.abs(passed) >= most) {
            return hand.bent(digit, passed);
        }
        double reached = passed + step;
        for (int halving = 0; halving < BEND_HALVINGS; halving++) {
            double middle = (passed + reached) / 2;
            if (isAbove(hand.bent(digit, middle), digit, level) == isAbove) {
                passed = middle;
            } else {
                reached = middle;
            }
        }
        return hand.bent(digit, reached);
    }

    private static boolean isAbove(HandSkeleton hand, int digit, double level) {
        return hand.digits()[digit].farthest(DOWN) < level;
    }

    /**
     * Two hands that meet over the spot.
     *
     * @param apart how far apart their arms start in blocks; NaN for what suits them
     */
    static List<HandSkeleton> pair(HandForm one, HandForm other, HandFrame base, HandPair how, double gap, double apart) {
        double[] across = Vectors.cross(base.ahead(), base.palm());
        Half half = new Half(one, base, across, how, gap, apart);
        Half otherHalf = new Half(other, base, Vectors.scale(across, -1), how, gap, apart);
        if (!Double.isNaN(apart) && (how == HandPair.TIPS || how == HandPair.EDGES)) {
            double level = Math.max(half.height(), otherHalf.height()) * 0.8 + Math.min(half.height(), otherHalf.height()) * 0.2;
            Bent bent = half.between(level);
            Bent otherBent = otherHalf.between(level);
            // What one cannot reach the other meets.
            double met = (half.height(bent.hand()) + otherHalf.height(otherBent.hand())) / 2;
            HandSkeleton first = half.leveled(bent, met);
            HandSkeleton second = otherHalf.leveled(otherBent, met);
            // Where one arm reaches further, the fingertips meet nearer to the other one, so that both start equally far from the spot.
            double off = (Vectors.dot(first.arm()[0].at(), across) + Vectors.dot(second.arm()[0].at(), across)) / 2 - Vectors.dot(base.at(), across);
            double[] back = Vectors.scale(across, -off);
            return List.of(first.movedBy(back), second.movedBy(back));
        }
        HandSkeleton first = half.placed(Double.NaN);
        double level = switch (how) {
            case TIPS -> Vectors.dot(first.firstTip(), base.ahead());
            case EDGES -> Vectors.dot(first.middleKnuckle(), base.ahead());
            default -> Double.NaN;
        };
        return List.of(first, otherHalf.placed(level));
    }

    /** A hand with the degrees its arm turns at the foot and at the last elbow. */
    private record Bent(double turn, double elbow, HandSkeleton hand) {
    }

    /**
     * One hand of a pair.
     *
     * @param to from it to the other one
     */
    private record Half(HandForm form, HandFrame base, double[] to, HandPair how, double gap, double apart) {
        /** {@code level} is how high the other hand is that this one has to be level with; NaN for as it comes. */
        HandSkeleton placed(double level) {
            double turn;
            if (!Double.isNaN(level)) {
                turn = nearest(-40, 50, 0, hand -> height(hand) - level);
            } else if (!Double.isNaN(apart)) {
                turn = nearest(-40, 70, 0, hand -> reached(hand) - (apart - gap) / 2);
            } else {
                turn = switch (how) {
                    case PALMS -> 14;
                    case EDGES -> 10;
                    case CROSSED -> 24;
                    default -> 0;
                };
            }
            return set(turned(turn, 0));
        }

        private HandSkeleton set(HandSkeleton hand) {
            double[] offset = Vectors.scale(to, -reached(hand) - gap / 2);
            double forward = how == HandPair.CROSSED
                    // One arm passes in front of the other.
                    ? Vectors.dot(to, Vectors.cross(base.ahead(), base.palm())) * form.size() * 0.1 * form.thickness()
                    : Vectors.dot(base.at(), base.palm()) - Vectors.dot(mark(hand), base.palm());
            return hand.movedBy(Vectors.addScaled(offset, base.palm(), forward));
        }

        /** How high it is as its pose has it. */
        double height() {
            return height(turned(0, 0));
        }

        /** As high as {@code level}, turned on at the foot from how it is bent. */
        HandSkeleton leveled(Bent bent, double level) {
            if (Math.abs(height(bent.hand()) - level) <= NEAR_ENOUGH) {
                return set(bent.hand());
            }
            double turn = nearest(bent.turn() - MOST_TURNED_ON, bent.turn() + MOST_TURNED_ON, bent.elbow(), hand -> height(hand) - level);
            return set(turned(turn, bent.elbow()));
        }

        /** Turned at the foot and at the last elbow so that it is as high as {@code level} and reaches the middle between the arms, or nearly. */
        Bent between(double level) {
            double reach = (apart - gap) / 2;
            double turn = 0;
            double elbow = 0;
            HandSkeleton best = turned(turn, elbow);
            double[] least = miss(best, level, reach);
            for (int round = 0; round < ROUNDS && sum(least) > NEAR_ENOUGH; round++) {
                double[] further = Vectors.subtract(miss(turned(turn + 1, elbow), level, reach), least);
                double[] bent = Vectors.subtract(miss(turned(turn, elbow + 1), level, reach), least);
                double area = further[0] * bent[1] - bent[0] * further[1];
                if (Math.abs(area) < 1e-6) {
                    break;
                }
                double moreTurn = Math.clamp((bent[0] * least[1] - bent[1] * least[0]) / area, -30, 30);
                double moreElbow = Math.clamp((further[1] * least[0] - further[0] * least[1]) / area, -30, 30);
                boolean isNearer = false;
                for (double share = 1; share > 0.1 && !isNearer; share /= 2) {
                    double nextTurn = Math.clamp(turn + moreTurn * share, -40, 60);
                    double nextElbow = Math.clamp(elbow + moreElbow * share, -80, 80);
                    HandSkeleton next = turned(nextTurn, nextElbow);
                    double[] left = miss(next, level, reach);
                    isNearer = sum(left) < sum(least);
                    if (isNearer) {
                        turn = nextTurn;
                        elbow = nextElbow;
                        best = next;
                        least = left;
                    }
                }
                if (!isNearer) {
                    break;
                }
            }
            return new Bent(turn, elbow, best);
        }

        private double[] miss(HandSkeleton hand, double level, double reach) {
            return new double[]{reached(hand) - reach, height(hand) - level, 0};
        }

        private static double sum(double[] miss) {
            return Math.abs(miss[0]) + Math.abs(miss[1]);
        }

        double height(HandSkeleton hand) {
            return Vectors.dot(mark(hand), base.ahead());
        }

        private HandSkeleton turned(double degrees, double elbow) {
            double[] palm = how == HandPair.PALMS || how == HandPair.TIPS ? to : base.palm();
            HandFrame right = HandFrame.of(base.at(), base.ahead(), palm, true);
            HandForm own = switch (how) {
                case PALMS -> form.turnedTo(Vectors.dot(right.side(), base.palm()) < 0);
                case CROSSED -> form.turnedTo(Vectors.dot(right.side(), to) > 0);
                // The edges without thumbs touch, whichever way the forearms turned the hands.
                case EDGES -> form.turnedTo(Vectors.dot(new HandSkeleton(form.turnedTo(true), right, Turn.NONE).wrist().side(), to) < 0);
                default -> form;
            };
            return new HandSkeleton(own, HandFrame.of(base.at(), base.ahead(), palm, own.right()),
                    new Turn(Vectors.cross(base.ahead(), to), degrees, how == HandPair.CROSSED ? 0 : 1, elbow, -elbow));
        }

        /** What of it has to be level with the other hand. */
        private double[] mark(HandSkeleton hand) {
            return how == HandPair.TIPS ? hand.firstTip() : hand.middleKnuckle();
        }

        /** How far it reaches toward the other hand from where its arm starts. */
        private double reached(HandSkeleton hand) {
            double farthest = switch (how) {
                // The block the tip lies in reaches half a block further, and a crooked hand may have another finger in front.
                case TIPS -> Math.max(Vectors.dot(hand.firstTip(), to) + 0.5, hand.farthestFinger(to));
                case CROSSED -> Vectors.dot(hand.arm()[(int) ((hand.arm().length - 1) * 0.82)].at(), to);
                default -> hand.farthestFinger(to);
            };
            return farthest - Vectors.dot(base.at(), to);
        }

        /** The turn that misses the least at an elbow, searched ever finer. */
        private double nearest(double low, double high, double elbow, ToDoubleFunction<HandSkeleton> miss) {
            double best = 0;
            double least = Double.MAX_VALUE;
            double from = low;
            double to = high;
            for (double step = (high - low) / 12; step > 0.2; step /= 6) {
                for (double turn = from; turn <= to; turn += step) {
                    double here = Math.abs(miss.applyAsDouble(turned(turn, elbow)));
                    if (here < least) {
                        least = here;
                        best = turn;
                    }
                }
                from = best - step / 2;
                to = best + step / 2;
            }
            return best;
        }
    }
}
