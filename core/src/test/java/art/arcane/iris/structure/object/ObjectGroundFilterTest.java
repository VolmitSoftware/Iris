package art.arcane.iris.structure.object;

import art.arcane.iris.generation.decoration.IrisProceduralPlacement;
import art.arcane.iris.generation.decoration.coral.IrisCoral;
import art.arcane.iris.generation.decoration.crystal.IrisCrystal;
import art.arcane.iris.generation.decoration.formation.IrisFormation;
import art.arcane.iris.generation.decoration.fungus.IrisFungus;
import art.arcane.iris.generation.decoration.ruin.IrisRuin;
import art.arcane.iris.generation.decoration.tree.IrisProceduralTree;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.junit.Rule;
import org.junit.Test;

import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ObjectGroundFilterTest {
    @Rule
    public final PlatformBinding platform = PlatformBinding.mockPlatform();

    @Test
    public void emptyListsAcceptEverything() {
        ObjectGroundFilter filter = ObjectGroundFilter.of(List.of(), null);

        assertTrue(filter.isEmpty());
        assertTrue(filter.accepts(state("minecraft:stone")));
        assertTrue(filter.accepts(null));
    }

    @Test
    public void whitelistAcceptsOnlyListedBlocks() {
        ObjectGroundFilter filter = ObjectGroundFilter.of(List.of("grass_block", " Minecraft:Dirt "), List.of());

        assertTrue(filter.accepts(state("minecraft:grass_block[snowy=false]")));
        assertTrue(filter.accepts(state("minecraft:dirt")));
        assertFalse(filter.accepts(state("minecraft:stone")));
        assertFalse(filter.accepts(null));
    }

    @Test
    public void blacklistRejectsListedBlocksAndWinsOverTheWhitelist() {
        ObjectGroundFilter blacklist = ObjectGroundFilter.of(List.of(), List.of("minecraft:sand"));
        ObjectGroundFilter both = ObjectGroundFilter.of(List.of("minecraft:sand", "minecraft:dirt"), List.of("minecraft:sand"));

        assertFalse(blacklist.accepts(state("minecraft:sand")));
        assertTrue(blacklist.accepts(state("minecraft:stone")));
        assertTrue(blacklist.accepts(null));
        assertFalse(both.accepts(state("minecraft:sand")));
        assertTrue(both.accepts(state("minecraft:dirt")));
    }

    @Test
    public void blockStateEntriesMatchOnlyTheListedProperties() {
        ObjectGroundFilter filter = ObjectGroundFilter.of(List.of("minecraft:farmland[moisture=7]"), List.of());

        assertTrue(filter.accepts(state("minecraft:farmland[moisture=7]")));
        assertFalse(filter.accepts(state("minecraft:farmland[moisture=0]")));
        assertFalse(filter.accepts(state("minecraft:dirt")));
    }

    @Test
    public void tagEntriesMatchEveryMemberBlock() {
        when(platform.registries().blockTagMembers("minecraft:dirt"))
                .thenReturn(Set.of("minecraft:dirt", "minecraft:grass_block"));
        ObjectGroundFilter filter = ObjectGroundFilter.of(List.of("#dirt"), List.of("#minecraft:missing"));

        assertTrue(filter.accepts(state("minecraft:grass_block[snowy=true]")));
        assertFalse(filter.accepts(state("minecraft:stone")));
    }

    @Test
    public void everyProceduralTypeCarriesItsGroundFilterIntoThePlacement() {
        KList<String> whitelist = new KList<>("minecraft:grass_block");
        KList<String> blacklist = new KList<>("#minecraft:sand");
        IrisProceduralTree tree = new IrisProceduralTree();
        tree.setGroundWhitelist(whitelist);
        tree.setGroundBlacklist(blacklist);
        tree.setGroundFilterFootprint(true);
        IrisCoral coral = new IrisCoral();
        coral.setGroundWhitelist(whitelist);
        coral.setGroundBlacklist(blacklist);
        coral.setGroundFilterFootprint(true);
        IrisFungus fungus = new IrisFungus();
        fungus.setGroundWhitelist(whitelist);
        fungus.setGroundBlacklist(blacklist);
        fungus.setGroundFilterFootprint(true);
        IrisCrystal crystal = new IrisCrystal();
        crystal.setGroundWhitelist(whitelist);
        crystal.setGroundBlacklist(blacklist);
        crystal.setGroundFilterFootprint(true);
        IrisRuin ruin = new IrisRuin();
        ruin.setGroundWhitelist(whitelist);
        ruin.setGroundBlacklist(blacklist);
        ruin.setGroundFilterFootprint(true);
        IrisFormation formation = new IrisFormation();
        formation.setGroundWhitelist(whitelist);
        formation.setGroundBlacklist(blacklist);
        formation.setGroundFilterFootprint(true);

        for (IrisProceduralPlacement procedural : List.of(tree, coral, fungus, crystal, ruin, formation)) {
            IrisObjectPlacement placement = procedural.asPlacement();
            assertEquals(procedural.getClass().getSimpleName(), whitelist, placement.getGroundWhitelist());
            assertEquals(procedural.getClass().getSimpleName(), blacklist, placement.getGroundBlacklist());
            assertTrue(procedural.getClass().getSimpleName(), placement.isGroundFilterFootprint());
        }
    }

    private static NativeBlockState state(String key) {
        NativeBlockState state = mock(NativeBlockState.class);
        int bracket = key.indexOf('[');
        when(state.key()).thenReturn(key);
        when(state.materialKey()).thenReturn(bracket < 0 ? key : key.substring(0, bracket));
        when(state.isSolid()).thenReturn(true);
        return state;
    }
}
