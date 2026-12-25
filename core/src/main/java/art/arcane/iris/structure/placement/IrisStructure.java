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

package art.arcane.iris.structure.placement;

import art.arcane.iris.structure.layout.IrisStructureLayout;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.structure.object.IrisObjectLoot;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectReplace;
import art.arcane.iris.world.loot.IrisLootTable;

import art.arcane.iris.pack.validation.CompatAction;
import art.arcane.iris.pack.validation.CompatFinding;
import art.arcane.iris.pack.validation.CompatRegistry;
import art.arcane.iris.pack.validation.CompatStatus;
import art.arcane.iris.pack.validation.ContentGate;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.iris.pack.schema.annotation.RegistryListVanillaStructure;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.volmlib.util.collection.KList;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
@Description("A structure Iris generates from a layout: a dungeon, a town, a compound or a single site. The layout decides which objects it places and where, and shapes the ground around them.")
@Data
@EqualsAndHashCode(callSuper = false)
public class IrisStructure extends IrisRegistrant {
    @Required
    @Description("The rules the structure is built from.")
    private IrisStructureLayout layout;

    @MinNumber(PackLimits.MIN_STRUCTURE_SIZE_CHUNKS)
    @MaxNumber(PackLimits.MAX_STRUCTURE_SIZE_CHUNKS)
    @Description("How far the structure may reach from its start, in chunks.")
    private int maxSizeChunks = 8;

    @ArrayType(min = 1, type = IrisObjectReplace.class)
    @Description("Find-and-replace block edits applied to every piece of this structure, using the exact same syntax as an object's 'edit'. For example, replace stone bricks with obsidian.")
    private KList<IrisObjectReplace> edit = new KList<>();

    @ArrayType(type = String.class, min = 1)
    @RegistryListResource(IrisLootTable.class)
    @Description("Loot tables applied to containers placed by this structure's pieces.")
    private KList<String> loot = new KList<>();

    @RegistryListVanillaStructure
    @Description("The vanilla or datapack structure this one stands in for. A dimension placement with nativeSuppression REPLACE_SOURCE turns that structure off.")
    private String vanillaSource = "";

    public IrisObjectPlacement createLootPlacement(String objectKey) {
        IrisObjectPlacement placement = new IrisObjectPlacement();
        placement.getPlace().add(objectKey);
        placement.setOverrideGlobalLoot(false);
        if (loot == null) {
            return placement;
        }
        for (String lootTable : loot) {
            if (lootTable != null && !lootTable.isBlank()) {
                placement.getLoot().add(new IrisObjectLoot().setName(lootTable).setWeight(1));
            }
        }
        return placement;
    }

    /**
     * When no object of its layout is left to place, the structure cannot generate on this server and every placement that
     * lists it skips it.
     */
    @Override
    public CompatStatus evaluateCompat(ContentGate gate) {
        CompatStatus base = super.evaluateCompat(gate);

        if (base.excluded() || gate == null || !gate.ready() || layout == null) {
            return base;
        }

        IrisData data = getLoader();

        if (data == null) {
            return base;
        }

        CompatFinding missing = layout.missingObject(data);
        return missing == null ? base : excluded(gate, base, missing.registry(), missing.key(),
                "no object of its layout is available");
    }

    private CompatStatus excluded(ContentGate gate, CompatStatus base, CompatRegistry registry, String key, String cause) {
        CompatFinding excluded = new CompatFinding(registry, key, CompatAction.EXCLUDED, "structure", getLoadKey(), cause);
        gate.report().record(excluded);
        KList<CompatFinding> reasons = new KList<>(base.reasons());
        reasons.add(excluded);
        return CompatStatus.excludedBy(reasons);
    }

    @Override
    public String getFolderName() {
        return "structures";
    }

    @Override
    public String getTypeName() {
        return "Structure";
    }

    public IrisStructureLayout requireLayout() {
        if (layout == null) {
            throw new IllegalStateException("Iris structure '" + getLoadKey() + "' has no layout");
        }
        return layout;
    }
}
