package art.arcane.iris.platform.bukkit;

import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.testsupport.BukkitTestServer;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.bukkit.Axis;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.MultipleFacing;
import org.bukkit.block.data.Orientable;
import org.bukkit.block.data.Rail;
import org.bukkit.block.data.type.Fence;
import org.bukkit.block.data.type.GlowLichen;
import org.bukkit.block.data.type.RedstoneWire;
import org.bukkit.block.data.type.Sign;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.block.data.type.Wall;
import org.bukkit.block.data.type.WallSign;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.mockito.Mockito;
import org.mockito.invocation.Invocation;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

public class BukkitBlockRotationTest {
    private static final List<BlockFace> HORIZONTAL = List.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST);
    private static final List<BlockFace> ALL_FACES = List.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST, BlockFace.UP, BlockFace.DOWN);
    private static final AtomicInteger KEYS = new AtomicInteger();
    private static IrisObjectRotation.StateRotator previousRotator;

    @BeforeClass
    public static void installServer() {
        BukkitTestServer.install();
        previousRotator = IrisObjectRotation.bindPlatformRotator(new BukkitStateRotator());
    }

    @AfterClass
    public static void restoreRotator() {
        IrisObjectRotation.restorePlatformRotator(previousRotator);
    }

    @Test
    public void stairsTurnTheirFacingAroundTheVerticalAxis() {
        assertEquals("same setFacing(WEST)", rotate(stairs(BlockFace.NORTH), 0, 90, 0));
        assertEquals("same setFacing(SOUTH)", rotate(stairs(BlockFace.NORTH), 0, 180, 0));
        assertEquals("same setFacing(NORTH)", rotate(stairs(BlockFace.EAST), 0, 90, 0));
    }

    @Test
    public void solidStairsTippedOntoAnUnsupportedFacingStayAsTheyAre() {
        assertEquals("same", rotate(stairs(BlockFace.NORTH), 90, 0, 0));
    }

    @Test
    public void aNonSolidFacingBlockTippedOntoAnUnsupportedFacingIsRemoved() {
        Directional torch = blockData(Directional.class);
        doReturn(BlockFace.NORTH).when(torch).getFacing();
        doReturn(new LinkedHashSet<>(HORIZONTAL)).when(torch).getFaces();
        doReturn(material(false)).when(torch).getMaterial();

        assertEquals("removed", rotate(torch, 90, 0, 0));
    }

    @Test
    public void logsTurnTheirAxis() {
        assertEquals("same setAxis(Z)", rotate(log(Axis.Y), 90, 0, 0));
        assertEquals("same setAxis(Z)", rotate(log(Axis.X), 0, 90, 0));
        assertEquals("same setAxis(X)", rotate(log(Axis.Z), 0, 90, 0));
        assertEquals("same", rotate(log(Axis.Y), 0, 90, 0));
    }

    @Test
    public void wallsMoveTheirSideHeights() {
        Wall wall = blockData(Wall.class);
        doReturn(Wall.Height.LOW).when(wall).getHeight(BlockFace.NORTH);
        doReturn(Wall.Height.TALL).when(wall).getHeight(BlockFace.EAST);
        doReturn(Wall.Height.NONE).when(wall).getHeight(BlockFace.SOUTH);
        doReturn(Wall.Height.NONE).when(wall).getHeight(BlockFace.WEST);

        assertEquals("same setHeight(NORTH,TALL) setHeight(SOUTH,NONE) setHeight(EAST,NONE) setHeight(WEST,LOW)", rotate(wall, 0, 90, 0));
    }

    @Test
    public void standingSignsTurnTheirSixteenPointRotation() {
        assertEquals("same setRotation(WEST_NORTH_WEST)", rotate(sign(BlockFace.NORTH_NORTH_EAST), 0, 90, 0));
        assertEquals("same setRotation(NORTH)", rotate(sign(BlockFace.SOUTH), 0, 180, 0));
        assertEquals("same setRotation(WEST_NORTH_WEST)", rotate(sign(BlockFace.SOUTH_SOUTH_WEST), 0, 270, 0));
    }

    @Test
    public void wallSignsTurnTheirFacing() {
        WallSign sign = blockData(WallSign.class);
        doReturn(BlockFace.EAST).when(sign).getFacing();
        doReturn(new LinkedHashSet<>(HORIZONTAL)).when(sign).getFaces();

        assertEquals("same setFacing(NORTH)", rotate(sign, 0, 90, 0));
    }

    @Test
    public void railsKeepTheirShape() {
        Rail rail = blockData(Rail.class);
        doReturn(Rail.Shape.NORTH_SOUTH).when(rail).getShape();

        assertEquals("same", rotate(rail, 0, 90, 0));
    }

    @Test
    public void fencesMoveEveryConnectedSide() {
        Fence fence = blockData(Fence.class);
        doReturn(new LinkedHashSet<>(List.of(BlockFace.NORTH, BlockFace.EAST))).when(fence).getFaces();
        doReturn(new LinkedHashSet<>(HORIZONTAL)).when(fence).getAllowedFaces();

        assertEquals("same setFace(NORTH,false) setFace(EAST,false) setFace(WEST,true) setFace(NORTH,true)", rotate(fence, 0, 90, 0));
    }

    @Test
    public void multiFaceBlocksTipTheirFacesAndDropFacesThatLeaveTheAllowedSet() {
        GlowLichen lichen = blockData(GlowLichen.class);
        doReturn(new LinkedHashSet<>(List.of(BlockFace.UP, BlockFace.NORTH))).when(lichen).getFaces();
        doReturn(new LinkedHashSet<>(ALL_FACES)).when(lichen).getAllowedFaces();
        assertEquals("same setFace(UP,false) setFace(NORTH,false) setFace(SOUTH,true) setFace(UP,true)", rotate(lichen, 90, 0, 0));

        MultipleFacing pane = blockData(MultipleFacing.class);
        doReturn(new LinkedHashSet<>(List.of(BlockFace.NORTH, BlockFace.SOUTH))).when(pane).getFaces();
        doReturn(new LinkedHashSet<>(HORIZONTAL)).when(pane).getAllowedFaces();
        assertEquals("same setFace(NORTH,false) setFace(SOUTH,false)", rotate(pane, 90, 0, 0));
    }

    @Test
    public void redstoneWireMovesItsConnections() {
        RedstoneWire wire = blockData(RedstoneWire.class);
        doReturn(new LinkedHashSet<>(HORIZONTAL)).when(wire).getAllowedFaces();
        doReturn(RedstoneWire.Connection.SIDE).when(wire).getFace(BlockFace.NORTH);
        doReturn(RedstoneWire.Connection.NONE).when(wire).getFace(BlockFace.EAST);
        doReturn(RedstoneWire.Connection.UP).when(wire).getFace(BlockFace.SOUTH);
        doReturn(RedstoneWire.Connection.NONE).when(wire).getFace(BlockFace.WEST);

        assertEquals("same setFace(NORTH,NONE) setFace(EAST,UP) setFace(SOUTH,NONE) setFace(WEST,SIDE)", rotate(wire, 0, 90, 0));
    }

    @Test
    public void aDisabledRotationLeavesTheStateUntouched() {
        IrisObjectRotation still = new IrisObjectRotation();
        still.setEnabled(false);
        Stairs stairs = stairs(BlockFace.NORTH);
        NativeBlockState state = BukkitBlockState.of((BlockData) stairs);
        Mockito.clearInvocations(stairs);

        assertEquals(state, still.rotate(state, 0, 90, 0));
        assertEquals("", setterCalls(stairs));
    }

    private static String rotate(Object data, int x, int y, int z) {
        NativeBlockState state = BukkitBlockState.of((BlockData) data);
        Mockito.clearInvocations(data);
        NativeBlockState rotated = IrisObjectRotation.of(x, y, z).rotate(state, 0, 0, 0);
        String outcome = rotated == null ? "removed" : rotated == state ? "same" : "other";
        String calls = setterCalls(data);
        return calls.isEmpty() ? outcome : outcome + " " + calls;
    }

    private static String setterCalls(Object data) {
        return Mockito.mockingDetails(data).getInvocations().stream()
                .filter((Invocation invocation) -> invocation.getMethod().getName().startsWith("set"))
                .map(BukkitBlockRotationTest::describe)
                .collect(Collectors.joining(" "));
    }

    private static String describe(Invocation invocation) {
        String arguments = Arrays.stream(invocation.getArguments()).map(String::valueOf).collect(Collectors.joining(","));
        return invocation.getMethod().getName() + "(" + arguments + ")";
    }

    private static Stairs stairs(BlockFace facing) {
        Stairs stairs = blockData(Stairs.class);
        doReturn(facing).when(stairs).getFacing();
        doReturn(new LinkedHashSet<>(HORIZONTAL)).when(stairs).getFaces();
        doReturn(material(true)).when(stairs).getMaterial();
        return stairs;
    }

    private static Orientable log(Axis axis) {
        Orientable log = blockData(Orientable.class);
        doReturn(axis).when(log).getAxis();
        doReturn(Set.of(Axis.X, Axis.Y, Axis.Z)).when(log).getAxes();
        return log;
    }

    private static Sign sign(BlockFace rotation) {
        Sign sign = blockData(Sign.class);
        doReturn(rotation).when(sign).getRotation();
        return sign;
    }

    private static Material material(boolean solid) {
        Material material = mock(Material.class);
        doReturn(solid).when(material).isSolid();
        return material;
    }

    private static <T> T blockData(Class<T> type) {
        BlockData data = mock(BlockData.class, withSettings().extraInterfaces(type));
        String key = "iristest:rotation_" + KEYS.incrementAndGet();
        doReturn(key).when(data).getAsString();
        doReturn(key).when(data).getAsString(Mockito.anyBoolean());
        doReturn(data).when(data).clone();
        return type.cast(data);
    }
}
