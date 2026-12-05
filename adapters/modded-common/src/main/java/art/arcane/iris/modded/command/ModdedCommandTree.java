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

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandSource;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandRegistration;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandArguments;

import java.util.List;
import java.util.function.Predicate;
import com.mojang.brigadier.tree.LiteralCommandNode;
import art.arcane.iris.spi.IrisLogging;

public final class ModdedCommandTree {
    private static final SuggestionProvider<NativeCommandSource> DOWNLOAD_SOURCES =
            (context, builder) ->
                    NativeCommandRegistration.suggest(
                            List.of("pack=overworld", "pack=underworld", "link=", "pack=overworld overwrite=true", "pack=underworld overwrite=true"),
                            builder
                    );
    private static final Predicate<NativeCommandSource> GATE = NativeCommandRegistration.GAMEMASTERS;
    /**
     * SP-4: read-only inspection must work for an unopped player in a no-cheats singleplayer world, where the
     * what/height overlays are the only way to see what Iris generated. Everything that mutates a world,
     * downloads, opens studio or starts a pregen stays on GATE, and so does the world seed: it is the one
     * read-only value a plain player must not be handed, so /iris seed is gated and info/worlds omit the seed
     * field for anyone who fails {@link #isGamemaster(NativeCommandSource)}.
     */
    private static final Predicate<NativeCommandSource> READ_ONLY = NativeCommandRegistration.ALL;
    private final IrisModdedCommands irisCommands;
    private final ModdedLanguageCommands languageCommands;
    private final ModdedWhatCommands whatCommands;
    private final ModdedCatalogCommands catalogCommands;
    private final ModdedObjectCommands objectCommands;
    private final ModdedReplaceCommands replaceCommands;
    private final ModdedStudioCommands studioCommands;
    private final ModdedPackCommands packCommands;
    private final ModdedWorldCommands worldCommands;
    private final ModdedDatapackCommands datapackCommands;
    private final ModdedStructureCommands structureCommands;
    private final ModdedDeveloperCommands developerCommands;
    private final ModdedLocateCommands locateCommands;
    private final ModdedUnregisteredStructures unregisteredStructures;
    private final ModdedPregenCommands pregenCommands;
    private final ModdedEditCommands editCommands;

    public ModdedCommandTree() {
        ModdedLocateCommands locateCommands = new ModdedLocateCommands();
        IrisModdedCommands irisCommands = new IrisModdedCommands(locateCommands);
        ModdedLanguageCommands languageCommands = new ModdedLanguageCommands();
        ModdedWhatCommands whatCommands = new ModdedWhatCommands();
        ModdedCatalogCommands catalogCommands = new ModdedCatalogCommands();
        ModdedObjectCommands objectCommands = new ModdedObjectCommands(irisCommands);
        ModdedWorldCommands worldCommands = new ModdedWorldCommands();
        ModdedReplaceCommands replaceCommands = new ModdedReplaceCommands(worldCommands);
        ModdedStudioViewCommands studioViewCommands = new ModdedStudioViewCommands(irisCommands);
        ModdedStudioCommands studioCommands = new ModdedStudioCommands(irisCommands, studioViewCommands);
        ModdedPackCommands packCommands = new ModdedPackCommands();
        ModdedDatapackCommands datapackCommands = new ModdedDatapackCommands();
        ModdedStructureCommands structureCommands = new ModdedStructureCommands(irisCommands, objectCommands);
        ModdedDeveloperCommands developerCommands = new ModdedDeveloperCommands();
        ModdedUnregisteredStructures unregisteredStructures = new ModdedUnregisteredStructures();
        ModdedPregenCommands pregenCommands = new ModdedPregenCommands();
        ModdedEditCommands editCommands = new ModdedEditCommands();
        this.irisCommands = irisCommands;
        this.languageCommands = languageCommands;
        this.whatCommands = whatCommands;
        this.catalogCommands = catalogCommands;
        this.objectCommands = objectCommands;
        this.replaceCommands = replaceCommands;
        this.studioCommands = studioCommands;
        this.packCommands = packCommands;
        this.worldCommands = worldCommands;
        this.datapackCommands = datapackCommands;
        this.structureCommands = structureCommands;
        this.developerCommands = developerCommands;
        this.locateCommands = locateCommands;
        this.unregisteredStructures = unregisteredStructures;
        this.pregenCommands = pregenCommands;
        this.editCommands = editCommands;
    }

    public void register(NativeCommandRegistration dispatcher) {
        LiteralCommandNode<NativeCommandSource> root = dispatcher.register(rootTree());
        dispatcher.register(NativeCommandRegistration.literal("ir").redirect(root));
        dispatcher.register(NativeCommandRegistration.literal("irs").redirect(root));
        IrisLogging.debug("Iris /iris command tree registered");
    }

    public void openDownloadAdmission() {
        irisCommands.openDownloadAdmission();
    }

    public void shutdownDownloads() {
        irisCommands.shutdownDownloads();
    }

    public void clearStudios() {
        studioCommands.clear();
    }



    /**
     * Same gate the mutating subtrees use, for output that mixes gated and ungated fields in one command.
     */
    static boolean isGamemaster(NativeCommandSource source) {
        return GATE.test(source);
    }

    LiteralArgumentBuilder<NativeCommandSource> rootTree() {
        LiteralArgumentBuilder<NativeCommandSource> root = NativeCommandRegistration.literal("iris");

        root.executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> ModdedCommandHelp.send(context.getSource(), "")));
        root.then(helpTree());
        root.then(languageCommands.tree());

        root.then(NativeCommandRegistration.literal("version").requires(READ_ONLY)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> irisCommands.version(context.getSource()))));

        root.then(NativeCommandRegistration.literal("info").requires(READ_ONLY)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> IrisModdedCommands.info(context.getSource(), null)))
                .then(NativeCommandRegistration.argument("dimension", StringArgumentType.greedyString()).suggests(ModdedCommandSuggestions.DIMENSION_NAMES)
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> IrisModdedCommands.info(context.getSource(), StringArgumentType.getString(context, "dimension"))))));

        // whatCommands.tree() gates itself at LEVEL_GAMEMASTERS and keeps that gate:
        // "what markers" drives lease-gated 9x9 mantle scans, and the Bukkit twin puts the
        // whole tree behind an op-default permission. requires() would overwrite, not AND.
        root.then(whatCommands.tree());

        root.then(teleportTree("teleport"));
        root.then(teleportTree("tp"));

        root.then(NativeCommandRegistration.literal("evacuate").requires(GATE)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> irisCommands.evacuate(context.getSource(), null)))
                .then(NativeCommandRegistration.argument("dimension", NativeCommandArguments.dimension()).suggests(ModdedCommandSuggestions.DIMENSION_NAMES)
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> irisCommands.evacuate(context.getSource(), NativeCommandArguments.getDimension(context, "dimension"))))));

        root.then(NativeCommandRegistration.literal("debug").requires(GATE)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> irisCommands.debug(context.getSource()))));

        root.then(NativeCommandRegistration.literal("reload").requires(GATE)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> irisCommands.reload(context.getSource()))));
        root.then(NativeCommandRegistration.literal("height").requires(READ_ONLY)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> irisCommands.height(context.getSource()))));
        root.then(NativeCommandRegistration.literal("worlds").requires(READ_ONLY)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> IrisModdedCommands.info(context.getSource(), null))));
        root.then(NativeCommandRegistration.literal("accesslist").requires(GATE)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> IrisModdedCommands.info(context.getSource(), null))));

        root.then(gotoTree("goto"));
        root.then(gotoTree("find"));

        root.then(NativeCommandRegistration.literal("seed").requires(GATE)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> IrisModdedCommands.seed(context.getSource()))));

        root.then(goldenhashTree("goldenhash"));
        root.then(goldenhashTree("gold"));

        root.then(downloadTree("download"));
        root.then(downloadTree("dl"));

        root.then(catalogCommands.catalogTree());
        root.then(catalogCommands.ingestTree());

        root.then(metricsTree("metrics"));
        root.then(metricsTree("measure"));

        root.then(pregenTree("pregen"));
        root.then(pregenTree("pregenerate"));

        root.then(NativeCommandRegistration.literal("wand").requires(GATE)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> objectCommands.giveWand(context.getSource()))));
        root.then(NativeCommandRegistration.literal("dust").requires(GATE)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> objectCommands.giveDust(context.getSource()))));
        root.then(NativeCommandRegistration.literal("d").requires(GATE)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> objectCommands.giveDust(context.getSource()))));
        root.then(objectCommands.tree("object"));
        root.then(objectCommands.tree("o"));
        root.then(editTree());

        root.then(createTree("create"));
        root.then(createTree("c"));
        root.then(replaceCommands.tree("replace"));
        root.then(replaceCommands.tree("override"));
        root.then(replaceCommands.tree("overwrite"));

        root.then(studioCommands.tree("studio"));
        root.then(studioCommands.tree("std"));
        root.then(studioCommands.tree("s"));
        root.then(packCommands.tree("pack"));
        root.then(packCommands.tree("pk"));
        root.then(worldCommands.tree("world"));
        root.then(worldCommands.tree("w"));
        root.then(datapackCommands.tree("datapack"));
        root.then(datapackCommands.tree("datapacks"));
        root.then(datapackCommands.tree("dp"));
        root.then(structureCommands.tree("structure"));
        root.then(structureCommands.tree("struct"));
        root.then(structureCommands.tree("str"));
        root.then(developerCommands.tree("developer"));
        root.then(developerCommands.tree("dev"));

        return root;
    }

    private LiteralArgumentBuilder<NativeCommandSource> createTree(String name) {
        return NativeCommandRegistration.literal(name).requires(GATE)
                .then(NativeCommandRegistration.argument("name", StringArgumentType.word())
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) ->
                                ModdedWorldCommands.createWorld(
                                        context.getSource(),
                                        StringArgumentType.getString(context, "name"),
                                        "overworld",
                                        1337L)))
                        .then(NativeCommandRegistration.argument("pack", StringArgumentType.string()).suggests(ModdedCommandSuggestions.PACK_NAMES)
                                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> ModdedWorldCommands.createWorld(context.getSource(),
                                        StringArgumentType.getString(context, "name"),
                                        StringArgumentType.getString(context, "pack"),
                                        1337L)))
                                .then(NativeCommandRegistration.argument("seed", LongArgumentType.longArg())
                                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> ModdedWorldCommands.createWorld(context.getSource(),
                                                StringArgumentType.getString(context, "name"),
                                                StringArgumentType.getString(context, "pack"),
                                                LongArgumentType.getLong(context, "seed")))))));
    }

    private LiteralArgumentBuilder<NativeCommandSource> teleportTree(String name) {
        return NativeCommandRegistration.literal(name).requires(GATE)
                .then(NativeCommandRegistration.argument("dimension", NativeCommandArguments.dimension()).suggests(ModdedCommandSuggestions.DIMENSION_NAMES)
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) ->
                                IrisModdedCommands.tp(context.getSource(), NativeCommandArguments.getDimension(context, "dimension"), null)))
                        .then(NativeCommandRegistration.argument("player", NativeCommandArguments.player())
                                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) ->
                                        IrisModdedCommands.tp(context.getSource(), NativeCommandArguments.getDimension(context, "dimension"),
                                                NativeCommandArguments.getPlayer(context, "player"))))));
    }

    private LiteralArgumentBuilder<NativeCommandSource> helpTree() {
        return NativeCommandRegistration.literal("help").requires(READ_ONLY)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> ModdedCommandHelp.send(context.getSource(), "")))
                .then(NativeCommandRegistration.argument("section", StringArgumentType.greedyString())
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> ModdedCommandHelp.send(context.getSource(), StringArgumentType.getString(context, "section")))));
    }

    private LiteralArgumentBuilder<NativeCommandSource> downloadTree(String name) {
        return NativeCommandRegistration.literal(name).requires(GATE)
                .then(NativeCommandRegistration.argument("source", StringArgumentType.greedyString()).suggests(DOWNLOAD_SOURCES)
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> irisCommands.download(
                                context.getSource(),
                                StringArgumentType.getString(context, "source")
                        ))));
    }

    private LiteralArgumentBuilder<NativeCommandSource> metricsTree(String name) {
        return NativeCommandRegistration.literal(name).requires(READ_ONLY)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> irisCommands.metrics(context.getSource())));
    }

    private LiteralArgumentBuilder<NativeCommandSource> gotoTree(String name) {
        return NativeCommandRegistration.literal(name).requires(GATE)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> ModdedCommandHelp.send(context.getSource(), name)))
                .then(NativeCommandRegistration.literal("biome")
                        .then(NativeCommandRegistration.argument("key", StringArgumentType.greedyString()).suggests(ModdedCommandSuggestions.BIOME_KEYS)
                                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> locateCommands.gotoBiome(context.getSource(), StringArgumentType.getString(context, "key"))))))
                .then(NativeCommandRegistration.literal("region")
                        .then(NativeCommandRegistration.argument("key", StringArgumentType.greedyString()).suggests(ModdedCommandSuggestions.REGION_KEYS)
                                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> locateCommands.gotoRegion(context.getSource(), StringArgumentType.getString(context, "key"))))))
                .then(NativeCommandRegistration.literal("object")
                        .then(NativeCommandRegistration.argument("key", StringArgumentType.greedyString()).suggests(ModdedCommandSuggestions.OBJECT_KEYS)
                                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> locateCommands.gotoObject(context.getSource(), StringArgumentType.getString(context, "key"))))))
                .then(NativeCommandRegistration.literal("river")
                        .then(NativeCommandRegistration.argument("type", StringArgumentType.greedyString()).suggests(ModdedCommandSuggestions.HYDROLOGY_TYPES)
                                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> ModdedLocateCommands.gotoRiver(context.getSource(), StringArgumentType.getString(context, "type"))))))
                .then(NativeCommandRegistration.literal("unregistered")
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) ->
                                unregisteredStructures.print(context.getSource()))))
                .then(NativeCommandRegistration.literal("structure")
                        .then(NativeCommandRegistration.argument("key", StringArgumentType.greedyString()).suggests(ModdedCommandSuggestions.STRUCTURE_KEYS)
                                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> locateCommands.gotoStructure(context.getSource(), StringArgumentType.getString(context, "key"))))))
                .then(NativeCommandRegistration.literal("poi")
                        .then(NativeCommandRegistration.argument("type", StringArgumentType.greedyString()).suggests(ModdedCommandSuggestions.POI_TYPES)
                                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> locateCommands.gotoPoi(context.getSource(), StringArgumentType.getString(context, "type"))))));
    }

    private LiteralArgumentBuilder<NativeCommandSource> pregenTree(String name) {
        RequiredArgumentBuilder<NativeCommandSource, Integer> radius = NativeCommandRegistration.argument("radius", IntegerArgumentType.integer(1, 100000))
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> pregenCommands.pregenStart(context, false, false, false, false, false)));
        attachPregenCenter(radius, false);
        attachPregenFlags(radius, false, false, false, false, false);
        RequiredArgumentBuilder<NativeCommandSource, ?> dimension = NativeCommandRegistration.argument("dimension", NativeCommandArguments.dimension()).suggests(ModdedCommandSuggestions.DIMENSION_NAMES)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> pregenCommands.pregenStart(context, true, false, false, false, false)));
        attachPregenCenter(dimension, true);
        attachPregenFlags(dimension, true, false, false, false, false);
        radius.then(dimension);

        return NativeCommandRegistration.literal(name).requires(GATE)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> ModdedCommandHelp.send(context.getSource(), name)))
                .then(NativeCommandRegistration.literal("start")
                        .then(radius))
                .then(NativeCommandRegistration.literal("stop")
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> pregenCommands.pregenStop(context.getSource()))))
                .then(NativeCommandRegistration.literal("x")
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> pregenCommands.pregenStop(context.getSource()))))
                .then(NativeCommandRegistration.literal("pause")
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> pregenCommands.pregenPause(context.getSource()))))
                .then(NativeCommandRegistration.literal("resume")
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> pregenCommands.pregenPause(context.getSource()))))
                .then(NativeCommandRegistration.literal("status")
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> pregenCommands.pregenStatus(context.getSource()))));
    }

    private void attachPregenCenter(ArgumentBuilder<NativeCommandSource, ?> node, boolean withDimension) {
        RequiredArgumentBuilder<NativeCommandSource, Integer> z = NativeCommandRegistration.argument("z", IntegerArgumentType.integer())
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> pregenCommands.pregenStart(context, withDimension, true, false, false, false)));
        attachPregenFlags(z, withDimension, true, false, false, false);
        node.then(NativeCommandRegistration.literal("at")
                .then(NativeCommandRegistration.argument("x", IntegerArgumentType.integer())
                        .then(z)));
    }

    private void attachPregenFlags(ArgumentBuilder<NativeCommandSource, ?> node, boolean withDimension, boolean withCenter, boolean gui, boolean sync, boolean nocache) {
        if (!gui) {
            node.then(pregenFlagNode("gui", withDimension, withCenter, true, sync, nocache));
        }
        if (!sync) {
            node.then(pregenFlagNode("sync", withDimension, withCenter, gui, true, nocache));
        }
        if (!nocache) {
            node.then(pregenFlagNode("nocache", withDimension, withCenter, gui, sync, true));
        }
    }

    private LiteralArgumentBuilder<NativeCommandSource> pregenFlagNode(String name, boolean withDimension, boolean withCenter, boolean gui, boolean sync, boolean nocache) {
        LiteralArgumentBuilder<NativeCommandSource> flag = NativeCommandRegistration.literal(name)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> pregenCommands.pregenStart(context, withDimension, withCenter, gui, sync, nocache)));
        attachPregenFlags(flag, withDimension, withCenter, gui, sync, nocache);
        return flag;
    }

    private LiteralArgumentBuilder<NativeCommandSource> goldenhashTree(String name) {
        LiteralArgumentBuilder<NativeCommandSource> radiusAndThreads = NativeCommandRegistration.literal(name).requires(GATE)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> irisCommands.goldenhash(context.getSource(), 8, 8, ModdedGoldenHash.Mode.AUTO)));
        attachModes(radiusAndThreads, (CommandContext<NativeCommandSource> context) -> 8, (CommandContext<NativeCommandSource> context) -> 8);

        com.mojang.brigadier.builder.RequiredArgumentBuilder<NativeCommandSource, Integer> radius = NativeCommandRegistration.argument("radius", IntegerArgumentType.integer(0, 256))
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> irisCommands.goldenhash(context.getSource(), IntegerArgumentType.getInteger(context, "radius"), 8, ModdedGoldenHash.Mode.AUTO)));
        attachModes(radius, (CommandContext<NativeCommandSource> context) -> IntegerArgumentType.getInteger(context, "radius"), (CommandContext<NativeCommandSource> context) -> 8);

        com.mojang.brigadier.builder.RequiredArgumentBuilder<NativeCommandSource, Integer> threads = NativeCommandRegistration.argument("threads", IntegerArgumentType.integer(1, 64))
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> irisCommands.goldenhash(context.getSource(), IntegerArgumentType.getInteger(context, "radius"), IntegerArgumentType.getInteger(context, "threads"), ModdedGoldenHash.Mode.AUTO)));
        attachModes(threads, (CommandContext<NativeCommandSource> context) -> IntegerArgumentType.getInteger(context, "radius"), (CommandContext<NativeCommandSource> context) -> IntegerArgumentType.getInteger(context, "threads"));

        radius.then(threads);
        radiusAndThreads.then(radius);
        return radiusAndThreads;
    }

    private interface IntExtractor {
        int extract(CommandContext<NativeCommandSource> context);
    }

    private void attachModes(com.mojang.brigadier.builder.ArgumentBuilder<NativeCommandSource, ?> node, IntExtractor radius, IntExtractor threads) {
        node.then(NativeCommandRegistration.literal("capture")
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> irisCommands.goldenhash(context.getSource(), radius.extract(context), threads.extract(context), ModdedGoldenHash.Mode.CAPTURE))));
        node.then(NativeCommandRegistration.literal("verify")
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> irisCommands.goldenhash(context.getSource(), radius.extract(context), threads.extract(context), ModdedGoldenHash.Mode.VERIFY))));
    }

    private LiteralArgumentBuilder<NativeCommandSource> editTree() {
        return NativeCommandRegistration.literal("edit").requires(GATE)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> ModdedCommandHelp.send(context.getSource(), "edit")))
                .then(NativeCommandRegistration.literal("biome")
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> editCommands.editBiome(context.getSource(), null)))
                        .then(NativeCommandRegistration.argument("key", StringArgumentType.greedyString()).suggests(ModdedCommandSuggestions.BIOME_KEYS)
                                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> editCommands.editBiome(context.getSource(), StringArgumentType.getString(context, "key"))))))
                .then(NativeCommandRegistration.literal("b")
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> editCommands.editBiome(context.getSource(), null)))
                        .then(NativeCommandRegistration.argument("key", StringArgumentType.greedyString()).suggests(ModdedCommandSuggestions.BIOME_KEYS)
                                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> editCommands.editBiome(context.getSource(), StringArgumentType.getString(context, "key"))))))
                .then(NativeCommandRegistration.literal("region")
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> editCommands.editRegion(context.getSource(), null)))
                        .then(NativeCommandRegistration.argument("key", StringArgumentType.greedyString()).suggests(ModdedCommandSuggestions.REGION_KEYS)
                                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> editCommands.editRegion(context.getSource(), StringArgumentType.getString(context, "key"))))))
                .then(NativeCommandRegistration.literal("r")
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> editCommands.editRegion(context.getSource(), null)))
                        .then(NativeCommandRegistration.argument("key", StringArgumentType.greedyString()).suggests(ModdedCommandSuggestions.REGION_KEYS)
                                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> editCommands.editRegion(context.getSource(), StringArgumentType.getString(context, "key"))))))
                .then(NativeCommandRegistration.literal("dimension")
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> editCommands.editDimension(context.getSource()))))
                .then(NativeCommandRegistration.literal("d")
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> editCommands.editDimension(context.getSource()))));
    }
}
