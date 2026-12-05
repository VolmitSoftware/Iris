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

package art.arcane.iris.modded.command;

import art.arcane.volmlib.nativelib.view.WorldView;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeWorldView;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.studio.map.MapWindow;
import art.arcane.iris.studio.map.PaletteExplorerStart;
import art.arcane.iris.studio.view.GuiHost;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisWorld;
import art.arcane.iris.generation.noise.IrisGenerator;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandSource;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandRegistration;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedServer;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeProtocolPlayer;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.modded.localization.ModdedCommandMessages;
import art.arcane.volmlib.util.localization.MessageArgument;
import java.util.concurrent.CompletableFuture;
import com.mojang.brigadier.suggestion.Suggestions;

/** The studio commands that open the noise explorer, the map and the image-map studio on the server display. */
final class ModdedStudioViewCommands {
    private final SuggestionProvider<NativeCommandSource> generatorKeys = this::suggestGeneratorKeys;

    private final IrisModdedCommands irisCommands;

    ModdedStudioViewCommands(IrisModdedCommands irisCommands) {
        this.irisCommands = irisCommands;
    }



    LiteralArgumentBuilder<NativeCommandSource> noiseTree(String name) {
        return NativeCommandRegistration.literal(name)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> noise(context.getSource(), null, 12345L)))
                .then(NativeCommandRegistration.argument("generator", StringArgumentType.word()).suggests(generatorKeys)
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> noise(context.getSource(), StringArgumentType.getString(context, "generator"), 12345L)))
                        .then(NativeCommandRegistration.argument("seed", LongArgumentType.longArg())
                                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> noise(context.getSource(), StringArgumentType.getString(context, "generator"), LongArgumentType.getLong(context, "seed"))))));
    }

    LiteralArgumentBuilder<NativeCommandSource> mapTree(String name) {
        return NativeCommandRegistration.literal(name)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> map(context.getSource())));
    }

    LiteralArgumentBuilder<NativeCommandSource> imageMapTree(String name) {
        return NativeCommandRegistration.literal(name)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> imageMap(context.getSource())));
    }

    private int noise(NativeCommandSource source, String generatorKey, long seed) {
        NativeWorld level = source.world();
        Engine engine = IrisModdedCommands.engineFor(level);
        if (!GuiHost.isAvailable() || !IrisSettings.get().getGui().isUseServerLaunchedGuis()) {
            IrisModdedCommands.fail(source, guiUnavailableMessage());
            return 0;
        }
        if (engine != null) {
            NativeProtocolPlayer player = source.player();
            ModdedGuiHost.bindContext(worldView(source.server(), level), engine, player == null ? null : player.id());
        }
        Engine mapEngine = engine != null ? engine : GuiHost.get().findActiveEngine();
        if ((generatorKey == null || generatorKey.isBlank()) && mapEngine != null) {
            MapWindow.openNoise(mapStart(mapEngine, source.player()), new MapWindow.NoiseSelection(null, null, seed));
            IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_OPENING_NOISE_EXPLORER_ON_SERVER_DISPLAY));
            return 1;
        }
        if (engine == null) {
            IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_THIS_DIMENSION_IS_NOT_GENERATED_BY_IRIS_RUN_IRIS_STUDIO));
            return 0;
        }
        IrisGenerator generator = engine.getData().getGeneratorLoader().load(generatorKey.trim());
        if (generator == null) {
            IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_UNKNOWN_GENERATOR_PACK, MessageArgument.untrusted("generatorKey", generatorKey), MessageArgument.untrusted("value", engine.getDimension().getLoadKey())));
            return 0;
        }
        String selectedGeneratorKey = generatorKey.trim();
        MapWindow.openNoise(mapStart(engine, source.player()), new MapWindow.NoiseSelection(selectedGeneratorKey, generator, seed));
        IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_OPENING_NOISE_EXPLORER_GENERATOR_SEED, MessageArgument.untrusted("value", generatorKey.trim()), MessageArgument.untrusted("seed", seed)));
        return 1;
    }

    private int map(NativeCommandSource source) {
        NativeWorld level = source.world();
        Engine engine = IrisModdedCommands.engineFor(level);
        if (engine == null) {
            IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_THIS_DIMENSION_IS_NOT_GENERATED_BY_IRIS_STAND_IRIS_STUDIO));
            return 0;
        }
        if (!GuiHost.isAvailable() || !IrisSettings.get().getGui().isUseServerLaunchedGuis()) {
            IrisModdedCommands.fail(source, guiUnavailableMessage());
            return 0;
        }
        NativeProtocolPlayer player = source.player();
        ModdedGuiHost.bindContext(worldView(source.server(), level), engine, player == null ? null : player.id());
        MapWindow.openMap(mapStart(engine, player));
        IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_OPENING_VISION_MAP_ON_SERVER_DISPLAY, MessageArgument.untrusted("value", level.name())));
        return 1;
    }

    // Modded worlds have no Bukkit world id; the map finds the engine again through the bound GUI context.
    private PaletteExplorerStart mapStart(Engine engine, NativeProtocolPlayer player) {
        IrisWorld world = engine.getWorld();
        NativeWorld level = world == null ? null : world.platformWorld();
        boolean inWorld = player != null && player.connected() && level != null && player.inWorld(level);
        return new PaletteExplorerStart(engine, null, player == null ? null : player.id(), null,
                inWorld ? player.x() : 0D, inWorld ? player.z() : 0D);
    }

    private int imageMap(NativeCommandSource source) {
        NativeWorld level = source.world();
        Engine engine = IrisModdedCommands.engineFor(level);
        if (engine == null) {
            IrisModdedCommands.fail(source, IrisLanguage.plain(
                    ModdedCommandMessages.MODDED_STUDIO_COMMANDS_IMAGE_MAP_REQUIRES_IRIS_DIMENSION
            ));
            return 0;
        }
        if (!GuiHost.isAvailable() || !IrisSettings.get().getGui().isUseServerLaunchedGuis()) {
            IrisModdedCommands.fail(source, guiUnavailableMessage());
            return 0;
        }
        NativeProtocolPlayer player = source.player();
        ModdedGuiHost.bindContext(worldView(source.server(), level), engine, player == null ? null : player.id());
        MapWindow.openImageMaps(mapStart(engine, player));
        IrisModdedCommands.ok(source, IrisLanguage.plain(
                ModdedCommandMessages.MODDED_STUDIO_COMMANDS_OPENING_IMAGE_MAP_STUDIO_ON_SERVER_DISPLAY,
                MessageArgument.untrusted("value", level.name())
        ));
        return 1;
    }

    String guiUnavailableMessage() {
        if (GuiHost.isDesktopSuppressed()) {
            return "Iris desktop GUIs are disabled in singleplayer/client to avoid crashing the game client; use the in-game map and chat output instead.";
        }
        if (!GuiHost.isAvailable()) {
            return "This server has no display (headless JVM); the Iris desktop GUIs need an AWT-capable session.";
        }
        return "Server-launched GUIs are disabled (gui.useServerLaunchedGuis=false in Iris settings).";
    }

    WorldView worldView(NativeModdedServer server, NativeWorld level) {
        return new NativeWorldView(server, level);
    }
    private CompletableFuture<Suggestions> suggestGeneratorKeys(CommandContext<NativeCommandSource> context, SuggestionsBuilder builder) {
        ModdedCommandFeedback.tab(context.getSource());
        try {
            Engine engine = IrisModdedCommands.engineFor(context.getSource().world());
            if (engine != null) {
                return NativeCommandRegistration.suggest(engine.getData().getGeneratorLoader().getPossibleKeys(), builder);
            }
        } catch (Exception e) {
            irisCommands.warnTabFailure("generator keys", context.getSource(), e);
        }
        return builder.buildFuture();
    }
}
