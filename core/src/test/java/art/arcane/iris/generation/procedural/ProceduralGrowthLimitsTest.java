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

import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.structure.object.IrisObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.URISyntaxException;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** The procedural limits of {@link PackLimits} are the ones an object meets while it grows. */
public class ProceduralGrowthLimitsTest {
    private static final String STONE = "\"variants\":1,\"materials\":[{\"role\":\"main\",\"block\":\"minecraft:stone\"}]";

    private ProceduralFixture fixture;

    @Before
    public void bind() throws URISyntaxException {
        fixture = ProceduralFixture.bind();
    }

    @After
    public void unbind() {
        ProceduralFixture.unbind();
    }

    @Test
    public void everyCopyCountsAsAPart() {
        assertEquals(PackLimits.MAX_PROCEDURAL_PARTS, 1 + 127 + 127 * 128);
        String clusters = "{\"cluster\":{\"count\":127,\"part\":{\"cluster\":{\"count\":128,\"part\":{}}}}}";
        assertTrue(grow(clusters).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> grow(clusters + ",{}"));
    }

    @Test
    public void aClusterStopsAtItsMostCopies() {
        IrisObject object = grown("{\"cluster\":{\"count\":300,\"radius\":200,\"layout\":\"LINE\",\"part\":{\"stem\":{\"length\":1}}}}");
        assertEquals(PackLimits.MAX_PROCEDURAL_COPIES, object.getBlocks().size());
    }

    @Test
    public void aStemEndsAtItsLongest() {
        assertEquals(PackLimits.MAX_PROCEDURAL_STEM_LENGTH, grown("{\"stem\":{\"length\":300}}").getH());
        assertEquals(PackLimits.MAX_PROCEDURAL_STEM_LENGTH - 1, grown("{\"stem\":{\"length\":255}}").getH());
    }

    @Test
    public void aBlobStopsAtItsLargestRadius() {
        int widest = grown(disc(PackLimits.MAX_PROCEDURAL_BLOB_RADIUS, 1)).getW();
        assertEquals(widest, grown(disc(200, 1)).getW());
        assertEquals(widest - 2, grown(disc(PackLimits.MAX_PROCEDURAL_BLOB_RADIUS - 1, 1)).getW());
    }

    @Test
    public void aPartReachingTooFarFromItsCenterIsRefused() {
        double widestStretch = (PackLimits.MAX_PROCEDURAL_REACH - 1D) / PackLimits.MAX_PROCEDURAL_BLOB_RADIUS;
        grown(disc(PackLimits.MAX_PROCEDURAL_BLOB_RADIUS, widestStretch));
        assertThrows(IllegalArgumentException.class, () -> grow(disc(PackLimits.MAX_PROCEDURAL_BLOB_RADIUS, widestStretch + 0.001D)));
    }

    @Test
    public void groundDecorationsHaveALargestRadius() {
        assertTrue(decorated(PackLimits.MAX_PROCEDURAL_GROUND_RADIUS).isPresent());
        assertThrows(IllegalArgumentException.class, () -> decorated(PackLimits.MAX_PROCEDURAL_GROUND_RADIUS + 0.5D));
    }

    private Optional<IrisObject> decorated(double radius) {
        return fixture.written("{" + STONE + ",\"parts\":[{\"stem\":{\"length\":1}}],\"decorations\":[{\"at\":\"GROUND\","
                + "\"block\":\"minecraft:stone\",\"chance\":0,\"radius\":" + radius + "}]}").previewVariant(0);
    }

    private static String disc(double radius, double stretch) {
        return "{\"blob\":{\"radius\":" + radius + ",\"height\":0,\"depth\":0,\"stretchX\":" + stretch + "}}";
    }

    private IrisObject grown(String parts) {
        return grow(parts).orElseThrow();
    }

    private Optional<IrisObject> grow(String parts) {
        return fixture.written("{" + STONE + ",\"parts\":[" + parts + "]}").previewVariant(0);
    }
}
