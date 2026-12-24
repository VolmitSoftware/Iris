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

import art.arcane.iris.modded.ModdedIrisLog;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.StructureIndexService;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.iris.structure.placement.PreparedStructure;
import art.arcane.iris.structure.placement.StructureAssembler;
import art.arcane.iris.structure.graph.StructureAssemblyResult;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.layout.LayoutAttempt;
import art.arcane.iris.structure.layout.LayoutBounds;
import art.arcane.iris.structure.layout.LayoutPlacer;
import art.arcane.iris.structure.layout.LayoutRefusal;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.volmlib.util.math.RNG;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandSource;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandRegistration;
import art.arcane.volmlib.nativelib.terrain.NativePregenRuntime;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeEditPlayer;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeEditWorld;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedPregenRuntime;

import java.io.File;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.modded.localization.ModdedCommandMessages;
import art.arcane.volmlib.util.localization.MessageArgument;
public final class ModdedStructureCommands {
    private static final Predicate<NativeCommandSource> GATE = NativeCommandRegistration.GAMEMASTERS;

    private static final SuggestionProvider<NativeCommandSource> IRIS_STRUCTURE_KEYS = (CommandContext<NativeCommandSource> context, SuggestionsBuilder builder) -> suggestIrisStructureKeys(context, builder);
    private static final SuggestionProvider<NativeCommandSource> ALL_STRUCTURE_KEYS = (CommandContext<NativeCommandSource> context, SuggestionsBuilder builder) -> IrisModdedCommands.suggestStructureKeys(context, builder);

    private ModdedStructureCommands() {
    }

    public static LiteralArgumentBuilder<NativeCommandSource> tree(String name) {
        LiteralArgumentBuilder<NativeCommandSource> root = NativeCommandRegistration.literal(name).requires(GATE);

        root.executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> ModdedCommandHelp.send(context.getSource(), name)));

        root.then(NativeCommandRegistration.literal("list")
                .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> list(context.getSource()))));
        root.then(NativeCommandRegistration.literal("ls")
                .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> list(context.getSource()))));

        root.then(NativeCommandRegistration.literal("info")
                .then(NativeCommandRegistration.argument("key", NativeCommandRegistration.greedyString()).suggests(IRIS_STRUCTURE_KEYS)
                        .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> info(context.getSource(), NativeCommandRegistration.getString(context, "key"))))));

        root.then(NativeCommandRegistration.literal("place")
                .then(NativeCommandRegistration.argument("key", NativeCommandRegistration.greedyString()).suggests(IRIS_STRUCTURE_KEYS)
                        .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> place(context.getSource(), NativeCommandRegistration.getString(context, "key"))))));
        root.then(NativeCommandRegistration.literal("p")
                .then(NativeCommandRegistration.argument("key", NativeCommandRegistration.greedyString()).suggests(IRIS_STRUCTURE_KEYS)
                        .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> place(context.getSource(), NativeCommandRegistration.getString(context, "key"))))));

        root.then(message("import", "Structure import rebuilds vanilla & datapack structures as editable Iris resources through Bukkit/NMS template managers; run /iris structure import on a Bukkit server against this pack, then copy the pack folder over."));
        root.then(message("import-all", "Structure import rebuilds vanilla & datapack structures as editable Iris resources through Bukkit/NMS template managers; run /iris structure import on a Bukkit server against this pack, then copy the pack folder over."));
        root.then(message("reimport", "Structure import rebuilds vanilla & datapack structures as editable Iris resources through Bukkit/NMS template managers; run /iris structure import on a Bukkit server against this pack, then copy the pack folder over."));
        root.then(message("imp", "Structure import rebuilds vanilla & datapack structures as editable Iris resources through Bukkit/NMS template managers; run /iris structure import on a Bukkit server against this pack, then copy the pack folder over."));
        root.then(message("all", "Structure import rebuilds vanilla & datapack structures as editable Iris resources through Bukkit/NMS template managers; run /iris structure import on a Bukkit server against this pack, then copy the pack folder over."));
        root.then(message("capture", "Structure capture generates each structure in a throwaway Bukkit scratch world to read its blocks; it requires the Bukkit plugin (v26 NMS binding)."));
        root.then(message("cap", "Structure capture generates each structure in a throwaway Bukkit scratch world to read its blocks; it requires the Bukkit plugin (v26 NMS binding)."));
        root.then(verifyTree("verify"));
        root.then(verifyTree("locateall"));

        return root;
    }

    private static LiteralArgumentBuilder<NativeCommandSource> verifyTree(String name) {
        return NativeCommandRegistration.literal(name)
                .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> IrisModdedCommands.verifyStructures(context.getSource(), null)))
                .then(NativeCommandRegistration.argument("key", NativeCommandRegistration.greedyString()).suggests(ALL_STRUCTURE_KEYS)
                        .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> IrisModdedCommands.verifyStructures(
                                context.getSource(), NativeCommandRegistration.getString(context, "key")))));
    }

    private static LiteralArgumentBuilder<NativeCommandSource> message(String name, String text) {
        return NativeCommandRegistration.literal(name)
                .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> {
                    IrisModdedCommands.fail(context.getSource(), text);
                    return 0;
                }))
                .then(NativeCommandRegistration.argument("args", NativeCommandRegistration.greedyString())
                        .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> {
                            IrisModdedCommands.fail(context.getSource(), text);
                            return 0;
                        })));
    }

    private static IrisData dataFor(NativeCommandSource source) {
        Engine engine = IrisModdedCommands.engineFor(source.world());
        if (engine == null) {
            IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STRUCTURE_COMMANDS_THIS_DIMENSION_IS_NOT_GENERATED_BY_IRIS_RUN_THIS_FROM));
            return null;
        }
        return engine.getData();
    }

    private static int list(NativeCommandSource source) {
        IrisData data = dataFor(source);
        if (data == null) {
            return 0;
        }
        File file = StructureIndexService.write(data);
        IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STRUCTURE_COMMANDS_WROTE_STRUCTURE_INDEX, MessageArgument.untrusted("value", file.getPath())));
        return 1;
    }

    private static int info(NativeCommandSource source, String keyRaw) {
        IrisData data = dataFor(source);
        if (data == null) {
            return 0;
        }
        String key = keyRaw.trim();
        IrisStructure structure = data.load(IrisStructure.class, key, false);
        if (structure == null) {
            IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STRUCTURE_COMMANDS_NO_IRIS_STRUCTURE_THIS_PACK, MessageArgument.untrusted("key", key)));
            return 0;
        }
        if (structure.getLayout() != null) {
            LayoutAttempt attempt = LayoutPlacer.sample(data, structure, 1234);
            if (attempt.site() == null) {
                return refused(source, key, attempt.refusal());
            }
            LayoutBounds bounds = attempt.site().plan().bounds();
            return footprint(source, key, attempt.site().plan().pieces().size(), bounds.width(), bounds.depth());
        }
        StructureAssembler assembler = StructureAssembler.forData(
                data, structure, new IrisPosition(0, 64, 0));
        StructureAssemblyResult assembly = assembler.assemble(new RNG(1234));
        List<PlacedStructurePiece> pieces = assembly.pieces();
        if (!assembly.hasOutput()) {
            IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STRUCTURE_COMMANDS_STRUCTURE_ASSEMBLED_0_PIECES_CHECK_STARTPOOL, MessageArgument.untrusted("key", key), MessageArgument.untrusted("value", structure.getStartPool())));
            return 0;
        }
        int minX = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (PlacedStructurePiece piece : pieces) {
            minX = Math.min(minX, piece.getMinX());
            minZ = Math.min(minZ, piece.getMinZ());
            maxX = Math.max(maxX, piece.getMaxX());
            maxZ = Math.max(maxZ, piece.getMaxZ());
        }
        return footprint(source, key, pieces.size(), maxX - minX + 1, maxZ - minZ + 1);
    }

    private static int refused(NativeCommandSource source, String key, LayoutRefusal refusal) {
        IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STRUCTURE_COMMANDS_STRUCTURE_DOES_NOT_FIT_HERE, MessageArgument.untrusted("key", key), MessageArgument.untrusted("reason", refusal.text())));
        return 0;
    }

    private static int footprint(NativeCommandSource source, String key, int pieces, int width, int depth) {
        IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STRUCTURE_COMMANDS_STRUCTURE_PIECES_FOOTPRINT_X_BLOCKS_SAMPLE_SEED_1234, MessageArgument.untrusted("key", key), MessageArgument.untrusted("value", pieces), MessageArgument.untrusted("value2", width), MessageArgument.untrusted("value3", depth)));
        return 1;
    }

    private static int place(NativeCommandSource source, String keyRaw) {
        NativeEditPlayer player = source.editingPlayer();
        if (player == null) {
            IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STRUCTURE_COMMANDS_THIS_COMMAND_CAN_ONLY_BE_USED_BY_PLAYERS_STRUCTURE_IS));
            return 0;
        }
        NativeWorld level = source.world();
        Engine engine = IrisModdedCommands.engineFor(level);
        IrisData data = dataFor(source);
        if (data == null) {
            return 0;
        }
        String key = keyRaw.trim();
        IrisStructure structure = data.load(IrisStructure.class, key, false);
        if (structure == null) {
            IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STRUCTURE_COMMANDS_NO_IRIS_STRUCTURE_THIS_PACK_2, MessageArgument.untrusted("key", key)));
            return 0;
        }
        IrisPosition origin = new IrisPosition(player.blockPosition().x(), player.blockPosition().y(), player.blockPosition().z());
        UUID owner = player.id();
        IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STRUCTURE_COMMANDS_LOADING_GROUND, MessageArgument.untrusted("key", key)));
        NativePregenRuntime runtime = NativeModdedPregenRuntime.from(level);
        ModdedLoadedArea.load(runtime, origin.getX() >> 4, origin.getZ() >> 4, structure.getMaxSizeChunks(), engine).whenComplete((area, failure) -> {
            if (failure != null) {
                ModdedIrisLog.error("Could not load the ground for structure {}", key, failure);
                onServer(runtime, () -> IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STRUCTURE_COMMANDS_GROUND_NOT_LOADED, MessageArgument.untrusted("key", key))));
                return;
            }
            PreparedStructure.prepare(data, structure, origin, new ModdedObjectPlacer(level, engine), level.minHeight(), level.maxHeight() - 1,
                            (x, z, turn, task) -> onServer(runtime, task), area::include)
                    .whenCompleteAsync((prepared, planning) -> {
                        try (area) {
                            Throwable failed = planning != null || new NativeEditWorld(level).current() ? planning
                                    : new IllegalStateException("The dimension was removed meanwhile");
                            if (failed != null) {
                                ModdedIrisLog.error("Could not place structure {}", key, failed);
                                IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STRUCTURE_COMMANDS_PLACE_FAILED, MessageArgument.untrusted("key", key)));
                                return;
                            }
                            writePrepared(source, engine, prepared, key, owner);
                        }
                    }, task -> onServer(runtime, task));
        });
        return 1;
    }

    /** Drops the task when the server is stopping: it would run on the calling thread, which must not touch the world. */
    private static boolean onServer(NativePregenRuntime runtime, Runnable task) {
        if (!runtime.isRunning()) {
            return false;
        }
        runtime.execute(task);
        return true;
    }

    private static void writePrepared(NativeCommandSource source, Engine engine, PreparedStructure prepared, String key, UUID owner) {
        if (prepared.refusal() != null) {
            refused(source, key, prepared.refusal());
            return;
        }
        ModdedObjectPlacer placer = new ModdedObjectPlacer(source.world(), engine);
        List<PlacedStructurePiece> pieces = prepared.pieces();
        IrisPosition placed = prepared.position();
        try {
            prepared.write(placer);
        } catch (Throwable e) {
            ModdedIrisLog.error("Iris structure place failed for {}", key, e);
            ModdedObjectUndo.record(owner, placer.undoSnapshot());
            IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STRUCTURE_COMMANDS_PLACE_FAILED_PARTIAL_CHANGES_RECORDED_UNDO, MessageArgument.untrusted("value", e.getClass().getSimpleName())));
            return;
        }
        if (pieces.isEmpty()) {
            IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STRUCTURE_COMMANDS_STRUCTURE_ASSEMBLED_0_PIECES, MessageArgument.untrusted("key", key)));
            return;
        }
        ModdedObjectUndo.record(owner, placer.undoSnapshot());
        IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STRUCTURE_COMMANDS_PLACED_PIECES,
                MessageArgument.untrusted("key", key), MessageArgument.untrusted("value", pieces.size()),
                MessageArgument.untrusted("value2", placer.writes()), MessageArgument.untrusted("tileNote", ModdedObjectCommands.tileNote(placer)),
                MessageArgument.untrusted("x", placed.getX()), MessageArgument.untrusted("y", placed.getY()), MessageArgument.untrusted("z", placed.getZ())));
    }

    private static CompletableFuture<Suggestions> suggestIrisStructureKeys(CommandContext<NativeCommandSource> context, SuggestionsBuilder builder) {
        ModdedCommandFeedback.tab(context.getSource());
        try {
            Engine engine = IrisModdedCommands.engineFor(context.getSource().world());
            if (engine != null && engine.getData().getStructureLoader() != null) {
                return NativeCommandRegistration.suggest(engine.getData().getStructureLoader().getPossibleKeys(), builder);
            }
        } catch (Throwable ignored) {
        }
        return builder.buildFuture();
    }
}
