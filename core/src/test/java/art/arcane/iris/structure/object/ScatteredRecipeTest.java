package art.arcane.iris.structure.object;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.mantle.CaveRoom;
import art.arcane.iris.generation.procedural.PooledVariant;
import art.arcane.iris.generation.procedural.VariantSize;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.testsupport.CompatTestPlatform;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class ScatteredRecipeTest {
    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    private static final String PILLAR = "procedural/pillar";
    private static final String BOULDER = "procedural/boulder";
    private static final String TOWER = "procedural/tower";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private IrisSettings previousSettings;
    private CompatTestPlatform platform;
    private IrisData data;

    @Before
    public void openPack() throws Exception {
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
        platform = CompatTestPlatform.bind(folder.newFolder("data"), List.of("minecraft:air", "minecraft:stone"));
        File pack = folder.newFolder("pack");
        CompatTestPlatform.write(pack, "procedural/pillar.json", """
                {"variants":4,"seed":3,"params":[{"name":"room","value":6}],"materials":[{"role":"rock","block":"minecraft:stone"}],
                 "parts":[{"stem":{"length":{"param":"room"},"radius":[0.5,2]}}]}""");
        CompatTestPlatform.write(pack, "procedural/boulder.json", """
                {"variants":5,"seed":4,"materials":[{"role":"rock","block":"minecraft:stone"}],"parts":[{"blob":{"radius":[1,4]}}]}""");
        CompatTestPlatform.write(pack, "procedural/tower.json", """
                {"variants":2,"seed":5,"params":[{"name":"room","value":6}],"materials":[{"role":"rock","block":"minecraft:stone"}],
                 "parts":[{"stem":{"length":4,"radius":{"param":"room"}}}]}""");
        data = IrisData.openRuntime(pack);
    }

    @After
    public void closePack() {
        data.close();
        platform.unbind();
        IrisSettings.settings = previousSettings;
    }

    @Test
    public void aRecipeWithARoomParamFillsTheCaveItStandsIn() {
        IrisObjectPlacement placement = placing(PILLAR);
        Set<String> picked = new HashSet<>();
        RNG rng = new RNG(17);
        for (int height : List.of(5, 9, 14, 30, 60)) {
            for (int spot = 0; spot < 20; spot++) {
                IrisObject object = placement.getObject(() -> data, rng, new CaveRoom(20, 19 + height));
                assertEquals("room of " + height, height, object.getH());
                picked.add(object.getLoadKey());
            }
        }
        assertEquals(4, picked.size());
        assertEquals("on the surface it has its own size", 6, placement.getObject(() -> data, new RNG(1), null).getH());
    }

    @Test
    public void aPinnedVariantFillsTheCaveToo() {
        IrisObject object = placing(PILLAR + "#2").getObject(() -> data, new RNG(5), new CaveRoom(20, 31));
        assertEquals(12, object.getH());
        assertEquals(PILLAR + "#2", object.getLoadKey());
    }

    @Test
    public void aRecipeWithoutARoomParamIsTheSameObjectFromTheSameDraws() {
        IrisObjectPlacement one = placing(BOULDER);
        IrisObjectPlacement several = placing(BOULDER, PILLAR);
        for (int seed = 0; seed < 50; seed++) {
            RNG expected = new RNG(seed);
            RNG drawn = new RNG(seed);
            expected.nextInt(1);
            assertSame(data.loadObject(BOULDER, expected), one.getObject(() -> data, drawn, new CaveRoom(20, 39)));
            assertEquals("draws after it", expected.nextLong(), drawn.nextLong());

            if (expected.nextInt(2) == 0) {
                assertSame(data.loadObject(BOULDER, expected), several.getObject(() -> data, drawn, new CaveRoom(20, 39)));
            } else {
                expected.i(4);
                assertEquals(20, several.getObject(() -> data, drawn, new CaveRoom(20, 39)).getH());
            }
            assertEquals("draws after one of several", expected.nextLong(), drawn.nextLong());
        }
    }

    @Test
    public void everyObjectARoomMayGiveCountsForTheReach() {
        List<VariantSize> rooms = sizes(data.roomVariants(PILLAR, height -> height >= 10 && height <= 20));
        assertEquals(20, rooms.stream().mapToInt(VariantSize::height).max().orElseThrow());
        assertEquals(10, rooms.stream().mapToInt(VariantSize::height).min().orElseThrow());
        assertTrue(data.roomVariants(BOULDER, height -> true).isEmpty());
    }

    @Test
    public void aRoomTheRecipeCannotBeGrownForIsLeftEmpty() {
        IrisObjectPlacement placement = placing(TOWER);
        assertNull(placement.getObject(() -> data, new RNG(1), new CaveRoom(20, 219)));
        assertNotNull(placement.getObject(() -> data, new RNG(1), new CaveRoom(20, 24)));

        List<VariantSize> rooms = sizes(data.roomVariants(TOWER, height -> height == 5 || height >= 200));
        assertEquals("both variants of the room that works", 2, rooms.size());
    }

    @Test
    public void aRecipeIsFlippedWhenItsPlacementAsksForIt() {
        IrisObjectPlacement placement = placing(PILLAR);
        placement.setMirror(ObjectMirror.RANDOM);
        for (CaveRoom room : new CaveRoom[]{null, new CaveRoom(20, 39)}) {
            Set<IrisObject> drawn = Collections.newSetFromMap(new IdentityHashMap<>());
            RNG rng = new RNG(3);
            for (int spot = 0; spot < 60; spot++) {
                drawn.add(placement.getObject(() -> data, rng, room));
            }
            assertEquals("four variants and their images", 8, drawn.size());
        }
    }

    @Test
    public void theKeyOfTheNextObjectIsKnownWithoutBakingIt() {
        IrisObjectPlacement placement = placing(BOULDER, PILLAR + "#2", PILLAR);
        placement.setMirror(ObjectMirror.RANDOM);
        for (int seed = 0; seed < 50; seed++) {
            assertEquals(placement.getObject(() -> data, new RNG(seed)).getLoadKey(), placement.drawnKey(() -> data, new RNG(seed)));
        }
        assertNull(placing("procedural/missing").drawnKey(() -> data, new RNG(1)));
        assertNull(new IrisObjectPlacement().drawnKey(() -> data, new RNG(1)));
    }

    @Test
    public void aPlacementWithoutObjectsGivesNone() {
        assertNull(new IrisObjectPlacement().getObject(() -> data, new RNG(1), null));
        assertNotNull(placing(BOULDER).getObject(() -> data, new RNG(1), null));
    }

    private static List<VariantSize> sizes(List<PooledVariant> variants) {
        return variants.stream().map(PooledVariant::size).flatMap(Optional::stream).toList();
    }

    private static IrisObjectPlacement placing(String... keys) {
        return new IrisObjectPlacement().setPlace(new KList<>(keys));
    }
}
