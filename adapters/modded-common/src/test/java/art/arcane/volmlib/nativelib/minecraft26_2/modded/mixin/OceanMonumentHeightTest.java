package art.arcane.volmlib.nativelib.minecraft26_2.modded.mixin;

import art.arcane.volmlib.nativelib.minecraft26_2.terrain.NativeStructureVerticalPlacer;
import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentPieces;
import org.junit.BeforeClass;
import org.junit.Test;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class OceanMonumentHeightTest {
    @BeforeClass
    public static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    public void aSavedMonumentReturnsToItsHeightWithAllRooms() throws ReflectiveOperationException {
        OceanMonumentPieces.MonumentBuilding saved = building();
        NativeStructureVerticalPlacer.moveStructurePiece(saved, -12);
        OceanMonumentPieces.MonumentBuilding made = building();
        Method handler = OceanMonumentHeightMixin.class.getDeclaredMethod("volmlib$keepHeight", ChunkPos.class, long.class,
                PiecesContainer.class, CallbackInfoReturnable.class);
        handler.setAccessible(true);

        handler.invoke(null, new ChunkPos(0, 0), 1L, new PiecesContainer(List.of(saved)),
                new CallbackInfoReturnable<>("regeneratePiecesAfterLoad", false, new PiecesContainer(List.of(made))));

        assertEquals(27, made.getBoundingBox().minY());
        assertEquals(lowest(saved), lowest(made));
    }

    private static OceanMonumentPieces.MonumentBuilding building() {
        return new OceanMonumentPieces.MonumentBuilding(RandomSource.create(1L), 0, 0, Direction.NORTH);
    }

    private static List<Integer> lowest(OceanMonumentPieces.MonumentBuilding building) {
        return NativeStructureVerticalPlacer.monumentChildPieces(building).stream().map(StructurePiece::getBoundingBox).map(box -> box.minY()).toList();
    }
}
