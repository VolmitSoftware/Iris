/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package art.arcane.iris.pack;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.procedural.GameLikeBlocks;
import art.arcane.iris.generation.procedural.part.LooseBlocks;
import art.arcane.iris.generation.runtime.PreservationRegistry;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.spi.PlatformStructureHooks;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.MockedStatic;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/** Only a check someone asked for looks for blocks that hold on by an edge, as that bakes every recipe. */
public class PackValidatorLooseBlocksTest {
    private static final String LOOSE = "{\"variants\":2,\"materials\":[{\"role\":\"rock\",\"block\":\"minecraft:stone\"}]%s,"
            + "\"parts\":[{\"stem\":{\"length\":3}},{\"offset\":{\"x\":1,\"y\":3},\"stem\":{\"length\":2}}]}";

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private IrisSettings previousSettings;

    @Before
    public void bindGameLikePlatform() {
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
        new GameLikeBlocks().bind();
        IrisPlatform platform = IrisPlatforms.get();
        PlatformStructureHooks structures = mock(PlatformStructureHooks.class);
        when(structures.structureKeys()).thenReturn(List.of("minecraft:igloo"));
        when(structures.jigsawStructureKeys()).thenReturn(List.of("minecraft:trail_ruins"));
        when(structures.templatePoolKeys()).thenReturn(List.of("minecraft:empty"));
        when(platform.structureHooks()).thenReturn(structures);
        IrisServices.register(PreservationRegistry.class, mock(PreservationRegistry.class));
        when(platform.minecraftVersion()).thenReturn("26.3");
        when(platform.registries().blockKeys()).thenReturn(List.of("minecraft:stone"));
    }

    @After
    public void unbindPlatform() {
        IrisPlatforms.unbind();
        IrisServices.remove(PreservationRegistry.class);
        IrisSettings.settings = previousSettings;
    }

    private void write(String path, String content) throws IOException {
        Path file = folder.getRoot().toPath().resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    private void writePack() throws IOException {
        write("dimensions/main.json", "{\"regions\":[\"region\"]}");
        write("regions/region.json", "{\"landBiomes\":[\"biome\"]}");
        write("biomes/biome.json", "{\"name\":\"Biome\"}");
        write("procedural/rocks/loose.json", LOOSE.formatted(""));
        write("procedural/rocks/joined.json", LOOSE.formatted(",\"joined\":true"));
    }

    /** What a server start, a download, a new world and a save in Studio run. */
    @Test
    public void validationBakesNoRecipe() throws IOException {
        writePack();
        try (MockedStatic<LooseBlocks> looks = mockStatic(LooseBlocks.class, CALLS_REAL_METHODS)) {
            PackValidationResult result = PackValidator.validate(folder.getRoot());
            assertTrue(result.getBlockingErrors().toString(), result.isLoadable());
            assertEquals(List.of(), recipeWarnings(result));
            looks.verifyNoInteractions();
        }
    }

    @Test
    public void adviceNamesTheRecipeAndItsVariants() throws IOException {
        writePack();
        PackValidationResult result = PackValidator.validate(folder.getRoot());
        PackValidationResult advised = PackValidator.withAdvice(folder.getRoot(), result);
        assertTrue(advised.isLoadable());
        assertEquals(List.of("procedural/rocks/loose.json — blocks of #0, #1 hold on only by an edge or corner; #0 has 2, "
                + "the first at right 1, up 3, out 0; joined connects them"),
                recipeWarnings(advised));
        assertTrue(advised.getWarnings().containsAll(result.getWarnings()));
        assertEquals("the validation itself stays as it was", List.of(), recipeWarnings(result));
    }

    @Test
    public void aBrokenPackGetsNoAdvice() {
        PackValidationResult broken = new PackValidationResult("pack", List.of("broken"), List.of(), 1L);
        assertSame(broken, PackValidator.withAdvice(folder.getRoot(), broken));
    }

    private static List<String> recipeWarnings(PackValidationResult result) {
        return result.getWarnings().stream().filter(warning -> warning.startsWith("procedural/")).toList();
    }
}
