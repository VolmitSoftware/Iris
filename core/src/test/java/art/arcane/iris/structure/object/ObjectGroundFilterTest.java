package art.arcane.iris.structure.object;

import art.arcane.iris.generation.decoration.IrisProceduralPlacement;
import art.arcane.iris.generation.decoration.coral.IrisCoral;
import art.arcane.iris.generation.decoration.crystal.IrisCrystal;
import art.arcane.iris.generation.decoration.formation.IrisFormation;
import art.arcane.iris.generation.decoration.fungus.IrisFungus;
import art.arcane.iris.generation.decoration.ruin.IrisRuin;
import art.arcane.iris.generation.decoration.tree.IrisProceduralTree;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.LogLevel;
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
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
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

    @Test
    public void underwaterWhitelistOfOnlyFluidsWarnsOnce() {
        registerBlocks();
        IrisObjectPlacement placement = placement("coral_reef").setGroundWhitelist(new KList<>("minecraft:water"));
        placement.setUnderwater(true);

        audit(placement);
        audit(placement.toPlacement("coral_reef"));
        audit(placement.setGroundWhitelist(new KList<>("minecraft:water")));

        verify(platform.platform(), times(1)).log(eq(LogLevel.WARN), contains(
                "Ground filter never matches: place=coral_reef underwater objects rest on the floor, whitelist=[minecraft:water]"));
    }

    @Test
    public void onwaterWhitelistWithoutAFluidWarns() {
        registerBlocks();
        IrisObjectPlacement placement = placement("boat").setGroundWhitelist(new KList<>("minecraft:sand"));
        placement.setOnwater(true);

        audit(placement);

        verify(platform.platform()).log(eq(LogLevel.WARN), contains(
                "Ground filter never matches: place=boat onwater objects rest on the fluid surface, whitelist=[minecraft:sand]"));
    }

    @Test
    public void onwaterBlacklistedFluidWarns() {
        registerBlocks();
        IrisObjectPlacement placement = placement("boat").setGroundBlacklist(new KList<>("water", "minecraft:sand"));
        placement.setOnwater(true);

        audit(placement);

        verify(platform.platform()).log(eq(LogLevel.WARN), contains(
                "Ground filter rejects the fluid: place=boat onwater objects rest on the fluid surface, blacklist=[minecraft:water]"));
    }

    @Test
    public void filtersThatMayMatchDoNotWarn() {
        registerBlocks();
        IrisObjectPlacement mixed = placement("reef").setGroundWhitelist(new KList<>("minecraft:water", "minecraft:sand"));
        mixed.setUnderwater(true);
        IrisObjectPlacement tagged = placement("boat").setGroundWhitelist(new KList<>("#minecraft:sand"));
        tagged.setOnwater(true);
        IrisObjectPlacement unknown = placement("boat").setGroundWhitelist(new KList<>("othermod:loam"));
        unknown.setOnwater(true);
        IrisObjectPlacement floating = placement("boat").setGroundWhitelist(new KList<>("minecraft:water"));
        floating.setOnwater(true);
        IrisObjectPlacement both = placement("reef").setGroundWhitelist(new KList<>("minecraft:sand"));
        both.setOnwater(true);
        both.setUnderwater(true);
        IrisObjectPlacement land = placement("tree").setGroundWhitelist(new KList<>("minecraft:water"));

        for (IrisObjectPlacement placement : List.of(mixed, tagged, unknown, floating, both, land)) {
            audit(placement);
        }

        verify(platform.platform(), never()).log(eq(LogLevel.WARN), anyString());
    }

    @Test
    public void forcedOnwaterObjectsCanLandOnGroundAndDoNotWarn() {
        registerBlocks();
        NativeBlockState grass = state("minecraft:grass_block");
        when(platform.registries().blockOrNull(eq("minecraft:grass_block"), anyBoolean())).thenReturn(grass);
        IrisObjectPlacement whitelisted = placement("boat").setGroundWhitelist(new KList<>("minecraft:grass_block"));
        whitelisted.setOnwater(true);
        whitelisted.setForcePlace(true);
        IrisObjectPlacement blacklisted = placement("boat").setGroundBlacklist(new KList<>("minecraft:water"));
        blacklisted.setOnwater(true);
        blacklisted.setForcePlace(true);

        audit(whitelisted);
        audit(blacklisted);

        verify(platform.platform(), never()).log(eq(LogLevel.WARN), anyString());
    }

    @Test
    public void changingTheWaterFlagsAuditsTheNewRestingBlock() {
        registerBlocks();
        IrisObjectPlacement placement = placement("coral_reef").setGroundWhitelist(new KList<>("minecraft:water"));
        audit(placement);

        placement.setUnderwater(true);
        audit(placement);

        verify(platform.platform()).log(eq(LogLevel.WARN), contains("underwater objects rest on the floor"));
    }

    @Test
    public void filtersBuiltBeforeThePlatformBindsWarnOnceItIs() {
        registerBlocks();
        IrisObjectPlacement placement = placement("coral_reef").setGroundWhitelist(new KList<>("minecraft:water"));
        placement.setUnderwater(true);
        IrisPlatforms.unbind();
        ObjectGroundFilter filter = placement.groundFilter();
        placement.auditGroundFilter(filter);
        IrisPlatforms.bind(platform.platform());

        placement.auditGroundFilter(filter);
        placement.auditGroundFilter(filter);

        verify(platform.platform(), times(1)).log(eq(LogLevel.WARN), contains(
                "Ground filter never matches: place=coral_reef underwater objects rest on the floor"));
    }

    @Test
    public void proceduralPlacementsAreNamedInWarnings() {
        registerBlocks();
        IrisCoral coral = new IrisCoral();
        coral.setName("warm_reef");
        coral.setGroundWhitelist(new KList<>("minecraft:water"));
        IrisCoral floating = new IrisCoral();
        floating.setName("sky_reef");
        floating.setMode(ObjectPlaceMode.FLOATING);
        floating.setGroundWhitelist(new KList<>("minecraft:sand"));

        audit(coral.asPlacement());
        floating.asPlacement().groundFilter();

        verify(platform.platform()).log(eq(LogLevel.WARN), contains(
                "Ground filter never matches: coral=warm_reef underwater objects rest on the floor"));
        verify(platform.platform()).log(eq(LogLevel.WARN), contains("Ground filter ignored: coral=sky_reef mode=FLOATING"));
    }

    @Test
    public void normalPlacementsAreNamedByTheirObjects() {
        IrisObjectPlacement placement = placement("cloud").setGroundWhitelist(new KList<>("minecraft:sand"));
        placement.setMode(ObjectPlaceMode.FLOATING);

        placement.groundFilter();

        verify(platform.platform()).log(eq(LogLevel.WARN), contains("Ground filter ignored: place=cloud mode=FLOATING"));
    }

    @Test
    public void warningsKeepBlockStatesAndFormatCharactersVerbatim() {
        registerBlocks();
        IrisObjectPlacement placement = placement("reef%d{0}").setGroundWhitelist(
                new KList<>("minecraft:water[level=0]"));
        placement.setUnderwater(true);

        audit(placement);

        verify(platform.platform()).log(eq(LogLevel.WARN), eq("Ground filter never matches: place=reef%d{0}"
                + " underwater objects rest on the floor, whitelist=[minecraft:water[level=0]]"));
    }

    private static void audit(IrisObjectPlacement placement) {
        placement.auditGroundFilter(placement.groundFilter());
    }

    private void registerBlocks() {
        NativeBlockState water = state("minecraft:water");
        when(water.isFluid()).thenReturn(true);
        when(water.isSolid()).thenReturn(false);
        NativeBlockState sand = state("minecraft:sand");
        when(platform.registries().blockOrNull(eq("minecraft:water"), anyBoolean())).thenReturn(water);
        when(platform.registries().blockOrNull(eq("minecraft:sand"), anyBoolean())).thenReturn(sand);
    }

    private static IrisObjectPlacement placement(String object) {
        IrisObjectPlacement placement = new IrisObjectPlacement();
        placement.setPlace(new KList<>(object));
        return placement;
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
