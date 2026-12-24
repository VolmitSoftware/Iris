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

package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.generation.procedural.part.ProceduralTheme;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class IrisStructureLayoutTest {
    @Test
    public void neighbouringSeedsRollDifferentThemesAndDecay() {
        IrisStructureLayout layout = new IrisStructureLayout()
                .setThemes(new KList<>(new ProceduralTheme(), new ProceduralTheme()))
                .setDecay(ProceduralValue.range(0, 1));
        Set<ProceduralTheme> themes = new HashSet<>();
        double least = 1;
        double most = 0;
        for (long seed = 1; seed <= 20; seed++) {
            ProceduralInputs style = layout.style(seed);
            assertEquals(style, layout.style(seed));
            themes.add(style.theme());
            least = Math.min(least, style.decay().orElseThrow());
            most = Math.max(most, style.decay().orElseThrow());
        }
        assertEquals(2, themes.size());
        assertTrue("decay from " + least + " to " + most, most - least > 0.6);
    }
}
