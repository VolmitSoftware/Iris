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

import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@Description("The doorways of the saved object with the same name. Dungeons and assemblies join them, and paths lead up to the front one.")
@Data
@EqualsAndHashCode(callSuper = false)
public class IrisObjectDoors extends IrisRegistrant {
    public static final String FOLDER = "doors";

    @Required
    @ArrayType(type = IrisObjectDoor.class, min = 1)
    @Description("Every doorway of the object. In a dungeon or an assembly, a side without one stays closed.")
    private KList<IrisObjectDoor> doors = new KList<>();

    @Override
    public String getFolderName() {
        return FOLDER;
    }

    @Override
    public String getTypeName() {
        return "Doors";
    }
}
