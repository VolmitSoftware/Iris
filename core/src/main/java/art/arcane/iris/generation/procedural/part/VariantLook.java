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

/** What decides which of the blocks someone described are there and what they are made of: the theme, the wear and any numbers. */
interface VariantLook {
    /** Null when nothing gave one. */
    ProceduralTheme theme();

    /** How worn it is, from 0 to 1. */
    double decay();

    /** Whether everything a condition asks for is so; null always is. */
    boolean holds(ProceduralCondition condition);

    /** Whether the theme and the wear are what the condition asks for. */
    default boolean suits(ProceduralCondition condition) {
        return (condition.theme().isBlank() || theme() != null && theme().name().equals(condition.theme())) && condition.allows(decay());
    }

    /** What the decoration places, from the theme when it has a material for it. */
    default BlockChoice choice(ProceduralDecoration decoration) {
        if (theme() != null && !decoration.takes().isBlank()) {
            for (ProceduralMaterial material : theme().materials()) {
                if (material != null && material.role().equals(decoration.takes())) {
                    return material.choice();
                }
            }
        }
        return decoration.choice();
    }
}
