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

package art.arcane.iris.world.storage.matter;

import art.arcane.volmlib.util.data.palette.Palette;
import art.arcane.volmlib.util.matter.Sliced;
import art.arcane.volmlib.util.matter.slices.RawMatter;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@Sliced
public final class CoveredObjectsMatter extends RawMatter<CoveredObjects> {
    private static final int CUSTOM = 1;
    private static final int MATERIAL = 1 << 1;
    private static final int TILE = 1 << 2;
    private static final PlatformBlockMatter STATES = new PlatformBlockMatter();
    private static final IdentifierMatter IDENTIFIERS = new IdentifierMatter();
    private static final TreeBlockMaterialMatter MATERIALS = new TreeBlockMaterialMatter();
    private static final TileMatter TILES = new TileMatter();

    public CoveredObjectsMatter() {
        this(1, 1, 1);
    }

    public CoveredObjectsMatter(int width, int height, int depth) {
        super(width, height, depth, CoveredObjects.class);
    }

    @Override
    public Palette<CoveredObjects> getGlobalPalette() {
        return null;
    }

    @Override
    public void writeNode(CoveredObjects covered, DataOutputStream output) throws IOException {
        output.writeShort(covered.blocks().size());
        for (CoveredObjects.Block block : covered.blocks()) {
            output.writeByte((block.custom() == null ? 0 : CUSTOM) | (block.material() == null ? 0 : MATERIAL) | (block.tile() == null ? 0 : TILE));
            output.writeUTF(block.marker());
            STATES.writeNode(block.state(), output);
            if (block.custom() != null) {
                IDENTIFIERS.writeNode(block.custom(), output);
            }
            if (block.material() != null) {
                MATERIALS.writeNode(block.material(), output);
            }
            if (block.tile() != null) {
                TILES.writeNode(block.tile(), output);
            }
        }
    }

    @Override
    public CoveredObjects readNode(DataInputStream input) throws IOException {
        int count = input.readUnsignedShort();
        List<CoveredObjects.Block> blocks = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            int parts = input.readUnsignedByte();
            if ((parts & ~(CUSTOM | MATERIAL | TILE)) != 0) {
                throw new IOException("Unknown covered block parts " + parts);
            }
            blocks.add(new CoveredObjects.Block(input.readUTF(), STATES.readNode(input),
                    (parts & CUSTOM) == 0 ? null : IDENTIFIERS.readNode(input),
                    (parts & MATERIAL) == 0 ? null : MATERIALS.readNode(input),
                    (parts & TILE) == 0 ? null : TILES.readNode(input)));
        }
        return new CoveredObjects(blocks);
    }
}
