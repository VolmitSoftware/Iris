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
package art.arcane.iris.structure.object;

import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.world.entity.IrisMarker;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@Description("A marker on one block of a saved object. The object brings it along wherever it is placed.")
@Data
public class IrisBlockMarker {
    @Required
    @Description("The block that is marked, counted from the object's lowest north-western corner, which is 0, 0, 0. Creatures stand on it. A block holds one marker.")
    private IrisPosition position = new IrisPosition();

    @Required
    @RegistryListResource(IrisMarker.class)
    @Description("The marker the block gets.")
    private String marker = "";
}
