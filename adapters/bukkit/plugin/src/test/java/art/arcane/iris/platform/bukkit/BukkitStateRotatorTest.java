package art.arcane.iris.platform.bukkit;

import art.arcane.iris.structure.object.IrisAxisRotationClamp;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.testsupport.BukkitTestServer;
import org.bukkit.Axis;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.MultipleFacing;
import org.bukkit.block.data.Orientable;
import org.bukkit.block.data.Rotatable;
import org.bukkit.block.data.type.RedstoneWire;
import org.bukkit.block.data.type.Wall;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.withSettings;

public class BukkitStateRotatorTest {
    private static final BukkitStateRotator ROTATOR = new BukkitStateRotator();
    private static final Set<BlockFace> HORIZONTAL = Set.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST);

    @BeforeClass
    public static void installServer() {
        BukkitTestServer.install();
    }

    @Test
    public void aQuarterTurnTurnsAnAllowedFacing() {
        Directional data = blockData(Directional.class);
        doReturn(BlockFace.NORTH).when(data).getFacing();
        doReturn(HORIZONTAL).when(data).getFaces();

        BlockData rotated = ROTATOR.rotate(quarterTurn(), (BlockData) data, 0, 90, 0);

        assertSame(data, rotated);
        verify(data).setFacing(BlockFace.WEST);
    }

    @Test
    public void aFacingTurnedOutOfItsAllowedFacesRemovesANonSolidBlock() {
        Directional data = blockData(Directional.class);
        doReturn(BlockFace.NORTH).when(data).getFacing();
        doReturn(Set.of(BlockFace.NORTH)).when(data).getFaces();
        Material material = mock(Material.class);
        doReturn(false).when(material).isSolid();
        doReturn(material).when(data).getMaterial();

        assertNull(ROTATOR.rotate(quarterTurn(), (BlockData) data, 0, 90, 0));
        verify(data, never()).setFacing(BlockFace.WEST);
    }

    @Test
    public void aQuarterTurnTurnsASixteenPointRotation() {
        Rotatable data = blockData(Rotatable.class);
        doReturn(BlockFace.NORTH).when(data).getRotation();

        ROTATOR.rotate(quarterTurn(), (BlockData) data, 0, 90, 0);

        verify(data).setRotation(BlockFace.WEST);
    }

    @Test
    public void aQuarterTurnSwapsTheHorizontalAxis() {
        Orientable data = blockData(Orientable.class);
        doReturn(Axis.X).when(data).getAxis();
        doReturn(Set.of(Axis.X, Axis.Y, Axis.Z)).when(data).getAxes();

        ROTATOR.rotate(quarterTurn(), (BlockData) data, 0, 90, 0);

        verify(data).setAxis(Axis.Z);
    }

    @Test
    public void aQuarterTurnMovesEveryConnectedFace() {
        MultipleFacing data = blockData(MultipleFacing.class);
        doReturn(Set.of(BlockFace.NORTH)).when(data).getFaces();
        doReturn(HORIZONTAL).when(data).getAllowedFaces();

        ROTATOR.rotate(quarterTurn(), (BlockData) data, 0, 90, 0);

        verify(data).setFace(BlockFace.NORTH, false);
        verify(data).setFace(BlockFace.WEST, true);
    }

    @Test
    public void aQuarterTurnMovesWallHeights() {
        Wall data = blockData(Wall.class);
        doReturn(Wall.Height.LOW).when(data).getHeight(BlockFace.NORTH);
        doReturn(Wall.Height.NONE).when(data).getHeight(BlockFace.SOUTH);
        doReturn(Wall.Height.TALL).when(data).getHeight(BlockFace.EAST);
        doReturn(Wall.Height.NONE).when(data).getHeight(BlockFace.WEST);

        ROTATOR.rotate(quarterTurn(), (BlockData) data, 0, 90, 0);

        verify(data).setHeight(BlockFace.WEST, Wall.Height.LOW);
        verify(data).setHeight(BlockFace.NORTH, Wall.Height.TALL);
        verify(data).setHeight(BlockFace.SOUTH, Wall.Height.NONE);
        verify(data).setHeight(BlockFace.EAST, Wall.Height.NONE);
    }

    @Test
    public void aQuarterTurnMovesRedstoneConnections() {
        RedstoneWire data = blockData(RedstoneWire.class);
        doReturn(HORIZONTAL).when(data).getAllowedFaces();
        doReturn(RedstoneWire.Connection.SIDE).when(data).getFace(BlockFace.NORTH);
        doReturn(RedstoneWire.Connection.NONE).when(data).getFace(BlockFace.EAST);
        doReturn(RedstoneWire.Connection.UP).when(data).getFace(BlockFace.SOUTH);
        doReturn(RedstoneWire.Connection.NONE).when(data).getFace(BlockFace.WEST);

        ROTATOR.rotate(quarterTurn(), (BlockData) data, 0, 90, 0);

        verify(data).setFace(BlockFace.WEST, RedstoneWire.Connection.SIDE);
        verify(data).setFace(BlockFace.EAST, RedstoneWire.Connection.UP);
        verify(data).setFace(BlockFace.NORTH, RedstoneWire.Connection.NONE);
        verify(data).setFace(BlockFace.SOUTH, RedstoneWire.Connection.NONE);
    }

    @Test
    public void aRotationThatCannotTurnLeavesTheBlockUntouched() {
        Directional data = blockData(Directional.class);
        IrisObjectRotation still = new IrisObjectRotation();
        still.setYAxis(new IrisAxisRotationClamp());

        assertSame(data, ROTATOR.rotate(still, (BlockData) data, 0, 90, 0));
        verifyNoInteractions(data);
    }

    @Test
    public void spinsAreQuantizedUpToTheNextQuarterTurn() {
        Directional data = blockData(Directional.class);
        doReturn(BlockFace.NORTH).when(data).getFacing();
        doReturn(HORIZONTAL).when(data).getFaces();

        ROTATOR.rotate(quarterTurn(), (BlockData) data, 0, 30, 0);

        verify(data).setFacing(BlockFace.WEST);
        assertEquals(BlockFace.NORTH, data.getFacing());
    }

    private static IrisObjectRotation quarterTurn() {
        return IrisObjectRotation.of(0, 90, 0);
    }

    private static <T> T blockData(Class<T> type) {
        return type.cast(mock(BlockData.class, withSettings().extraInterfaces(type)));
    }
}
