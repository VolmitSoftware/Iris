package art.arcane.iris.studio.map;

import art.arcane.iris.structure.graph.StructureGraphResolver;
import art.arcane.iris.structure.jigsaw.*;
import art.arcane.iris.structure.object.IrisObject;
import org.junit.Test;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class JigsawInspectorTest {
    @Test public void showsRotatedFitMissingPiecesAndFallbackLoops() {
        var resolver = mock(StructureGraphResolver.class);
        var source = new IrisJigsawPiece().setObject("room");
        source.getConnectors().add(new IrisJigsawConnector().setPool("roads").setTargetName("gate"));
        var target = new IrisJigsawPiece().setObject("road");
        target.getConnectors().add(new IrisJigsawConnector().setName("gate"));
        var pool = new IrisJigsawPool().setFallback("roads");
        pool.getPieces().add(new IrisJigsawPieceEntry("path", 2));
        pool.getPieces().add(new IrisJigsawPieceEntry("missing", 1));
        when(resolver.loadPool("roads")).thenReturn(pool);
        when(resolver.loadObject(anyString())).thenReturn(new IrisObject(5, 5, 5));
        when(resolver.loadPiece("house")).thenReturn(source);
        when(resolver.loadPiece("path")).thenReturn(target);
        var result = JigsawInspector.inspect(resolver, "house", 0);
        assertTrue(result.entries().getFirst().detail().contains("180°"));
        assertTrue(result.entries().getLast().detail().contains("Missing piece"));
        assertTrue(result.status().contains("loop"));
        target.setRotatable(false);
        assertTrue(JigsawInspector.inspect(resolver, "house", 0).entries().getFirst().detail().contains("No matching"));
        source.getConnectors().getFirst().setPool("absent");
        assertTrue(JigsawInspector.inspect(resolver, "house", 0).status().contains("Missing"));
    }
}
