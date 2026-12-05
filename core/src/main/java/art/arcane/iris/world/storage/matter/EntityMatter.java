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

import art.arcane.volmlib.util.data.Varint;
import art.arcane.volmlib.util.data.palette.Palette;
import art.arcane.volmlib.util.matter.MatterEntity;
import art.arcane.volmlib.util.matter.MatterEntityGroup;
import art.arcane.volmlib.util.matter.Sliced;
import art.arcane.volmlib.util.matter.slices.RawMatter;
import art.arcane.volmlib.util.nbt.io.NBTUtil;
import art.arcane.volmlib.util.nbt.tag.CompoundTag;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

@Sliced
public final class EntityMatter extends RawMatter<MatterEntityGroup> {
    public static final MatterEntityGroup EMPTY = new MatterEntityGroup();

    public EntityMatter() {
        this(1, 1, 1);
    }

    public EntityMatter(int width, int height, int depth) {
        super(width, height, depth, MatterEntityGroup.class);
    }

    @Override
    public Palette<MatterEntityGroup> getGlobalPalette() {
        return null;
    }

    @Override
    public void writeNode(MatterEntityGroup b, DataOutputStream dos) throws IOException {
        Varint.writeUnsignedVarInt(b.getEntities().size(), dos);
        for (MatterEntity i : b.getEntities()) {
            dos.writeByte((int) (i.getXOff() * 255) + Byte.MIN_VALUE);
            dos.writeByte((int) (i.getYOff() * 255) + Byte.MIN_VALUE);
            dos.writeByte((int) (i.getZOff() * 255) + Byte.MIN_VALUE);
            NBTUtil.write(i.getEntityData(), dos, false);
        }
    }

    @Override
    public MatterEntityGroup readNode(DataInputStream din) throws IOException {
        MatterEntityGroup g = new MatterEntityGroup();
        int c = Varint.readUnsignedVarInt(din);

        while (c-- > 0) {
            g.getEntities().add(new MatterEntity(
                    ((int) din.readByte() - Byte.MIN_VALUE) / 255F,
                    ((int) din.readByte() - Byte.MIN_VALUE) / 255F,
                    ((int) din.readByte() - Byte.MIN_VALUE) / 255F,
                    (CompoundTag) NBTUtil.read(din, false).getTag()));
        }

        return g;
    }
}
