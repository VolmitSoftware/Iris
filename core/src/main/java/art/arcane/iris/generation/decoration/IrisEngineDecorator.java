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

package art.arcane.iris.generation.decoration;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineAssignedComponent;
import art.arcane.iris.generation.runtime.EngineDecorator;
import art.arcane.volmlib.util.documentation.BlockCoordinates;
import art.arcane.volmlib.util.math.RNG;
import lombok.Getter;

import java.util.Set;

public abstract class IrisEngineDecorator extends EngineAssignedComponent implements EngineDecorator {
    @Getter
    private final IrisDecorationPart part;
    private final boolean defersRNG;

    public IrisEngineDecorator(Engine engine, String name, IrisDecorationPart part) {
        super(engine, name + " Decorator");
        this.part = part;
        this.defersRNG = Set.of(IrisSurfaceDecorator.class, IrisCeilingDecorator.class, IrisShoreLineDecorator.class,
                IrisSeaSurfaceDecorator.class, IrisSeaFloorDecorator.class).contains(getClass());
    }

    public static long seedForPart(long baseSeed, IrisDecorationPart part) {
        return DecoratorCore.partSeed(baseSeed, part);
    }

    /** Whether the RNG of a column can wait for its first draw. A subclass may keep state in its own getRNG, or fail there. */
    boolean defersRNG() {
        return defersRNG;
    }

    /** The RNG of the column, or null where it is made at the first draw. */
    RNG columnRNG(int x, int z) {
        return defersRNG ? null : getRNG(x, z);
    }

    @BlockCoordinates
    protected RNG getRNG(int x, int z) {
        long seed = DecoratorCore.partSeed(getSeed(), part);
        long modX = 29356788L ^ (part.ordinal() + 6);
        long modZ = 10439677L ^ (part.ordinal() + 1);
        return new RNG(x * modX + z * modZ + seed);
    }
}
