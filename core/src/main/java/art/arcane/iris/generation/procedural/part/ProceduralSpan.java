/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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
import art.arcane.volmlib.util.math.RNG;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;

@Description("A stretch between two points from 0 to 1, such as from the base (0) to the tip (1) of a part.")
public final class ProceduralSpan {
    @MinNumber(0)
    @MaxNumber(1)
    @Description("Where the stretch starts.")
    private ProceduralValue from = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("Where the stretch ends.")
    private ProceduralValue to = ProceduralValue.constant(1);

    public ProceduralSpan() {
    }

    public ProceduralSpan(double from, double to) {
        this.from = ProceduralValue.constant(from);
        this.to = ProceduralValue.constant(to);
    }

    /** This stretch with any range at its ends rolled once. */
    public ProceduralSpan rolled(RNG rng) {
        return new ProceduralSpan(from == null ? 0 : from.sample(rng, 0), to == null ? 1 : to.sample(rng, 0));
    }

    public double from() {
        return Math.min(start(), end());
    }

    public double to() {
        return Math.max(start(), end());
    }

    private double start() {
        return from == null ? 0 : from.at(0);
    }

    private double end() {
        return to == null ? 1 : to.at(0);
    }

    public boolean contains(double t) {
        return t >= from() - 1e-9 && t <= to() + 1e-9;
    }
}
