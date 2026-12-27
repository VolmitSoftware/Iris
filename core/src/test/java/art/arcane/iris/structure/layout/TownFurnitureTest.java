package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.GameLikeBlocks;
import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.generation.procedural.part.ProceduralObject;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ObjectResourceLoader;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.volmlib.util.collection.KList;
import com.google.gson.Gson;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** A flat stone beside the road, level with the ground, written both ways a pack can write it. */
public class TownFurnitureTest {
    private static final String STONE = "{\"variants\":1,\"materials\":[{\"role\":\"stone\",\"block\":\"minecraft:stone\"}],"
            + "\"parts\":[{%s\"blocks\":[{\"fixture\":{\"block\":\"minecraft:stone\",\"marker\":\"village/golem\",\"when\":{\"decay\":{\"to\":0.2}}}}]}]}";

    private IrisData data;

    @Before
    @SuppressWarnings("unchecked")
    public void bindPack() {
        new GameLikeBlocks().bind();
        data = MockPackData.create();
        when(data.getGson()).thenReturn(new Gson());
        ResourceLoader<ProceduralObject> recipes = mock(ResourceLoader.class);
        when(recipes.load(eq("sunk"), eq(false))).thenReturn(recipe(""));
        when(recipes.load(eq("buried"), eq(false))).thenReturn(recipe("\"offset\":{\"y\":-1},"));
        when(data.getProceduralObjectLoader()).thenReturn(recipes);
        ObjectResourceLoader objects = mock(ObjectResourceLoader.class);
        when(data.getObjectLoader()).thenReturn(objects);
        ProceduralObjectCatalog catalog = new ProceduralObjectCatalog(data);
        when(objects.procedural()).thenReturn(catalog);
        IrisObject cottage = new IrisObject(9, 7, 9);
        cottage.getBlocks().put(new IrisBlockVector(0, -3, 0), IrisPlatforms.get().registries().block("minecraft:stone"));
        when(data.load(eq(IrisObject.class), anyString(), eq(false))).thenReturn(cottage);
    }

    @After
    public void unbindBlocks() {
        IrisPlatforms.unbind();
    }

    @Test
    public void aStoneUnderTheGroundStandsLikeOneThatIsSunk() {
        for (long seed = 1; seed <= 6; seed++) {
            List<String> sunk = stones(new IrisLayoutPiece().setPlace(new KList<>("procedural/sunk")).setSink(1), seed);
            assertEquals("seed " + seed, 1, sunk.size());
            assertEquals("seed " + seed, sunk, stones(new IrisLayoutPiece().setPlace(new KList<>("procedural/buried")), seed));
        }
    }

    /** Where the stones of a village on flat land end up, with their height above the ground. */
    private List<String> stones(IrisLayoutPiece stone, long seed) {
        SampleLand land = SampleLand.flat();
        IrisTownLayout town = new IrisTownLayout().setCount(ProceduralValue.constant(5)).setRoads(ProceduralValue.constant(2)).setSquare(ProceduralValue.constant(9))
                .setBuildings(new KList<>(new IrisLayoutPiece().setPlace(new KList<>("cottage"))))
                .setFurniture(new KList<>(stone.setMin(1).setMax(1).setZone(new KList<>(0D, 0.4D))));
        LayoutPlan plan = new TownPlanner(town, new LayoutContext(data, 100, 71, -60, 104, seed, false, ProceduralInputs.NONE, land, new PackPieceCatalog(data))).plan();
        assertNotNull("seed " + seed, plan);
        List<String> stones = new ArrayList<>();
        for (PlacedStructurePiece piece : PieceBaker.bake(new SiteObjects(data), "village", plan).pieces()) {
            if (piece.getObject().getLoadKey() != null && piece.getObject().getLoadKey().startsWith("procedural/")) {
                piece.getObject().getBlocks().forEach((at, block) -> stones.add((piece.getX() + at.getBlockX()) + "," + (piece.getY() + at.getBlockY() - 70) + "," + (piece.getZ() + at.getBlockZ())));
            }
        }
        return stones;
    }

    private static ProceduralObject recipe(String offset) {
        return new Gson().fromJson(STONE.formatted(offset), ProceduralObject.class);
    }
}
