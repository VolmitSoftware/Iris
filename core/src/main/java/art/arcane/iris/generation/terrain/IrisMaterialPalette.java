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

package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.volmlib.nativelib.terrain.structure.StructurePalette;

import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseStyle;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.util.cache.AtomicCache;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.Optional;

@Snippet("palette")
@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
@Description("A palette of materials")
@Data
public class IrisMaterialPalette implements StructurePalette {
    private static final int LAYER_GENERATOR_SALT = -23_498_896;

    private final transient AtomicCache<KList<NativeBlockState>> blockData = new AtomicCache<>();
    @Description("The style of noise")
    private IrisGeneratorStyle style = NoiseStyle.STATIC.style();
    @MinNumber(0.0001)
    @Description("The terrain zoom mostly for zooming in on a wispy palette")
    private double zoom = 5;
    @Required
    @ArrayType(min = 1, type = IrisBlockData.class)
    @Description("The palette of blocks to be used in this layer")
    private KList<IrisBlockData> palette = new UnsetPalette();

    public boolean isFallbackPalette() {
        return palette instanceof UnsetPalette unset && unset.size() == 1 && unset.get(0) == unset.stone;
    }

    public NativeBlockState get(RNG rng, double x, double y, double z, PackRuntime runtime) {
        KList<NativeBlockState> localBlockData = getBlockData(runtime.data());
        int blockDataSize = localBlockData.size();
        if (blockDataSize == 0) {
            return null;
        }

        if (blockDataSize == 1) {
            return localBlockData.get(0);
        }

        CNG generator = getLayerGenerator(rng, runtime);
        if (style.isSeeded()) {
            return generator.fit(localBlockData, x, z);
        }

        double scaledX = x / zoom;
        double scaledY = y / zoom;
        double scaledZ = z / zoom;
        return generator.fit(localBlockData, scaledX, scaledY, scaledZ);
    }

    public Optional<TileData> getTile(RNG rng, double x, double y, double z, IrisData rdata) {
        if (getBlockData(rdata).isEmpty())
            return Optional.empty();

        TileData tile = getBlockData(rdata).size() == 1 ? palette.get(0).tryGetTile(rdata) : palette.getRandom(rng).tryGetTile(rdata);
        return tile != null ? Optional.of(tile) : Optional.empty();
    }

    public CNG getLayerGenerator(RNG rng, PackRuntime runtime) {
        int generatorSignature = LAYER_GENERATOR_SALT + getBlockData(runtime.data()).size();
        return runtime.materialPaletteGenerator(this, rng.getSeed() + generatorSignature);
    }

    public CNG createLayerGenerator(long seed, PackRuntime runtime) {
        return style.createNoCache(new RNG(seed), runtime);
    }

    public IrisMaterialPalette qclear() {
        palette.clear();
        return this;
    }

    public KList<IrisBlockData> add(String b) {
        palette.add(new IrisBlockData(b));

        return palette;
    }

    public IrisMaterialPalette qadd(String b) {
        palette.add(new IrisBlockData(b));

        return this;
    }

    public KList<NativeBlockState> getBlockData(IrisData rdata) {
        return blockData.aquire(() ->
        {
            KList<NativeBlockState> blockData = new KList<>();
            for (IrisBlockData ix : palette) {
                NativeBlockState bx = ix.getBlockData(rdata);
                if (bx != null) {
                    for (int i = 0; i < ix.getWeight(); i++) {
                        blockData.add(bx);
                    }
                }
            }

            return blockData;
        });
    }

    public IrisMaterialPalette zero() {
        palette.clear();
        return this;
    }

    /**
     * What a palette holds until a pack names its blocks. The stone goes away with it.
     */
    private static final class UnsetPalette extends KList<IrisBlockData> {
        private final transient IrisBlockData stone = new IrisBlockData("STONE");

        private UnsetPalette() {
            add(stone);
        }
    }
}
