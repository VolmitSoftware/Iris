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

package art.arcane.iris.generation.procedural.built;

import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Unset;
import art.arcane.iris.pack.schema.annotation.UnsetValue;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.volmlib.util.math.RNG;

@Description("A square or round block of material, such as a floor, a plinth, a stepped pyramid or a hollow room. The front and whatever stands on it follow its box.")
public final class PartBox implements BuiltPart {
    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("Blocks from side to side.")
    private ProceduralValue width = ProceduralValue.constant(5);

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("Blocks from bottom to top.")
    private ProceduralValue height = ProceduralValue.constant(4);

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("Blocks from front to back.")
    private ProceduralValue depth = ProceduralValue.constant(5);

    @Description("If true it is round instead of square.")
    private boolean round = false;

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("Blocks each side leans in for every block up: 0.25 is a sturdy plinth, 1 a pyramid.")
    private ProceduralValue taper = ProceduralValue.constant(0);

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("How thick the walls are when it is hollow. Unset, it is solid.")
    @Unset(UnsetValue.NONE)
    private ProceduralValue walls;

    @Description("If true a hollow box has a floor of the floor role.")
    private boolean floor = true;

    @Description("If true a hollow box is closed at the top.")
    private boolean lid = false;

    @Description("What its blocks are cut to, such as fences around a pen.")
    private BlockForm form = BlockForm.FULL;

    @Override
    public BuildBox build(BuildSite site, RNG rng) {
        BuildBox box = site.standing(Rolled.blocks(width, 5, 1, PackLimits.MAX_BUILDING_SIZE, rng),
                Rolled.blocks(height, 4, 1, PackLimits.MAX_BUILDING_SIZE, rng), Rolled.blocks(depth, 5, 1, PackLimits.MAX_BUILDING_SIZE, rng));
        double lean = Rolled.number(taper, 0, 0, PackLimits.MAX_BUILDING_SIZE, rng);
        int thick = walls == null ? 0 : Rolled.blocks(walls, 1, 1, PackLimits.MAX_BUILDING_SIZE, rng);
        BuildBlock block = BuildBlock.of(null, BlockShape.of(form == null ? BlockForm.FULL : form));
        int topY = box.minY();
        for (int y = box.minY(); y <= box.maxY(); y++) {
            int inset = (int) Math.round(lean * y);
            if (box.minX() + inset > box.maxX() - inset || box.minZ() + inset > box.maxZ() - inset) {
                break;
            }
            topY = y;
            boolean cap = lid && y == box.maxY();
            for (int x = box.minX() + inset; x <= box.maxX() - inset; x++) {
                for (int z = box.minZ() + inset; z <= box.maxZ() - inset; z++) {
                    if (!isInside(box, x, z, inset)) {
                        continue;
                    }
                    if (thick == 0 || cap || !isInside(box, x, z, inset + thick)) {
                        site.put(x, y, z, block);
                    } else if (floor && y == box.minY()) {
                        site.put(x, y, z, BuildBlock.of(BuildRole.FLOOR.key()));
                    } else {
                        site.clear(x, y, z);
                    }
                }
            }
        }
        int inset = (int) Math.round(lean * topY);
        return new BuildBox(box.minX() + inset, box.minY(), box.minZ() + inset, box.maxX() - inset, topY, box.maxZ() - inset);
    }

    private boolean isInside(BuildBox box, int x, int z, int inset) {
        if (x < box.minX() + inset || x > box.maxX() - inset || z < box.minZ() + inset || z > box.maxZ() - inset) {
            return false;
        }
        if (!round) {
            return true;
        }
        double radiusX = box.width() / 2D - inset;
        double radiusZ = box.depth() / 2D - inset;
        double aside = (x - (box.minX() + box.maxX()) / 2D) / radiusX;
        double along = (z - (box.minZ() + box.maxZ()) / 2D) / radiusZ;
        return aside * aside + along * along <= 1;
    }
}
