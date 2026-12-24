package art.arcane.iris.world.storage.matter;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.decoration.tree.TreeBlockMaterial;
import art.arcane.iris.generation.procedural.GameLikeBlocks;
import art.arcane.iris.integration.Identifier;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.volmlib.util.matter.IrisMatter;
import art.arcane.volmlib.util.matter.Matter;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class CoveredObjectsMatterTest {
    @Before
    public void setUp() {
        new GameLikeBlocks().bind();
        IrisMatterSupport.ensureRegistered();
    }

    @After
    public void tearDown() {
        IrisPlatforms.unbind();
    }

    @Test
    public void coveredBlocksSurviveSavingInOrder() throws IOException {
        CoveredObjects covered = new CoveredObjects(List.of(
                new CoveredObjects.Block("trees/oak@5", B.getState("minecraft:oak_leaves"), null, new TreeBlockMaterial("minecraft:oak_leaves"), null),
                new CoveredObjects.Block("trees/palm@6", B.getState("minecraft:note_block"), Identifier.fromString("pack:coconut"), null, null)));
        Matter matter = new IrisMatter(16, 16, 16);
        matter.<CoveredObjects>slice(CoveredObjects.class).set(2, 3, 4, covered);

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        matter.write(bytes);
        Matter restored = Matter.read(new ByteArrayInputStream(bytes.toByteArray()));

        assertEquals(covered, restored.<CoveredObjects>getSlice(CoveredObjects.class).get(2, 3, 4));
    }
}
