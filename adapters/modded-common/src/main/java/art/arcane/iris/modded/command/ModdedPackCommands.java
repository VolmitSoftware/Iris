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

import art.arcane.iris.modded.ModdedStartup;

import art.arcane.iris.modded.ModdedIrisLog;
import art.arcane.iris.pack.validation.PackCompatReport;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.pack.PackDirectoryResolver;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.pack.PackCommandSyntax;
import art.arcane.iris.localization.RuntimeUiMessages;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.pack.PackValidator;
import art.arcane.iris.modded.ModdedEngineBootstrap;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandSource;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandRegistration;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.modded.localization.ModdedCommandMessages;
import art.arcane.volmlib.util.localization.MessageArgument;
public final class ModdedPackCommands {
    private static final Predicate<NativeCommandSource> GATE = NativeCommandRegistration.GAMEMASTERS;

    private ModdedPackCommands() {
    }

    public static LiteralArgumentBuilder<NativeCommandSource> tree(String name) {
        LiteralArgumentBuilder<NativeCommandSource> root = NativeCommandRegistration.literal(name).requires(GATE);

        root.executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> ModdedCommandHelp.send(context.getSource(), name)));

        root.then(NativeCommandRegistration.literal("validate")
                .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> validate(context.getSource(), null)))
                .then(NativeCommandRegistration.argument("pack", NativeCommandRegistration.word()).suggests(IrisModdedCommands.PACK_NAMES)
                        .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> validate(context.getSource(), NativeCommandRegistration.getString(context, "pack"))))));
        root.then(NativeCommandRegistration.literal("v")
                .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> validate(context.getSource(), null)))
                .then(NativeCommandRegistration.argument("pack", NativeCommandRegistration.word()).suggests(IrisModdedCommands.PACK_NAMES)
                        .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> validate(context.getSource(), NativeCommandRegistration.getString(context, "pack"))))));

        root.then(NativeCommandRegistration.literal("status")
                .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> status(context.getSource(), null)))
                .then(NativeCommandRegistration.argument("pack", NativeCommandRegistration.word()).suggests(IrisModdedCommands.PACK_NAMES)
                        .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> status(context.getSource(), NativeCommandRegistration.getString(context, "pack"))))));
        root.then(NativeCommandRegistration.literal("s")
                .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> status(context.getSource(), null)))
                .then(NativeCommandRegistration.argument("pack", NativeCommandRegistration.word()).suggests(IrisModdedCommands.PACK_NAMES)
                        .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> status(context.getSource(), NativeCommandRegistration.getString(context, "pack"))))));

        root.then(NativeCommandRegistration.literal("compat")
                .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> compat(context.getSource(), null)))
                .then(NativeCommandRegistration.argument("pack", NativeCommandRegistration.word()).suggests(IrisModdedCommands.PACK_NAMES)
                        .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> compat(context.getSource(), NativeCommandRegistration.getString(context, "pack"))))));
        root.then(NativeCommandRegistration.literal("cp")
                .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> compat(context.getSource(), null)))
                .then(NativeCommandRegistration.argument("pack", NativeCommandRegistration.word()).suggests(IrisModdedCommands.PACK_NAMES)
                        .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> compat(context.getSource(), NativeCommandRegistration.getString(context, "pack"))))));

        return root;
    }

    public static File packsRoot() {
        return IrisPlatforms.get().packsFolderNoCreate();
    }

    private static int validate(NativeCommandSource source, String pack) {
        File packsRoot = packsRoot();
        if (!packsRoot.isDirectory()) {
            IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_PACK_COMMANDS_PACKS_FOLDER_NOT_FOUND, MessageArgument.untrusted("value", packsRoot.getAbsolutePath())));
            return 0;
        }

        List<File> targets = new ArrayList<>();
        if (pack == null || pack.isBlank()) {
            List<File> dirs = PackDirectoryResolver.listVisiblePackDirectories(packsRoot);
            if (dirs.isEmpty()) {
                IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_PACK_COMMANDS_NO_PACKS_VALIDATE_UNDER, MessageArgument.untrusted("value", packsRoot.getAbsolutePath())));
                return 0;
            }
            targets.addAll(dirs);
        } else {
            File target = PackDirectoryResolver.resolveExisting(packsRoot, pack);
            if (target == null) {
                IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_PACK_COMMANDS_PACK_NOT_FOUND_UNDER, MessageArgument.untrusted("pack", pack), MessageArgument.untrusted("value", packsRoot.getAbsolutePath())));
                return 0;
            }
            targets.add(target);
        }

        IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_PACK_COMMANDS_VALIDATING_PACK_S, MessageArgument.untrusted("value", targets.size())));
        Thread thread = new Thread(() -> {
            int broken = 0;
            for (File target : targets) {
                try {
                    PackValidationResult result = PackValidator.withAdvice(target, ModdedStartup.validatePack(target));
                    if (!result.isLoadable()) {
                        broken++;
                    }
                    source.execute(() -> report(source, result));
                } catch (Throwable e) {
                    ModdedIrisLog.error("Iris pack validation failed for {}", target.getName(), e);
                    source.execute(() -> IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_PACK_COMMANDS_VALIDATION_FAILED, MessageArgument.untrusted("value", target.getName()), MessageArgument.untrusted("value2", String.valueOf(e.getMessage())))));
                    broken++;
                }
            }
            int brokenTotal = broken;
            source.execute(() -> IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_PACK_COMMANDS_VALIDATION_COMPLETE_BROKEN_PACKS, MessageArgument.untrusted("brokenTotal", brokenTotal), MessageArgument.untrusted("value", targets.size()))));
        }, "Iris Pack Validator");
        thread.setDaemon(true);
        thread.start();
        return 1;
    }

    private static int status(NativeCommandSource source, String pack) {
        if (pack == null || pack.isBlank()) {
            Map<String, PackValidationResult> snapshot = PackValidationRegistry.snapshot();
            if (snapshot.isEmpty()) {
                IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_PACK_COMMANDS_NO_VALIDATION_RESULTS_RECORDED_RUN_IRIS_PACK_VALIDATE_FIRST));
                return 0;
            }
            for (Map.Entry<String, PackValidationResult> entry : snapshot.entrySet()) {
                PackValidationResult result = entry.getValue();
                String tag = result.isLoadable() ? "OK" : "BROKEN";
                IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_PACK_COMMANDS_BLOCKING_WARNINGS, MessageArgument.untrusted("tag", tag), MessageArgument.untrusted("value", entry.getKey()), MessageArgument.untrusted("value2", result.getBlockingErrors().size()), MessageArgument.untrusted("value3", result.getWarnings().size())));
            }
            return 1;
        }
        PackValidationResult result = PackValidationRegistry.get(pack);
        if (result == null) {
            IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_PACK_COMMANDS_NO_VALIDATION_RESULT_RUN_IRIS_PACK_VALIDATE, MessageArgument.untrusted("pack", pack), MessageArgument.untrusted("pack2", pack)));
            return 0;
        }
        report(source, result);
        return 1;
    }

    private static int compat(NativeCommandSource source, String pack) {
        if (pack == null || pack.isBlank()) {
            Map<String, PackValidationResult> snapshot = PackValidationRegistry.snapshot();
            if (snapshot.isEmpty()) {
                IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_PACK_COMMANDS_NO_VALIDATION_RESULTS_RECORDED_RUN_IRIS_PACK_VALIDATE_FIRST));
                return 0;
            }
            for (Map.Entry<String, PackValidationResult> entry : snapshot.entrySet()) {
                for (String line : compatOutput(entry.getKey(), entry.getValue())) {
                    IrisModdedCommands.ok(source, line);
                }
            }
            return 1;
        }
        PackValidationResult result = PackValidationRegistry.get(pack);
        for (String line : compatOutput(pack, result)) {
            if (result == null) {
                IrisModdedCommands.fail(source, line);
            } else {
                IrisModdedCommands.ok(source, line);
            }
        }
        return result == null ? 0 : 1;
    }

    /**
     * The compat listing for one pack, straight from the persisted validation so no pack is reloaded. Every key is
     * printed with every subject; the boot listing is the capped form of the same data.
     */
    static List<String> compatOutput(String pack, PackValidationResult result) {
        List<String> lines = new ArrayList<>();
        if (result == null) {
            lines.add(IrisLanguage.plain(
                    ModdedCommandMessages.MODDED_PACK_COMMANDS_NO_VALIDATION_RESULT_RUN_IRIS_PACK_VALIDATE,
                    MessageArgument.untrusted("pack", pack),
                    MessageArgument.untrusted("pack2", pack)));
            return lines;
        }
        String version = compatVersion(result);
        if (result.getCompatFindings().isEmpty()) {
            lines.add(IrisLanguage.plain(
                    ModdedCommandMessages.MODDED_PACK_COMMANDS_COMPAT_NONE,
                    MessageArgument.untrusted("pack", pack),
                    MessageArgument.untrusted("version", version)));
            return lines;
        }
        lines.add(IrisLanguage.plain(
                ModdedCommandMessages.MODDED_PACK_COMMANDS_COMPAT_HEADER,
                MessageArgument.untrusted("pack", pack),
                MessageArgument.untrusted("version", version)));
        for (String line : PackCompatReport.of(result.getCompatFindings()).keyLines(0)) {
            lines.add(IrisLanguage.plain(
                    ModdedCommandMessages.MODDED_PACK_COMMANDS_MESSAGE_2,
                    MessageArgument.untrusted("value", line)));
        }
        lines.add(IrisLanguage.plain(ModdedCommandMessages.MODDED_PACK_COMMANDS_COMPAT_REMEDY));
        return lines;
    }

    /** The live Minecraft version, falling back to the one the validation ran against. */
    static String compatVersion(PackValidationResult result) {
        if (IrisPlatforms.isBound()) {
            String live = IrisPlatforms.get().minecraftVersion();
            if (live != null && !live.isBlank()) {
                return live;
            }
        }
        String persisted = result.getMinecraftVersion();
        return persisted == null || persisted.isBlank() ? "unknown" : persisted;
    }

    static void actions(NativeCommandSource source, String pack) {
        PackCommandSyntax syntax = PackCommandSyntax.POSITIONAL;
        for (String action : List.of(syntax.validate(pack), syntax.compat(pack))) {
            IrisModdedCommands.ok(source, ModdedCommandFeedback.button(action, action, action, false));
        }
    }

    private static void report(NativeCommandSource source, PackValidationResult result) {
        if (result.isLoadable()) {
            IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_PACK_COMMANDS_PACK_IS_LOADABLE_WARNINGS, MessageArgument.untrusted("value", result.getPackName()), MessageArgument.untrusted("value2", result.getWarnings().size())));
        } else {
            IrisModdedCommands.fail(source, IrisLanguage.plain(RuntimeUiMessages.PACK_COUNTS,
                    MessageArgument.untrusted("pack", result.getPackName()),
                    MessageArgument.trusted("errors", result.getBlockingErrors().size()),
                    MessageArgument.trusted("warnings", result.getWarnings().size())));
            actions(source, result.getPackName());
            for (String reason : result.getBlockingErrors()) {
                IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_PACK_COMMANDS_MESSAGE, MessageArgument.untrusted("reason", reason)));
            }
        }
        int warningMax = Math.min(10, result.getWarnings().size());
        for (int i = 0; i < warningMax; i++) {
            IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_PACK_COMMANDS_MESSAGE_2, MessageArgument.untrusted("value", result.getWarnings().get(i))));
        }
        if (result.getWarnings().size() > warningMax) {
            IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_PACK_COMMANDS_MORE_WARNING_S, MessageArgument.untrusted("value", (result.getWarnings().size() - warningMax))));
        }
    }
}
