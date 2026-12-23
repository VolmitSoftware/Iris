package art.arcane.iris.generation.mantle;

import art.arcane.iris.structure.object.IObjectPlacer;
import org.junit.Test;

import java.util.function.IntPredicate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.atLeastOnce;

public class CaveRoomTest {
    private static final int X = 31;
    private static final int Z = -16;

    @Test
    public void everyAnchorInAnOpeningMeasuresTheSameRoom() {
        IObjectPlacer placer = column(y -> y >= 20 && y <= 27);
        for (int anchorY = 20; anchorY <= 27; anchorY++) {
            CaveRoom room = CaveRoom.measure(placer, X, anchorY, Z);
            assertEquals(new CaveRoom(20, 27), room);
            assertEquals(8, room.height());
        }
    }

    @Test
    public void ledgesSplitAColumnIntoSeparateRooms() {
        IObjectPlacer placer = column(y -> y >= 20 && y <= 40 && y != 30);
        assertEquals(new CaveRoom(20, 29), CaveRoom.measure(placer, X, 25, Z));
        assertEquals(new CaveRoom(31, 40), CaveRoom.measure(placer, X, 31, Z));
    }

    @Test
    public void rockIsNoRoom() {
        assertNull(CaveRoom.measure(column(y -> y == 21), X, 20, Z));
    }

    @Test
    public void aSingleOpenCellIsOneBlockHigh() {
        assertEquals(1, CaveRoom.measure(column(y -> y == 21), X, 21, Z).height());
    }

    @Test
    public void measuringStopsAtTheReachInBothDirections() {
        CaveRoom room = CaveRoom.measure(column(y -> true), X, 1000, Z);
        assertEquals(1000 - CaveRoom.REACH, room.floorY());
        assertEquals(1000 + CaveRoom.REACH, room.ceilingY());
    }

    @Test
    public void onlyTheAnchorColumnIsRead() {
        IObjectPlacer placer = column(y -> y >= 20 && y <= 22);
        CaveRoom.measure(placer, X, 21, Z);
        verify(placer, atLeastOnce()).isCarved(eq(X), anyInt(), eq(Z));
        verifyNoMoreInteractions(placer);
    }

    private static IObjectPlacer column(IntPredicate open) {
        IObjectPlacer placer = mock(IObjectPlacer.class);
        when(placer.isCarved(eq(X), anyInt(), eq(Z))).thenAnswer(call -> open.test(call.getArgument(1)));
        return placer;
    }
}
