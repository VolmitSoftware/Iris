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
import art.arcane.iris.pack.schema.annotation.LocalReference;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.volmlib.util.documentation.Description;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.Accessors;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@Snippet("layout-wall")
@Accessors(chain = true)
@NoArgsConstructor
@Description("A defensive wall around a town or a compound, with towers, gates and a walk on top. It stays level and steps where the land rises, and falls to ruin where the site is decayed.")
@Data
public class IrisLayoutWall {
    @Description("How it is built.")
    private WallKind kind = WallKind.STONE;

    @LocalReference(value = "themes[].materials[].role", open = true)
    @Description("The material of the site's theme it is built of. If the theme also has materials of this name ending in -trim or -floor, they replace trim and floor. Where the theme has none, blocks is used.")
    private String role = "rampart";

    @Description("What it is built of. Unset takes stone bricks, or spruce logs for a PALISADE.")
    private IrisMaterialPalette blocks;

    @Description("What its foot, its corbels and the arches of its gates are made of. A PALISADE stands on it where the ground falls away. Unset takes the same as the wall, or cobblestone under a PALISADE.")
    private IrisMaterialPalette trim;

    @Description("What its walk and the floors of its towers are made of. Unset takes the same as the wall, or spruce planks for a PALISADE.")
    private IrisMaterialPalette floor;

    @MinNumber(PackLimits.MIN_WALL_HEIGHT)
    @MaxNumber(PackLimits.MAX_WALL_HEIGHT)
    @Description("How high the walk on top is above the ground, in blocks.")
    private int height = 7;

    @MinNumber(PackLimits.MIN_WALL_THICKNESS)
    @MaxNumber(PackLimits.MAX_WALL_THICKNESS)
    @Description("How thick it is, in blocks. One block leaves no room for a walk.")
    private int thickness = 3;

    @Description("If true it has battlements. If false a plain ledge runs along the top.")
    private boolean battlements = true;

    @Description("If true the battlements stand out over the wall on corbels. A PALISADE has none.")
    private boolean overhang = true;

    @Description("If true stairs lead up to the walk from the inside, beside every gate and along every long run.")
    private boolean stairs = true;

    @Description("Its towers.")
    private IrisWallTowers towers = new IrisWallTowers();

    @Description("Its gates.")
    private IrisWallGates gates = new IrisWallGates();

    @Description("A ditch around it with a bridge at every gate. Unset digs none.")
    private IrisWallMoat moat;

    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient WallMaterials.Usual usual = new WallMaterials.Usual();

    WallMaterials.Usual usual() {
        return usual;
    }

    /** The roles of the site's theme it is built from. */
    public List<String> roles() {
        return Arrays.stream(WallRole.values()).map(part -> part.key(role)).toList();
    }

    /** Every entry the wall may draw objects from. */
    public List<IrisLayoutPiece> pieces() {
        List<IrisLayoutPiece> pieces = new ArrayList<>(towers.getObjects());
        pieces.addAll(gates.getObjects());
        return pieces;
    }
}
