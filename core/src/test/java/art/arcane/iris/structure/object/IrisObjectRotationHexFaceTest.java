package art.arcane.iris.structure.object;

import art.arcane.iris.generation.geometry.IrisBlockVector;
import org.bukkit.block.BlockFace;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;

public class IrisObjectRotationHexFaceTest {
    private static final Map<String, BlockFace> HEX_FACES = Map.ofEntries(
            Map.entry("0,-1", BlockFace.NORTH),
            Map.entry("1,-2", BlockFace.NORTH_NORTH_EAST),
            Map.entry("1,-1", BlockFace.NORTH_EAST),
            Map.entry("2,-1", BlockFace.EAST_NORTH_EAST),
            Map.entry("1,0", BlockFace.EAST),
            Map.entry("2,1", BlockFace.EAST_SOUTH_EAST),
            Map.entry("1,1", BlockFace.SOUTH_EAST),
            Map.entry("1,2", BlockFace.SOUTH_SOUTH_EAST),
            Map.entry("0,1", BlockFace.SOUTH),
            Map.entry("-1,2", BlockFace.SOUTH_SOUTH_WEST),
            Map.entry("-1,1", BlockFace.SOUTH_WEST),
            Map.entry("-2,1", BlockFace.WEST_SOUTH_WEST),
            Map.entry("-1,0", BlockFace.WEST),
            Map.entry("-2,-1", BlockFace.WEST_NORTH_WEST),
            Map.entry("-1,-1", BlockFace.NORTH_WEST),
            Map.entry("-1,-2", BlockFace.NORTH_NORTH_WEST));

    @Test
    public void horizontalOffsetsMapToTheirSixteenPointFaceRegardlessOfHeight() {
        IrisObjectRotation rotation = new IrisObjectRotation();
        for (int x = -4; x <= 4; x++) {
            for (int y = -2; y <= 2; y++) {
                for (int z = -4; z <= 4; z++) {
                    BlockFace hex = HEX_FACES.get(x + "," + z);
                    BlockFace expected = hex != null ? hex : y > 0 ? BlockFace.UP : y < 0 ? BlockFace.DOWN : BlockFace.SOUTH;
                    assertEquals(x + "," + y + "," + z, expected, rotation.getHexFace(new IrisBlockVector(x, y, z)));
                }
            }
        }
    }

    @Test
    public void extremeOffsetsFallBackToTheVerticalFace() {
        IrisObjectRotation rotation = new IrisObjectRotation();

        assertEquals(BlockFace.UP, rotation.getHexFace(new IrisBlockVector(Integer.MIN_VALUE, 1, Integer.MAX_VALUE)));
        assertEquals(BlockFace.SOUTH, rotation.getHexFace(new IrisBlockVector(Integer.MAX_VALUE, 0, Integer.MIN_VALUE)));
    }
}
