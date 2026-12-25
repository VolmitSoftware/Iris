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

package art.arcane.iris.world.storage.matter;


import art.arcane.volmlib.util.matter.IrisMatter;


public final class IrisMatterSupport {
    private static boolean registered;

    private IrisMatterSupport() {
    }

    public static synchronized void ensureRegistered() {
        if (registered) {
            return;
        }

        IrisMatter.registerSliceType(new EntityMatter());
        IrisMatter.registerSliceType(new CoveredObjectsMatter());
        IrisMatter.registerSliceType(new CustomBlockOwnershipMatter());
        IrisMatter.registerSliceType(new GroundFinishMatter());
        IrisMatter.registerSliceType(new ObjectContinuationMatter());
        IrisMatter.registerSliceType(new TreeCanopyMatter());
        IrisMatter.registerSliceType("art.arcane.iris.core.link.Identifier", new IdentifierMatter());
        IrisMatter.registerSliceType("art.arcane.iris.engine.framework.NativeStructureOwnershipBundle", new NativeStructureOwnershipMatter());
        IrisMatter.registerSliceType(new PlatformBlockMatter());
        IrisMatter.registerSliceType("art.arcane.iris.engine.hydrology.cave.HydrologyCaveCell", new HydrologyCaveMatter());
        IrisMatter.registerSliceType("art.arcane.iris.util.project.matter.PreObjectMatterCell", new PreObjectMatter());
        IrisMatter.registerSliceType("art.arcane.iris.engine.object.IrisSpawner", new SpawnerMatter());
        IrisMatter.registerSliceType("art.arcane.iris.util.project.matter.TileWrapper", new TileMatter());
        IrisMatter.registerSliceType("art.arcane.iris.engine.framework.TreeBlockMaterial", new TreeBlockMaterialMatter());
        registered = true;
    }
}
