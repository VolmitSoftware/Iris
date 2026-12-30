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

package art.arcane.iris.generation.procedural;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.built.BlockForm;
import art.arcane.iris.generation.procedural.built.BlockForms;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.validation.ContentGate;
import art.arcane.iris.structure.object.FixtureTiles;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.math.RNG;

import java.util.HashMap;
import java.util.Map;

/** Builds objects block by block for the procedural objects, with blocks as the platform has them. */
public final class ObjectBuilder {
    private final IrisData data;
    private final PackRuntime runtime;
    private final Map<String, NativeBlockState> states = new HashMap<>();
    private final Map<Property, NativeBlockState> properties = new HashMap<>();
    private record Property(NativeBlockState state, String name, String value) {}
    private final Map<Cut, NativeBlockState> cuts = new HashMap<>();
    private record Cut(String material, BlockForm form) {}
    private final Map<Aged, NativeBlockState> aged = new HashMap<>();
    private record Aged(NativeBlockState state, BlockForms.Weathering weathering) {}

    private final Map<Long, RNG> paletteRngs = new HashMap<>();

    public ObjectBuilder(IrisData data) {
        this.data = data;
        this.runtime = PackRuntime.forPack(data);
    }

    /** The platform's state for {@code key}; null when the platform has no such block. */
    public NativeBlockState block(String key) {
        return states.computeIfAbsent(key, name -> ContentGate.stateOrNull(data, name));
    }

    /** The block {@code palette} gives at the position when its noise is seeded with {@code seed}. */
    public NativeBlockState pick(IrisMaterialPalette palette, long seed, int x, int y, int z) {
        return palette.get(paletteRngs.computeIfAbsent(seed, RNG::new), x, y, z, runtime);
    }

    /** A material rule samples the same noise resources as the recipe's modifiers. */
    public art.arcane.volmlib.util.noise.CNG field(art.arcane.iris.generation.noise.IrisGeneratorStyle style, long seed) {
        return style.create(seed, runtime);
    }

    public boolean isAir(NativeBlockState state) {
        return B.isAir(state);
    }

    /** Whether {@code state} is wood: a block of a tree that is not a leaf. */
    public boolean isLog(NativeBlockState state) {
        return state.isTreeBlock() && !ProceduralBlocks.hasProperty(state, "distance");
    }

    /** {@code state} with the property set, as the platform sets it; {@code state} itself when the block does not accept it. */
    public NativeBlockState withPropertyIfAccepted(NativeBlockState state, String name, String value) {
        return properties.computeIfAbsent(new Property(state, name, value), ignored -> {
            try {
                NativeBlockState changed = state.withProperty(name, value);
                return changed == null ? state : changed;
            } catch (IllegalArgumentException notAccepted) {
                return state;
            }
        });
    }

    /** The member of the family of {@code material} with the form; {@code material} itself when nothing comes close. */
    public NativeBlockState cut(NativeBlockState material, BlockForm form) {
        return form == BlockForm.FULL ? material
                : cuts.computeIfAbsent(new Cut(BlockForms.nameOf(material), form), ignored -> BlockForms.member(material, form));
    }

    /** The weathered relative of {@code state}; {@code state} itself when the platform has none. */
    public NativeBlockState worn(NativeBlockState state, BlockForms.Weathering weathering) {
        return aged.computeIfAbsent(new Aged(state, weathering), ignored -> BlockForms.worn(state, weathering));
    }

    /** The object of {@code blocks}, put in their order, {@code width} by {@code height} by {@code depth}. */
    public IrisObject build(String name, ProceduralShape shape) {
        IrisObject object = new IrisObject(shape.width(), shape.height(), shape.depth());
        object.setLoadKey(name);
        object.setTreeGrounding(shape.grounding());
        object.setAttachmentSupports(shape.attachments());
        object.setStands(shape.stands());
        object.setDetails(shape.details());
        object.setLoader(data);
        for (ProceduralBlock block : shape.blocks()) {
            object.getBlocks().put(new IrisBlockVector(block.x(), block.y(), block.z()), block.state());
        }
        shape.tiles().forEach((position, tile) -> object.getStates().put(position, tile));
        keepContents(object);
        return object;
    }

    /** Gives the blocks that hold something their block entities, so a saved or exported copy has them too. */
    private static void keepContents(IrisObject object) {
        if (object.getDetails() == null) {
            return;
        }
        object.getDetails().fixtures().forEach((position, fixture) -> {
            TileData tile = FixtureTiles.saved(object.getBlocks().get(position), fixture);
            if (tile != null) {
                object.getStates().put(position, tile);
            }
        });
    }
}
