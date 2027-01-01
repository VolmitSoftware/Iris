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

import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.Unset;
import art.arcane.iris.pack.schema.annotation.UnsetValue;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.ObjectMirror;
import art.arcane.volmlib.util.documentation.Description;

import java.util.Collections;
import java.util.List;

@Description("Another object placed as a part, standing on its spot: a procedural object or a saved one. It keeps its own blocks; give the part a role of its own to decorate them.")
public final class PartObject {
    @Required
    @RegistryListResource(IrisObject.class)
    @Description("The objects to choose from.")
    @ArrayType(type = String.class, min = 1)
    private List<String> place = List.of();

    @ArrayType(type = InstanceInput.class)
    @Description("Set named params of the linked procedural object for this instance. Unlisted params keep their own rolls.")
    private List<InstanceInput> inputs = List.of();

    public List<InstanceInput> inputs() { return inputs == null ? List.of() : Collections.unmodifiableList(inputs); }

    @MinNumber(PackLimits.MIN_PROCEDURAL_FACING)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_FACING)
    @Description("The compass direction in degrees its front looks, to the nearest quarter turn. 0 is south, the way objects are drawn. Unset, away from the center of its cluster or branch, or as drawn.")
    @Unset(UnsetValue.OUTWARD)
    private ProceduralValue facing;

    @Description("Whether it may be flipped left to right.")
    private ObjectMirror mirror = ObjectMirror.NONE;

    public List<String> place() {
        return place == null ? List.of() : Collections.unmodifiableList(place);
    }

    public ProceduralValue facing() {
        return facing;
    }

    public ObjectMirror mirror() {
        return mirror == null ? ObjectMirror.NONE : mirror;
    }
}
