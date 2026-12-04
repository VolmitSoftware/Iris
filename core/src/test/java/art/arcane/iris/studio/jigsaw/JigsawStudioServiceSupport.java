package art.arcane.iris.studio.jigsaw;

import art.arcane.iris.pack.value.IrisDirection;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.JigsawJoint;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.junit.ClassRule;

import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public abstract class JigsawStudioServiceSupport {
    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    static IrisJigsawConnector connector() {
        return new IrisJigsawConnector()
                .setPosition(new IrisPosition(0, 0, 0))
                .setDirection(IrisDirection.NORTH_NEGATIVE_Z)
                .setTop(IrisDirection.UP_POSITIVE_Y)
                .setPool("fort/start")
                .setName("iris:door")
                .setTargetName("iris:door")
                .setJoint(JigsawJoint.ALIGNED)
                .setFinalState("minecraft:air");
    }

    static IrisJigsawConnector connectorAt(int x, int y, int z) {
        return connector().setPosition(new IrisPosition(x, y, z));
    }

    static JigsawStudioVariant planarVariant(boolean rotatable, boolean owned) {
        return planarVariant(
                "test/end",
                JigsawPlanarTopology.NORTH_END,
                rotatable,
                owned);
    }

    static JigsawStudioVariant planarVariant(
            String pieceKey,
            JigsawPlanarTopology topology,
            boolean rotatable,
            boolean owned
    ) {
        return new JigsawStudioVariant(
                pieceKey,
                pieceKey,
                "",
                Optional.of(new JigsawStudioCellDimensions(16, 16, 16)),
                JigsawStudioMode.PLANAR_JIGSAW,
                Optional.of(topology),
                rotatable,
                owned,
                List.of(),
                new JigsawStudioPieceRules(0, 30, 0, 0, false),
                List.of());
    }

    static BlockData blockData(Material material, String state) {
        BlockData blockData = mock(BlockData.class);
        when(blockData.getMaterial()).thenReturn(material);
        when(blockData.getAsString()).thenReturn(state);
        return blockData;
    }
}
