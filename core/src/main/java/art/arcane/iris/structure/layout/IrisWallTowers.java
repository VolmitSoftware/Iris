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

import art.arcane.iris.generation.procedural.built.PartRoof;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.volmlib.util.math.RNG;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@Description("The towers of a wall. One stands at every corner, at both ends of a gap and along long runs.")
@Data
public class IrisWallTowers {
    @Description("Their ground plan.")
    private WallTowerShape shape = WallTowerShape.ROUND;

    @MinNumber(PackLimits.MIN_WALL_TOWER_WIDTH)
    @MaxNumber(PackLimits.MAX_WALL_TOWER_WIDTH)
    @Description("How wide they are, in blocks. An even width is rounded up. Every tower draws its own, those beside a gate take the most.")
    private ProceduralValue width = ProceduralValue.constant(7);

    @MinNumber(PackLimits.MIN_WALL_TOWER_RISE)
    @MaxNumber(PackLimits.MAX_WALL_TOWER_RISE)
    @Description("How much higher than the walk their tops are, in blocks. From 4 up they have a room the walk leads through. Every tower draws its own, those beside a gate take the most.")
    private ProceduralValue rise = ProceduralValue.constant(5);

    @MinNumber(PackLimits.MIN_WALL_TOWER_SPACING)
    @MaxNumber(PackLimits.MAX_WALL_TOWER_SPACING)
    @Description("About how many blocks apart they stand along a long run.")
    private int spacing = 28;

    @ArrayType(type = PartRoof.class)
    @Description("Their roofs. Every tower draws one of those whose \"when\" holds, and paints it with the materials of the site's theme. Without any the tops are open.")
    private KList<PartRoof> roofs = new KList<>();

    @ArrayType(type = IrisLayoutPiece.class)
    @Description("Objects that stand in place of the generated towers. Their front faces into the site, and a procedural object may read how high the walk is above their ground from its param rampart.")
    private KList<IrisLayoutPiece> objects = new KList<>();

    /** From the middle of the widest tower to its outermost blocks, without the middle. */
    int widestRadius() {
        return most(width, PackLimits.MAX_WALL_TOWER_WIDTH) / 2;
    }

    int highestRise() {
        return most(rise, PackLimits.MAX_WALL_TOWER_RISE);
    }

    /** How far the eaves of the widest roof reach past the towers; the battlements of an open top take one block too. */
    int eaves() {
        return roofs.stream().mapToInt(PartRoof::reach).reduce(1, Math::max);
    }

    int drawRadius(RNG rng) {
        return drawn(width, PackLimits.MIN_WALL_TOWER_WIDTH, PackLimits.MAX_WALL_TOWER_WIDTH, rng) / 2;
    }

    int drawRise(RNG rng) {
        return drawn(rise, PackLimits.MIN_WALL_TOWER_RISE, PackLimits.MAX_WALL_TOWER_RISE, rng);
    }

    private static int most(ProceduralValue value, int limit) {
        return (int) Math.round(Math.min(value.highest(), limit));
    }

    private static int drawn(ProceduralValue value, int least, int most, RNG rng) {
        return (int) Math.round(Math.clamp(value.sample(rng, 0), least, most));
    }
}
