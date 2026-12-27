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

import art.arcane.volmlib.util.documentation.Description;

@Description("How two hands meet.")
public enum HandPair {
    @Description("One hand only.")
    NONE,
    @Description("Palm against palm.")
    PALMS,
    @Description("Side by side, the edges of the hands together.")
    EDGES,
    @Description("Two arms facing each other, the first fingertips at the same height.")
    TIPS,
    @Description("The arms crossed below the wrists.")
    CROSSED
}
