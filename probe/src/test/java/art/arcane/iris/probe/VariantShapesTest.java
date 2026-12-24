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

package art.arcane.iris.probe;

import art.arcane.iris.generation.geometry.IrisBlockVector;
import org.junit.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public class VariantShapesTest {
    private static final List<IrisBlockVector> HOOK = List.of(at(0, 0, 0), at(1, 0, 0), at(2, 0, 0), at(2, 0, 1), at(0, 1, 0));

    @Test
    public void aMovedCopyHasTheSameShape() {
        assertEquals(VariantShapes.of(HOOK), VariantShapes.of(HOOK.stream().map(spot -> at(spot.getBlockX() - 7, spot.getBlockY() + 3, spot.getBlockZ() + 12)).toList()));
    }

    @Test
    public void aTurnedCopyHasTheSameShape() {
        List<IrisBlockVector> turned = HOOK;
        for (int quarter = 1; quarter < 4; quarter++) {
            turned = turned.stream().map(spot -> at(-spot.getBlockZ(), spot.getBlockY(), spot.getBlockX())).toList();
            assertEquals("Turned by " + quarter, VariantShapes.of(HOOK), VariantShapes.of(turned));
        }
    }

    @Test
    public void aMirroredOrUpendedCopyHasAnother() {
        assertNotEquals(VariantShapes.of(HOOK), VariantShapes.of(HOOK.stream().map(spot -> at(-spot.getBlockX(), spot.getBlockY(), spot.getBlockZ())).toList()));
        assertNotEquals(VariantShapes.of(HOOK), VariantShapes.of(HOOK.stream().map(spot -> at(spot.getBlockX(), -spot.getBlockY(), spot.getBlockZ())).toList()));
    }

    @Test
    public void oneBlockMoreMakesAnotherShape() {
        List<IrisBlockVector> longer = List.of(at(0, 0, 0), at(1, 0, 0), at(2, 0, 0), at(2, 0, 1), at(0, 1, 0), at(0, 2, 0));
        assertNotEquals(VariantShapes.of(HOOK), VariantShapes.of(longer));
    }

    @Test
    public void repeatsNameTheFirstVariantOfTheirShape() {
        VariantShapes shapes = new VariantShapes();
        shapes.add(0, Optional.of(HOOK));
        shapes.add(1, Optional.of(List.of(at(0, 0, 0))));
        shapes.add(2, Optional.empty());
        shapes.add(3, Optional.of(List.of(at(5, 5, 5))));
        shapes.add(4, Optional.of(HOOK));

        assertEquals(2, shapes.different());
        assertEquals("procedural/hook: 2 different shapes in 5 variants (#3 repeats #1, #4 repeats #0, #2 has no blocks)", shapes.line("procedural/hook"));
    }

    private static IrisBlockVector at(int x, int y, int z) {
        return new IrisBlockVector(x, y, z);
    }
}
