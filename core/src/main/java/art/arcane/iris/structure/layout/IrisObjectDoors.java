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

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.object.IrisBlockMarker;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.ObjectDetails;
import art.arcane.iris.structure.object.ObjectFixture;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Accessors(chain = true)
@NoArgsConstructor
@Description("What the saved object with the same name has besides its blocks: doorways that dungeons and assemblies join and paths lead up to, and markers on its blocks.")
@Data
@EqualsAndHashCode(callSuper = false)
public class IrisObjectDoors extends IrisRegistrant {
    public static final String FOLDER = "doors";

    @ArrayType(type = IrisObjectDoor.class)
    @Description("Every doorway of the object. In a dungeon or an assembly, a side without one stays closed.")
    private KList<IrisObjectDoor> doors = new KList<>();

    @ArrayType(type = IrisBlockMarker.class)
    @Description("Markers on blocks of the object, for the creatures that belong to it.")
    private KList<IrisBlockMarker> markers = new KList<>();

    /** Gives the object its markers. Those on no block of it are left out, and a block keeps the first. */
    public void mark(IrisObject object) {
        Map<IrisBlockVector, ObjectFixture> fixtures = new HashMap<>();
        for (IrisBlockMarker marked : markers) {
            IrisBlockVector at = center(marked.getPosition(), object.getW(), object.getH(), object.getD());
            ObjectFixture fixture = B.isAir(object.getBlocks().get(at)) ? null : ObjectFixture.of(null, null, marked.getMarker(), null);
            if (fixture != null) {
                fixtures.putIfAbsent(at, fixture);
            }
        }
        if (!fixtures.isEmpty()) {
            object.setDetails(new ObjectDetails(null, fixtures, List.of(), List.of(), false));
        }
    }

    /** Where an object keeps the block that lies at {@code position} from its lowest north-western corner. */
    public static IrisBlockVector center(IrisPosition position, int width, int height, int depth) {
        return new IrisBlockVector(position.getX() - width / 2, position.getY() - height / 2, position.getZ() - depth / 2);
    }

    @Override
    public String getFolderName() {
        return FOLDER;
    }

    @Override
    public String getTypeName() {
        return "Doors";
    }
}
