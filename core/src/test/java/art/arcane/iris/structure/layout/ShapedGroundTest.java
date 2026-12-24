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

import art.arcane.iris.testsupport.MantleChunks;
import art.arcane.iris.world.storage.matter.IrisMatterSupport;
import art.arcane.volmlib.util.matter.IrisMatter;
import art.arcane.volmlib.util.matter.Matter;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ShapedGroundTest {
    @Before
    public void registerStorage() {
        IrisMatterSupport.ensureRegistered();
    }

    @Test
    public void movedGroundIsReadBackByColumn() {
        MantleChunks chunks = new MantleChunks(256);
        chunks.set(18, 90, -30, GroundFinish.class, GroundFinish.PLANTED);
        chunks.set(19, 80, -30, GroundFinish.class, GroundFinish.BARE);

        ShapedGround shaped = ShapedGround.of(chunks.mantle(), 1, -2);

        assertEquals(90, shaped.height(2, 2, 70));
        assertFalse(shaped.isBare(2, 2));
        assertTrue(shaped.isBare(3, 2));
        assertEquals("a column nothing shaped", 70, shaped.height(4, 2, 70));
        assertFalse(shaped.isBare(4, 2));
    }

    @Test
    public void theLandBesideASiteStaysNaturalButIsKept() {
        MantleChunks chunks = new MantleChunks(256);
        chunks.set(18, 90, -30, GroundFinish.class, GroundFinish.KEPT);
        chunks.set(19, 80, -30, GroundFinish.class, GroundFinish.PLANTED);
        chunks.set(19, 90, -30, GroundFinish.class, GroundFinish.KEPT);

        ShapedGround shaped = ShapedGround.of(chunks.mantle(), 1, -2);

        assertTrue(shaped.isKept(2, 2));
        assertFalse(shaped.isShaped(2, 2));
        assertFalse(shaped.isBare(2, 2));
        assertEquals(70, shaped.height(2, 2, 70));
        assertTrue(shaped.isKept(3, 2));
        assertEquals("what shaped the ground counts", 80, shaped.height(3, 2, 70));
        assertFalse(shaped.isKept(4, 2));
    }

    @Test
    public void aChunkWithoutStructuresKeepsItsGround() {
        ShapedGround shaped = ShapedGround.of(new MantleChunks(256).mantle(), 0, 0);

        assertEquals(64, shaped.height(5, 5, 64));
        assertFalse(shaped.isBare(5, 5));
        assertFalse(shaped.isKept(5, 5));
    }

    @Test
    public void theFinishSurvivesASave() throws IOException {
        IrisMatter matter = new IrisMatter(2, 1, 1);
        matter.<GroundFinish>slice(GroundFinish.class).set(0, 0, 0, GroundFinish.PLANTED);
        matter.<GroundFinish>slice(GroundFinish.class).set(1, 0, 0, GroundFinish.BARE);
        ByteArrayOutputStream saved = new ByteArrayOutputStream();
        matter.write(saved);

        Matter loaded = Matter.read(new ByteArrayInputStream(saved.toByteArray()));

        assertEquals(GroundFinish.PLANTED, loaded.<GroundFinish>getSlice(GroundFinish.class).get(0, 0, 0));
        assertEquals(GroundFinish.BARE, loaded.<GroundFinish>getSlice(GroundFinish.class).get(1, 0, 0));
    }
}
