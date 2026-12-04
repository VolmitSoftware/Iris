package art.arcane.iris.structure.placement;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.value.IrisDirection;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.graph.StructureAssemblyResult;
import art.arcane.iris.structure.graph.StructureAssemblyStatus;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.jigsaw.IrisJigsawPieceEntry;
import art.arcane.iris.structure.jigsaw.IrisJigsawPool;
import art.arcane.iris.structure.jigsaw.JigsawJoint;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.volmlib.util.math.RNG;
import org.junit.ClassRule;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public abstract class StructureAssemblerSupport {
    @ClassRule
    public static final PlatformBinding PLATFORM = PlatformBinding.mockPlatform();

    static IrisJigsawConnector connector(IrisDirection direction, String pool, String name, String targetName) {
        return new IrisJigsawConnector()
                .setPosition(new IrisPosition())
                .setDirection(direction)
                .setPool(pool == null || pool.isBlank() ? "terminal" : pool)
                .setName(name)
                .setTargetName(targetName)
                .setJoint(JigsawJoint.ROLLABLE);
    }

    static IrisJigsawPiece piece(String object, boolean rotatable, IrisJigsawConnector... connectors) {
        IrisJigsawPiece piece = new IrisJigsawPiece().setObject(object).setRotatable(rotatable);
        piece.getConnectors().add(connectors);
        return piece;
    }

    static IrisJigsawPool pool(String fallback, String... pieces) {
        IrisJigsawPool pool = new IrisJigsawPool().setFallback(fallback);
        for (String piece : pieces) {
            pool.getPieces().add(new IrisJigsawPieceEntry().setPiece(piece).setWeight(1));
        }
        return pool;
    }

    static IrisStructure structure(String startPool, int maxDepth) {
        return new IrisStructure().setStartPool(startPool).setMaxDepth(maxDepth).setMaxSizeChunks(8);
    }

    static RNG rotationIndex(int index) {
        return new RNG(67L + index) {
            @Override
            public int i(int upperBound) {
                return upperBound == 4 ? index : 0;
            }
        };
    }

    static RNG firstChoiceRng() {
        return new RNG(79L) {
            @Override
            public long nextLong(long bound) {
                return 0L;
            }

            @Override
            public int i(int upperBound) {
                return 0;
            }
        };
    }

    static List<PlacedStructurePiece> completedPieces(StructureAssembler assembler, RNG rng) {
        StructureAssemblyResult result = assembler.assemble(rng);
        assertEquals(result.detail(), StructureAssemblyStatus.COMPLETE, result.status());
        return result.pieces();
    }

    static PlacedStructurePiece requirePlacedPiece(List<PlacedStructurePiece> placed,
                                                           IrisJigsawPiece piece) {
        for (PlacedStructurePiece placedPiece : placed) {
            if (placedPiece.getPiece() == piece) {
                return placedPiece;
            }
        }
        throw new AssertionError("Expected jigsaw piece was not placed");
    }

    static void assertBounds(PlacedStructurePiece piece, int minX, int minY, int minZ,
                                     int maxX, int maxY, int maxZ) {
        assertEquals(minX, piece.getMinX());
        assertEquals(minY, piece.getMinY());
        assertEquals(minZ, piece.getMinZ());
        assertEquals(maxX, piece.getMaxX());
        assertEquals(maxY, piece.getMaxY());
        assertEquals(maxZ, piece.getMaxZ());
    }

    static final class Fixture {
        final IrisData data = mock(IrisData.class);

        Fixture() {
            when(data.load(IrisJigsawPool.class, "terminal", false)).thenReturn(new IrisJigsawPool());
        }

        void pool(String key, IrisJigsawPool pool) {
            when(data.load(IrisJigsawPool.class, key, false)).thenReturn(pool);
        }

        void piece(String key, IrisJigsawPiece piece) {
            when(data.load(IrisJigsawPiece.class, key, false)).thenReturn(piece);
        }

        void object(String key, IrisObject object) {
            when(data.load(IrisObject.class, key, false)).thenReturn(object);
        }

        StructureAssembler assembler(IrisStructure structure, int x, int y, int z) {
            return StructureAssembler.forData(data, structure, new IrisPosition(x, y, z));
        }
    }
}
