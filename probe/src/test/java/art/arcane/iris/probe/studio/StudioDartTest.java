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

package art.arcane.iris.probe.studio;

import art.arcane.iris.generation.cave.CavePillarShape;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class StudioDartTest {
    private static final String SAMPLE = """
            final class Sample {
                private static final double UNIT = 0x1.0p-53D;
                static final int EDGE = 16;
                private final double size;
                private final double[] parts;

                Sample(double size, long seed) {
                    this.size = size;
                    this.parts = new double[mix(seed) == 0L ? 2 : 1];
                }

                double size() {
                    return size;
                }

                /** Half of it. */
                double half(int blocks) {
                    double whole = blocks;
                    return (blocks / 2) + (whole % 2D) + parts[0];
                }

                private int half(double from, double to) {
                    return (int) ((to - from) * UNIT);
                }

                static long mix(long value) {
                    long left = value + (3 * 0x9E3779B97F4A7C15L);
                    return left ^ (left >>> 30);
                }

                double wave(boolean up) {
                    for (int at = 0; at < parts.length; at += 2) {
                        parts[at] = up ? Math.abs(size - 1D) : Math.rint(size);
                    }
                    return Math.hypot(size, half(1D, 2D));
                }
            }
            """;

    @Test
    public void theArchiveCarriesTheGeometryOfIris() {
        String dart = new String(StudioDataFixture.entries().get("engine.dart"), StandardCharsets.UTF_8);
        for (String part : List.of("enum WarpMode {", "final class ModifierMath {", "final class ParamMath {",
                "final class CrownInfluence {", "enum CavePillarShape {", "final class PillarStandSize {", "final class PillarStand {", "final class PillarStandDice {",
                "static PillarStand grown(",
                "final class IrisWallBandRule {", "final class IrisHeadroomRule {", "abstract final class PillarStands {",
                "abstract final class IrisCarveModifier {\n  static const int CAVE_LAYERS = ",
                "abstract final class IrisObjectIO {\n  static const int MAX_PALETTE_ENTRIES = 32767;",
                "abstract final class CavePoolCutter {",
                "abstract final class CavePoolDresser {", "abstract final class CaveCrevasses {",
                "abstract final class CavePoolUnset {\n  static const int cut = 0;\n  static const int steps = 1;",
                "abstract final class MantleObjectComponent {\n  static const int ANCHOR_REACH = 3;\n}",
                "abstract final class PlacementModuleStilt {\n  static const int CAVE_SEAT_REACH = 16;\n  static const int CAVE_FILL_REACH = 8;\n}",
                "static const double UNEVENNESS_BLOCKS = ")) {
            assertTrue(part, dart.contains(part));
        }
        for (CavePillarShape shape : CavePillarShape.values()) {
            assertTrue(shape.name(), dart.contains("CavePillarShape." + shape.name()));
        }
        assertFalse("no Java is left", java.util.regex.Pattern.compile("\\bMath\\.").matcher(dart).find());
    }

    @Test
    public void numbersKeepTheirJavaMeaning() {
        assertEquals("""
                final class Sample {
                  static const double _UNIT = 1.1102230246251565E-16;
                  static const int EDGE = 16;
                  double _size = 0;
                  late Float64List _parts;

                  Sample(double size, Long seed) {
                    this._size = size;
                    this._parts = Float64List((Sample.mix(seed) == const Long(0x00000000, 0x00000000)) ? 2 : 1);
                  }

                  double size() {
                    return _size;
                  }

                  double half1(int blocks) {
                    double whole = blocks.toDouble();
                    return ((blocks ~/ 2) + (whole.remainder(2.0))) + _parts[0];
                  }

                  int _half2(double from, double to) {
                    return ((to - from) * Sample._UNIT).toInt();
                  }

                  static Long mix(Long value) {
                    Long left = value + (Long.of(3) * const Long(0x9e3779b9, 0x7f4a7c15));
                    return left ^ (left >>> 30);
                  }

                  double wave(bool up) {
                    for (int at = 0; at < _parts.length; at += 2) {
                      _parts[at] = up ? (_size - 1.0).abs() : roundHalfEven(_size);
                    }
                    return hypotenuse(_size, this._half2(1.0, 2.0).toDouble());
                  }
                }
                """, StudioDart.of(SAMPLE));
    }

    @Test
    public void aRecordIsMadeByTheNamesOfItsParts() {
        assertEquals("""
                final class Room {
                  final double floor;
                  final double height;
                  const Room({required this.floor, required this.height});

                  static Room on(int floor, Room above) {
                    return Room(floor: floor.toDouble(), height: above.floor - floor.toDouble());
                  }
                }
                """, StudioDart.of("""
                record Room(double floor, double height) {
                    static Room on(int floor, Room above) {
                        return new Room(floor, above.floor() - (double) floor);
                    }
                }
                """));
    }

    @Test
    public void codeWithoutARuleIsRefused() {
        IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> StudioDart.of(SAMPLE.replace("return size;", "synchronized (this) { return size; }")));
        assertTrue(refused.getMessage(), refused.getMessage().contains("synchronized"));
    }
}
