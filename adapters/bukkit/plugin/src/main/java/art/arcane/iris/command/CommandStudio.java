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

import art.arcane.iris.Iris;
import art.arcane.iris.studio.editor.BukkitStudioOperator;
import art.arcane.iris.studio.editor.BukkitServerContent;
import art.arcane.iris.studio.editor.BukkitStudios;
import art.arcane.iris.studio.editor.StudioPairing;
import art.arcane.iris.studio.workspace.IrisProject;
import art.arcane.iris.localization.RuntimeUiMessages;
import art.arcane.iris.platform.bukkit.BoardSVC;
import art.arcane.iris.studio.StudioSVC;
import art.arcane.iris.world.IrisToolbelt;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.world.entity.IrisEntity;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.command.handlers.DimensionHandler;
import art.arcane.iris.command.specialhandlers.NullableDimensionHandler;
import art.arcane.volmlib.util.director.DirectorOrigin;
import art.arcane.volmlib.util.director.annotations.Director;
import art.arcane.volmlib.util.director.annotations.Param;
import art.arcane.iris.localization.C;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.world.task.J;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.UUID;

import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.BukkitCommandMessages;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.volmlib.util.localization.LanguageAudience;
import art.arcane.iris.localization.BukkitCommandMessagesExtended;
@Director(name = "studio", aliases = {"std", "s"}, description = "Studio Commands", descriptionKey = "iris.director.commandstudio.director.studio_commands")
public class CommandStudio implements DirectorExecutor {
    @Director(name = "regen", aliases = {"rg"}, description = "Delete and regenerate nearby chunks in place using Iris generation", descriptionKey = "iris.director.commanddeveloper.director.delete_regenerate_nearby_chunks_place_using_iris_generation", origin = DirectorOrigin.PLAYER)
    public void regen(
            @Param(name = "radius", description = "The radius of nearby chunks", descriptionKey = "iris.director.commanddeveloper.param.radius_nearby_chunks", defaultValue = "5")
            int radius
    ) {
        CommandDeveloper.regenerate(player(), sender(), radius, false);
    }

    @Director(name = "regen-stop", description = "Stop regeneration in this world",
            descriptionKey = "iris.runtime.chunk_job.regen.stop", origin = DirectorOrigin.PLAYER)
    public void stopRegeneration() {
        CommandDeveloper.regenerate(player(), sender(), 0, true);
    }

    private static final StudioPairing STUDIO_LINK = new StudioPairing(new BukkitStudios(), new BukkitServerContent());
    //private CommandDeepSearch deepSearch;

    @Director(description = "Open a new studio world", descriptionKey = "iris.director.commandstudio.director.open_new_studio_world", aliases = "o", sync = true)
    public void open(
            @Param(description = "The dimension pack to open a studio for", descriptionKey = "iris.director.commandstudio.param.dimension_pack_open_studio", aliases = "dim", customHandler = DimensionHandler.class)
            IrisDimension dimension,
            @Param(defaultValue = "1337", description = "The seed to generate the studio with", descriptionKey = "iris.director.commandstudio.param.seed_generate_studio_with", aliases = "s")
            long seed,
            @Param(defaultValue = "false", description = "Attempt to open Studio before a required registry restart", aliases = "f")
            boolean force) {
        sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STUDIO_OPENING_STUDIO_PACK_SEED, MessageArgument.untrusted("value", dimension.getName()), MessageArgument.untrusted("seed", seed)));
        Iris.service(StudioSVC.class).open(sender(), seed, dimension.getLoadKey(), force);
    }

    @Director(description = "Close an open studio project", descriptionKey = "iris.director.commandstudio.director.close_open_studio_project", aliases = {"x"}, sync = true)
    public void close() {
        VolmitSender commandSender = sender();
        if (!Iris.service(StudioSVC.class).isProjectOpen()) {
            commandSender.sendMessage(IrisLanguage.text(BukkitCommandMessages.COMMAND_STUDIO_NO_OPEN_STUDIO_PROJECTS));
            return;
        }

        commandSender.sendMessage(IrisLanguage.text(BukkitCommandMessages.COMMAND_STUDIO_CLOSING_STUDIO));
        Iris.service(StudioSVC.class).close().whenComplete((result, throwable) -> J.s(() -> {
            if (throwable != null) {
                commandSender.sendMessage(IrisLanguage.text(BukkitCommandMessages.COMMAND_STUDIO_STUDIO_CLOSE_FAILED, MessageArgument.untrusted("value", String.valueOf(throwable.getMessage()))));
                return;
            }

            if (result != null && result.failureCause() != null) {
                commandSender.sendMessage(IrisLanguage.text(BukkitCommandMessages.COMMAND_STUDIO_STUDIO_CLOSE_FAILED_2, MessageArgument.untrusted("value", String.valueOf(result.failureCause().getMessage()))));
                return;
            }

            if (result != null && result.startupCleanupQueued()) {
                commandSender.sendMessage(IrisLanguage.text(BukkitCommandMessages.COMMAND_STUDIO_STUDIO_CLOSED_REMAINING_WORLD_FAMILY_CLEANUP_WAS_QUEUED_STARTUP_FALLBACK));
                return;
            }

            commandSender.sendMessage(IrisLanguage.text(BukkitCommandMessages.COMMAND_STUDIO_STUDIO_CLOSED));
        }));
    }

    @Director(description = "Hotload the active Studio pack", descriptionKey = "iris.director.commandstudio.director.hotload_active_studio_pack", aliases = {"refresh"}, origin = DirectorOrigin.BOTH)
    public void hotload() {
        VolmitSender commandSender = sender();
        IrisProject project = Iris.service(StudioSVC.class).getActiveProject();
        PlatformChunkGenerator generator = project == null ? null : project.getActiveProvider();
        if (generator == null) {
            commandSender.sendMessage(IrisLanguage.text(BukkitCommandMessages.COMMAND_STUDIO_NO_OPEN_STUDIO_PROJECTS));
            return;
        }

        UUID audience = LanguageAudience.current();
        commandSender.sendMessage(IrisLanguage.text(BukkitCommandMessages.COMMAND_STUDIO_HOTLOADING));
        generator.hotloadAsync().whenComplete((ignored, failure) ->
                LanguageAudience.run(audience, () -> {
                    sendHotloadResult(commandSender, failure);
                    if (failure == null && generator.getEngine() != null) {
                        var pending = generator.getEngine().getStudioRestartRequirement();
                        if (pending.isPending()) commandSender.sendMessage(IrisLanguage.text(
                                RuntimeUiMessages.STUDIO_RESTART_NEEDED,
                                MessageArgument.untrusted("value", String.join(", ", pending.biomes()))));
                    }
                }));
    }

    @Director(description = "Toggle your Studio debug scoreboard", descriptionKey = "iris.director.commandstudio.director.toggle_your_studio_debug_scoreboard", aliases = {"board", "sidebar", "sb"}, origin = DirectorOrigin.PLAYER)
    public void scoreboard() {
        Player target = player();
        VolmitSender commandSender = sender();
        if (!J.runEntity(target, () -> {
            PlatformChunkGenerator generator = IrisToolbelt.access(target.getWorld());
            if (generator == null || !generator.isStudio()) {
                commandSender.sendMessage(IrisLanguage.text(BukkitCommandMessages.COMMAND_STUDIO_YOU_MUST_BE_STUDIO_WORLD_TOGGLE_DEBUG_SCOREBOARD));
                return;
            }

            boolean visible = Iris.service(BoardSVC.class).toggle(target);
            commandSender.sendMessage(IrisLanguage.text(BukkitCommandMessages.COMMAND_STUDIO_STUDIO_DEBUG_SCOREBOARD, MessageArgument.trusted("value", visible ? C.GREEN : C.YELLOW), MessageArgument.trusted("value2", IrisLanguage.text(visible ? RuntimeUiMessages.STATUS_ENABLED : RuntimeUiMessages.STATUS_DISABLED))));
        })) {
            commandSender.sendMessage(IrisLanguage.text(BukkitCommandMessages.COMMAND_STUDIO_COULD_NOT_UPDATE_STUDIO_DEBUG_SCOREBOARD_RIGHT_NOW));
        }
    }

    @Director(description = "Create a new studio project", descriptionKey = "iris.director.commandstudio.director.create_new_studio_project", aliases = "+")
    public void create(
            @Param(description = "The name of this new Iris Project.", descriptionKey = "iris.director.commandstudio.param.name_this_new_iris_project", defaultValue = "studio")
            String name,
            @Param(
                    description = "Copy the contents of an existing project in your packs folder and use it as a template in this new project.", descriptionKey = "iris.director.commandstudio.param.copy_contents_existing_project_your_packs_folder_use_it_as_template_this",
                    defaultValue = "null",
                    contextual = true,
                    contextualOverride = true,
                    customHandler = NullableDimensionHandler.class
            )
            IrisDimension template) {
        if (template != null) {
            Iris.service(StudioSVC.class).create(sender(), name, template);
        } else {
            Iris.service(StudioSVC.class).create(sender(), name);
        }
    }

    @Director(description = "Get the version of a pack", descriptionKey = "iris.director.commandstudio.director.get_version_pack")
    public void version(
            @Param(defaultValue = "default", description = "The dimension get the version of", descriptionKey = "iris.director.commandstudio.param.dimension_get_version", aliases = "dim", contextual = true, contextualOverride = true, customHandler = DimensionHandler.class)
            IrisDimension dimension
    ) {
        sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STUDIO_PACK_HAS_VERSION, MessageArgument.untrusted("value", dimension.getName()), MessageArgument.untrusted("value2", dimension.getVersion())));
    }

    @Director(description = "Pair an installed authoring pack with the local Iris Studio editor", sync = true)
    public void editor(
            @Param(name = "pack", description = "Pack folder in Iris/packs", defaultValue = "overworld") String pack,
            @Param(name = "stop", description = "Close the current link", defaultValue = "false") boolean stop,
            @Param(name = "apply", description = "Allow reviewed writes to a pack no running world uses", defaultValue = "false") boolean apply,
            @Param(name = "pregen", description = "Allow pausing and cancelling pregeneration", defaultValue = "false") boolean pregen,
            @Param(name = "launch", description = "Local console shortcut: manual, web or desktop", defaultValue = "manual") String launch
    ) {
        VolmitSender user = sender();
        boolean console = user.getS() instanceof org.bukkit.command.ConsoleCommandSender;
        if (!console && !(user.isPlayer() && user.hasPermission("iris.all"))) {
            user.sendMessage("Use the local console or a player with iris.all.");
            return;
        }
        STUDIO_LINK.run(new BukkitStudioOperator(user, console),
                new StudioPairing.Request(pack, stop, apply, pregen, launch));
        Iris.instance.closeOnStop(STUDIO_LINK::close);
    }

    private void sendHotloadResult(VolmitSender commandSender, Throwable failure) {
        if (failure != null) {
            Iris.reportError(failure);
            commandSender.sendMessage(IrisLanguage.text(BukkitCommandMessages.COMMAND_STUDIO_HOTLOAD_FAILED,
                    MessageArgument.untrusted("value", String.valueOf(failure.getMessage()))));
            return;
        }
        commandSender.sendMessage(IrisLanguage.text(BukkitCommandMessages.COMMAND_STUDIO_HOTLOADED));
    }

    @Director(description = "Spawn an Iris entity", descriptionKey = "iris.director.commandstudio.director.spawn_iris_entity", aliases = "summon", origin = DirectorOrigin.PLAYER)
    public void spawn(
            @Param(description = "The entity to spawn", descriptionKey = "iris.director.commandstudio.param.entity_spawn")
            IrisEntity entity,
            @Param(description = "The location to spawn the entity at", descriptionKey = "iris.director.commandstudio.param.location_spawn_entity_at", contextual = true, contextualOverride = true)
            Vector location
    ) {
        VolmitSender commandSender = sender();
        Engine spawnEngine = engine();

        if (!IrisToolbelt.isIrisWorld(player().getWorld())) {
            commandSender.sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STUDIO_YOU_HAVE_BE_IRIS_WORLD_SPAWN_ENTITIES_PROPERLY_TRYING_SPAWN));
        }

        // Entity creation must run on the thread owning the destination chunk.
        Location at = new Location(world(), location.getX(), location.getY(), location.getZ());
        if (!J.runAt(at, () -> entity.spawn(spawnEngine, at))) {
            Iris.warn("Could not schedule the entity spawn at " + at.getBlockX() + ", " + at.getBlockY() + ", " + at.getBlockZ() + ".");
        }
    }

    @Director(description = "Teleport to the active studio world", descriptionKey = "iris.director.commandstudio.director.teleport_active_studio_world", aliases = "stp", origin = DirectorOrigin.PLAYER, sync = true)
    public void tpstudio() {
        StudioSVC studioService = Iris.service(StudioSVC.class);
        if (!studioService.isProjectOpen()) {
            sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STUDIO_NO_STUDIO_WORLD_IS_OPEN));
            return;
        }

        if (IrisToolbelt.isIrisWorld(world()) && engine().isStudio()) {
            sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STUDIO_YOU_ARE_ALREADY_STUDIO_WORLD));
            return;
        }

        sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STUDIO_SENDING_YOU_STUDIO_WORLD));
        Player player = player();
        studioService.teleportToActiveProject(player)
                .whenComplete((teleported, failure) -> {
                    if (failure != null) {
                        Iris.reportError("Studio teleport failed for player \"" + player.getName() + "\".", failure);
                        return;
                    }
                });
    }
}
