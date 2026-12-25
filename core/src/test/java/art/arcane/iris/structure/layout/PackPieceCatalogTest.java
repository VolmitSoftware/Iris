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

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.testsupport.PlainBlocks;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class PackPieceCatalogTest {
    @Test
    public void aStructureIsMeasuredAheadOnceForEachObjectItMayPlace() {
        IrisData data = mock(IrisData.class);
        when(data.load(eq(IrisObject.class), anyString(), eq(false))).thenAnswer(invocation -> object(invocation.getArgument(1).equals("hall") ? 9 : 3));
        IrisStructure structure = new IrisStructure().setLayout(new IrisStructureLayout().setSite(new IrisSiteLayout()
                .setCenter(pieces("hall")).setObjects(pieces("tent", "well", "tent", "missing"))));
        PackPieceCatalog catalog = new PackPieceCatalog(data);
        assertEquals(3, catalog.size("well").width());

        List<Runnable> ahead = catalog.unmeasured(structure);
        ahead.forEach(Runnable::run);

        assertEquals(3, ahead.size());
        assertEquals(new PieceSize(9, 9, 9, 0), catalog.size("hall"));
        assertEquals(List.of(), catalog.unmeasured(structure));
        verify(data, times(1)).load(IrisObject.class, "hall", false);
        verify(data, times(1)).load(IrisObject.class, "tent", false);
    }

    private static KList<IrisLayoutPiece> pieces(String... keys) {
        return new KList<>(List.of(new IrisLayoutPiece().setPlace(new KList<>(List.of(keys)))));
    }

    private static IrisObject object(int size) {
        IrisObject object = new IrisObject(size, size, size);
        object.getBlocks().put(new IrisBlockVector(0, 0, 0), PlainBlocks.of("minecraft:stone"));
        return object;
    }
}
