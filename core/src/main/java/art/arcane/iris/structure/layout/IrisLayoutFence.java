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

import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Snippet("layout-fence")
@Accessors(chain = true)
@NoArgsConstructor
@Description("A fence or low wall around a site. It follows the ground, connects, and falls apart where the site is decayed.")
@Data
public class IrisLayoutFence {
    @Required
    @Description("What it is made of: fences, walls, bars or full blocks.")
    private IrisMaterialPalette blocks = new IrisMaterialPalette().qclear().qadd("minecraft:cobblestone_wall");

    @MinNumber(PackLimits.MIN_FENCE_HEIGHT)
    @MaxNumber(PackLimits.MAX_FENCE_HEIGHT)
    @Description("How high it is, in blocks.")
    private int height = 1;

    @Description("What its posts are made of. They stand one block higher, at the gate and along the fence. Unset builds none.")
    private IrisMaterialPalette posts;

    @MinNumber(PackLimits.MIN_FENCE_POST_SPACING)
    @MaxNumber(PackLimits.MAX_FENCE_POST_SPACING)
    @Description("How many blocks apart the posts stand.")
    private int postSpacing = 6;

    @MinNumber(PackLimits.MIN_FENCE_GATE)
    @MaxNumber(PackLimits.MAX_FENCE_GATE)
    @Description("How wide the opening at the entrance is. 0 closes the fence all around.")
    private int gate = 3;
}
