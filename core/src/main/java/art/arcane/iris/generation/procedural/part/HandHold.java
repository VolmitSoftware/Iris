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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.IntStream;

/** The numbers of a way to hold a hand. Angles are in degrees and bend toward the palm; those of the fingers go from the one beside the thumb to the last. */
final class HandHold {
    private static final int FINGERS = 4;
    private static final int COUNT = 4 * Number.values().length;

    /** Each has four values, one for every finger, or only the first. */
    enum Number {
        BEND, CURL, SPREAD, THUMB_SPREAD, THUMB_BEND, THUMB_CURL, WRIST, TILT, TWIST, LEAN, ELBOW, BURIED, CUP, CLAWS, PLANTED;

        private String key() {
            StringBuilder key = new StringBuilder();
            for (String word : name().toLowerCase(Locale.ROOT).split("_")) {
                key.append(key.isEmpty() ? word : Character.toUpperCase(word.charAt(0)) + word.substring(1));
            }
            return key.toString();
        }
    }

    private final double[] numbers;

    private HandHold(double[] numbers) {
        this.numbers = numbers;
    }

    static HandHold bent(double first, double second, double third, double fourth) {
        return new HandHold(new double[COUNT]).with(Number.BEND, first, second, third, fourth).with(Number.CUP, 0.2).with(Number.CLAWS, 0.2);
    }

    HandHold curled(double first, double second, double third, double fourth) {
        return with(Number.CURL, first, second, third, fourth);
    }

    HandHold thumb(double spread, double bend, double curl) {
        return with(Number.THUMB_SPREAD, spread).with(Number.THUMB_BEND, bend).with(Number.THUMB_CURL, curl);
    }

    HandHold arm(double lean, double elbow, double wrist) {
        return with(Number.LEAN, lean).with(Number.ELBOW, elbow).with(Number.WRIST, wrist);
    }

    HandHold with(Number number, double... values) {
        double[] changed = numbers.clone();
        System.arraycopy(values, 0, changed, number.ordinal() * FINGERS, values.length);
        return new HandHold(changed);
    }

    /** {@code blend} of the way from this hold to the other. */
    HandHold toward(HandHold other, double blend) {
        return new HandHold(IntStream.range(0, COUNT).mapToDouble(at -> numbers[at] + (other.numbers[at] - numbers[at]) * blend).toArray());
    }

    double of(Number number) {
        return numbers[number.ordinal() * FINGERS];
    }

    /** The number of the finger {@code t} of the way from the first (0) to the last (1), for hands with more or fewer fingers too. */
    double of(Number number, double t) {
        return along(t, number.ordinal() * FINGERS, numbers);
    }

    private static double along(double t, int start, double[] values) {
        double position = t * (FINGERS - 1);
        int index = Math.min(FINGERS - 2, (int) position);
        return values[start + index] + (values[start + index + 1] - values[start + index]) * (position - index);
    }

    /** What four fingers have, for the one {@code t} of the way from the first to the last. */
    static double along(double t, double... fingers) {
        return along(t, 0, fingers);
    }

    /** By name, with a list where every finger has its own. */
    Map<String, Object> named() {
        Map<String, Object> named = new LinkedHashMap<>();
        for (Number number : Number.values()) {
            int start = number.ordinal() * FINGERS;
            named.put(number.key(), number == Number.BEND || number == Number.CURL
                    ? List.of(numbers[start], numbers[start + 1], numbers[start + 2], numbers[start + 3]) : (Object) numbers[start]);
        }
        return named;
    }
}
