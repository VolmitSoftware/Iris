/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.command;

import art.arcane.iris.command.specialhandlers.PackFolderHandler;
import art.arcane.iris.pack.PackFingerprints;

import art.arcane.iris.Iris;
import art.arcane.iris.pack.validation.PackCompatReport;
import art.arcane.iris.pack.PackDirectoryResolver;
import art.arcane.iris.pack.PackValidationCache;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.localization.ChatReport;
import art.arcane.iris.pack.PackValidator;
import art.arcane.iris.studio.StudioSVC;
import art.arcane.iris.world.IrisToolbelt;
import art.arcane.iris.world.lifecycle.LifecycleOperationCoordinator;
import art.arcane.iris.localization.C;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.platform.bukkit.plugin.PackActions;
import art.arcane.iris.integration.ExternalDataSVC;
import art.arcane.iris.spi.IrisServices;
import art.arcane.volmlib.util.director.annotations.Director;
import art.arcane.volmlib.util.director.annotations.Param;
import art.arcane.volmlib.util.localization.TextKey;

import art.arcane.iris.spi.IrisPlatforms;
import org.bukkit.World;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import art.arcane.iris.localization.IrisLanguage;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.iris.localization.BukkitRuntimeMessages;
@Director(name = "pack", aliases = {"pk"}, description = "Pack validation and maintenance", descriptionKey = "iris.director.commandpack.director.pack_validation_maintenance")
public class CommandPack implements DirectorExecutor {
    @Director(name = "update-world", description = "Stage an installed pack for a world and request a clean restart", descriptionKey = "iris.director.commanddeveloper.director.stage_world_generation_update")
    public void updateWorld(
            @Param(description = "The world to update", descriptionKey = "iris.director.commanddeveloper.param.world_update", contextual = true, contextualOverride = true)
            World world,
            @Param(description = "The installed dimension to use", descriptionKey = "iris.director.commanddeveloper.param.pack_install_into_world", contextual = true, contextualOverride = true, aliases = "dimension")
            IrisDimension pack,
            @Param(description = "Confirm that the complete world has been backed up", descriptionKey = "iris.director.commanddeveloper.param.make_sure_make_backup_read_warnings_first", defaultValue = "false", aliases = "c")
            boolean confirm
    ) {
        stageWorldUpdate(sender(), world, pack, confirm);
    }

    static void stageWorldUpdate(VolmitSender sender, World world, IrisDimension pack, boolean confirm) {
        if (!IrisToolbelt.isIrisWorld(world) || IrisToolbelt.isIrisStudioWorld(world)) {
            sender.sendMessage(IrisLanguage.text(BukkitRuntimeMessages.COMMAND_PACK_UPDATE_WORLD_REQUIRES_PERSISTENT_WORLD));
            return;
        }
        if (!confirm) {
            sender.sendMessage(IrisLanguage.text(
                    BukkitRuntimeMessages.COMMAND_DEVELOPER_UPDATE_WORLD_WARNING,
                    MessageArgument.untrusted("world", world.getName()),
                    MessageArgument.untrusted("pack", pack.getLoadKey())
            ));
            return;
        }
        try (LifecycleOperationCoordinator.Lease lease = LifecycleOperationCoordinator.get().acquire(
                LifecycleOperationCoordinator.Domain.PACK_MUTATION,
                LifecycleOperationCoordinator.OperationKind.PACK_PUBLISH,
                world.getName()
        )) {
            Iris.service(StudioSVC.class).replaceIntoWorld(sender, pack, world.getWorldFolder(), world.getSeed());
        } catch (LifecycleOperationCoordinator.BusyException e) {
            sender.sendMessage(C.YELLOW + e.getMessage());
        }
    }

    /**
     * Director treats a blank defaultValue as "required", which made the all-packs branch
     * unreachable from chat. The "*" sentinel keeps the parameter genuinely optional; a blank
     * value (the documented "pack=" escape hatch) still means every pack.
     */
    static boolean wantsAllPacks(String pack) {
        return pack == null || pack.isBlank() || "*".equals(pack.trim());
    }

    @Director(description = "Validate a pack (or all packs) and re-publish results", descriptionKey = "iris.director.commandpack.director.validate_pack_all_packs_re_publish_results", aliases = {"v"})
    public void validate(
            @Param(description = "The pack folder name to validate; omit for every pack", descriptionKey = "iris.director.commandpack.param.pack_folder_name_validate_leave_empty_all", defaultValue = "*", customHandler = PackFolderHandler.class)
            String pack
    ) {
        VolmitSender s = sender();
        File packsRoot = Iris.instance.getDataFolder("packs");
        if (!packsRoot.isDirectory()) {
            s.sendMessage(IrisLanguage.text(BukkitRuntimeMessages.COMMAND_PACK_PACKS_FOLDER_NOT_FOUND));
            return;
        }

        if (wantsAllPacks(pack)) {
            List<File> dirs = PackDirectoryResolver.listVisiblePackDirectories(packsRoot);
            if (dirs.isEmpty()) {
                s.sendMessage(IrisLanguage.text(BukkitRuntimeMessages.COMMAND_PACK_NO_PACKS_VALIDATE));
                return;
            }
            int broken = 0;
            for (File dir : dirs) {
                PackValidationResult result = runValidate(s, dir);
                if (result != null && !result.isLoadable()) {
                    broken++;
                }
            }
            persistValidationCache(packsRoot);
            s.sendMessage(IrisLanguage.text(BukkitRuntimeMessages.COMMAND_PACK_VALIDATION_COMPLETE_BROKEN_PACKS, MessageArgument.untrusted("broken", String.valueOf(broken)), MessageArgument.untrusted("value", String.valueOf(dirs.size()))));
            return;
        }

        File target = PackDirectoryResolver.resolveExisting(packsRoot, pack);
        if (target == null) {
            s.sendMessage(IrisLanguage.text(BukkitRuntimeMessages.COMMAND_PACK_PACK_NOT_FOUND_UNDER_PACKS, MessageArgument.untrusted("pack", String.valueOf(pack))));
            return;
        }
        runValidate(s, target);
        persistValidationCache(packsRoot);
    }

    @Director(description = "Show cached validation status for a pack", descriptionKey = "iris.director.commandpack.director.show_cached_validation_status_pack", aliases = {"s"})
    public void status(
            @Param(description = "The pack folder name; omit for every pack", descriptionKey = "iris.director.commandpack.param.pack_folder_name", defaultValue = "*", customHandler = PackFolderHandler.class)
            String pack
    ) {
        VolmitSender s = sender();
        if (wantsAllPacks(pack)) {
            if (PackValidationRegistry.snapshot().isEmpty()) {
                s.sendMessage(IrisLanguage.text(BukkitRuntimeMessages.COMMAND_PACK_NO_VALIDATION_RESULTS_RECORDED_RUN_IRIS_PACK_VALIDATE_FIRST));
                return;
            }
            PackValidationRegistry.snapshot().forEach((name, result) -> {
                TextKey key = result.isLoadable()
                        ? BukkitRuntimeMessages.COMMAND_PACK_STATUS_OK
                        : BukkitRuntimeMessages.COMMAND_PACK_STATUS_BROKEN;
                s.sendMessage(IrisLanguage.text(
                        key,
                        MessageArgument.untrusted("pack", name),
                        MessageArgument.trusted("blocking", result.getBlockingErrors().size()),
                        MessageArgument.trusted("warnings", result.getWarnings().size())
                ));
            });
            return;
        }
        PackValidationResult result = PackValidationRegistry.get(pack);
        if (result == null) {
            s.sendMessage(IrisLanguage.text(BukkitRuntimeMessages.COMMAND_PACK_NO_VALIDATION_RESULT_RUN_IRIS_PACK_VALIDATE, MessageArgument.untrusted("pack", String.valueOf(pack)), MessageArgument.untrusted("pack2", String.valueOf(pack))));
            return;
        }
        reportResult(s, result);
    }

    @Director(description = "Show pack content that cannot generate on this Minecraft version", descriptionKey = "iris.director.commandpack.director.show_content_cannot_generate_this_minecraft_version", aliases = {"cp"})
    public void compat(
            @Param(description = "The pack folder name to report on; omit for every pack", descriptionKey = "iris.director.commandpack.param.pack_folder_name_compat", defaultValue = "*", customHandler = PackFolderHandler.class)
            String pack
    ) {
        VolmitSender s = sender();
        if (wantsAllPacks(pack)) {
            Map<String, PackValidationResult> snapshot = PackValidationRegistry.snapshot();
            if (snapshot.isEmpty()) {
                s.sendMessage(IrisLanguage.text(BukkitRuntimeMessages.COMMAND_PACK_NO_VALIDATION_RESULTS_RECORDED_RUN_IRIS_PACK_VALIDATE_FIRST));
                return;
            }
            for (Map.Entry<String, PackValidationResult> entry : snapshot.entrySet()) {
                for (String line : compatOutput(entry.getKey(), entry.getValue())) {
                    s.sendMessage(line);
                }
            }
            return;
        }
        for (String line : compatOutput(pack, PackValidationRegistry.get(pack))) {
            s.sendMessage(line);
        }
    }

    /**
     * The compat listing for one pack, straight from the persisted validation so no pack is reloaded. Every key is
     * printed with every subject; the boot listing is the capped form of the same data.
     */
    static List<String> compatOutput(String pack, PackValidationResult result) {
        List<String> lines = new ArrayList<>();
        if (result == null) {
            lines.add(IrisLanguage.text(
                    BukkitRuntimeMessages.COMMAND_PACK_NO_VALIDATION_RESULT_RUN_IRIS_PACK_VALIDATE,
                    MessageArgument.untrusted("pack", String.valueOf(pack)),
                    MessageArgument.untrusted("pack2", String.valueOf(pack))));
            return lines;
        }
        String version = compatVersion(result);
        if (result.getCompatFindings().isEmpty()) {
            lines.add(IrisLanguage.text(
                    BukkitRuntimeMessages.COMMAND_PACK_COMPAT_NONE,
                    MessageArgument.untrusted("pack", pack),
                    MessageArgument.untrusted("version", version)));
            return lines;
        }
        lines.add(IrisLanguage.text(
                BukkitRuntimeMessages.COMMAND_PACK_COMPAT_HEADER,
                MessageArgument.untrusted("pack", pack),
                MessageArgument.untrusted("version", version)));
        for (String line : PackCompatReport.of(result.getCompatFindings()).keyLines(0)) {
            lines.add(IrisLanguage.text(
                    BukkitRuntimeMessages.COMMAND_PACK_MESSAGE_2,
                    MessageArgument.untrusted("value", line)));
        }
        lines.add(IrisLanguage.text(BukkitRuntimeMessages.COMMAND_PACK_COMPAT_REMEDY));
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

    PackValidationResult runValidate(VolmitSender s, File packFolder) {
        PackValidationRegistry.ValidationTicket ticket =
                PackValidationRegistry.tryBeginValidation(packFolder.toPath());
        PackValidationResult result;
        String contentFingerprint = "";
        String contextFingerprint = "";
        try {
            if (ticket == null) {
                throw new IllegalStateException("Pack content is currently being changed.");
            }
            contentFingerprint = PackFingerprints.computePackTreeFingerprint(packFolder);
            contextFingerprint = PackValidationCache.contextFingerprint();
            result = PackValidator.validate(packFolder);
            if (!contentFingerprint.equals(PackFingerprints.computePackTreeFingerprint(packFolder))
                    || !contextFingerprint.equals(PackValidationCache.contextFingerprint())) {
                throw new IllegalStateException("Pack content or validation context changed during validation.");
            }
        } catch (Throwable e) {
            Iris.reportError("Pack validation failed for '" + packFolder.getName() + "'", e);
            String detail = e.getMessage() == null || e.getMessage().isBlank()
                    ? e.getClass().getSimpleName()
                    : e.getMessage();
            result = new PackValidationResult(
                    packFolder.getName(),
                    List.of("Pack validation failed with " + e.getClass().getSimpleName() + ": " + detail),
                    List.of(),
                    System.currentTimeMillis());
            contentFingerprint = "";
            contextFingerprint = "";
        }
        if (PackValidationRegistry.publishIfCurrent(ticket, result, contentFingerprint, contextFingerprint)) {
            PackValidationRegistry.publish(result);
            ExternalDataSVC external = IrisServices.getOrNull(ExternalDataSVC.class);
            if (external != null && (result.isLoadable() || !external.awaitsBlocksFor(result))) {
                external.providerWait().validated(result.getPackName());
            }
            result = PackValidator.withAdvice(packFolder, result);
        } else {
            result = new PackValidationResult(packFolder.getName(),
                    List.of("Pack content changed during validation."), List.of(), System.currentTimeMillis());
        }
        reportResult(s, result);
        return result;
    }

    private void persistValidationCache(File packsRoot) {
        try {
            String contextFingerprint = PackValidationCache.contextFingerprint();
            PackFingerprints.PackContentSnapshot snapshot = PackFingerprints.computePackContentSnapshot(packsRoot);
            List<File> packDirectories = PackDirectoryResolver.listVisiblePackDirectories(packsRoot);
            List<PackValidationResult> results = new ArrayList<>(packDirectories.size());
            for (File packDirectory : packDirectories) {
                PackValidationResult result = PackValidationRegistry.getMatching(
                        packDirectory.toPath(), snapshot.packContents().get(packDirectory.getName()));
                if (result == null) {
                    Iris.warn("Pack validation cache not written: \"" + packDirectory.getName()
                            + "\" has no validation matching its current content. Run /iris pack validate to refresh it.");
                    return;
                }
                results.add(result);
            }
            if (!snapshot.content().equals(PackFingerprints.computePackContentSnapshot(packsRoot).content())
                    || !contextFingerprint.equals(PackValidationCache.contextFingerprint())) {
                Iris.warn("Pack validation cache not written because pack content or validation context changed.");
                return;
            }
            for (int index = 0; index < packDirectories.size(); index++) {
                File packDirectory = packDirectories.get(index);
                if (PackValidationRegistry.getMatching(packDirectory.toPath(),
                        snapshot.packContents().get(packDirectory.getName())) != results.get(index)) {
                    Iris.warn("Pack validation cache not written because validation changed during persistence.");
                    return;
                }
            }
            PackValidationCache.save(
                    Iris.instance.getDataFile("cache", "pack-validation.json").toPath(),
                    snapshot.content(),
                    contextFingerprint,
                    results);
        } catch (IOException | RuntimeException e) {
            Iris.reportError("Could not persist refreshed pack-validation results", e);
        }
    }

    private void reportResult(VolmitSender s, PackValidationResult result) {
        s.sendMessageBasic(ChatReport.packSummary(result, s.isPlayer()));
        for (String reason : result.getBlockingErrors()) {
            s.sendMessageBasic(ChatReport.Tone.ERROR.line(reason, s.isPlayer()));
        }
        if (!result.isLoadable() || !result.getCompatFindings().isEmpty()) {
            PackActions.send(s, result.getPackName());
        }
        int wMax = Math.min(10, result.getWarnings().size());
        for (int i = 0; i < wMax; i++) {
            s.sendMessageBasic(ChatReport.Tone.WARNING.line(result.getWarnings().get(i), s.isPlayer()));
        }
        if (result.getWarnings().size() > wMax) {
            s.sendMessage(IrisLanguage.text(
                    BukkitRuntimeMessages.COMMAND_PACK_MORE_WARNING_S,
                    MessageArgument.trusted("count", result.getWarnings().size() - wMax)
            ));
        }
    }
}
