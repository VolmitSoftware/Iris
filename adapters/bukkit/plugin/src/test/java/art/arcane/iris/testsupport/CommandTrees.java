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

package art.arcane.iris.testsupport;

import art.arcane.iris.Iris;
import art.arcane.iris.platform.bukkit.BukkitWorldGenerator;
import art.arcane.iris.command.CommandDatapack;
import art.arcane.iris.command.CommandDebug;
import art.arcane.iris.command.CommandDeveloper;
import art.arcane.iris.command.CommandEdit;
import art.arcane.iris.command.CommandFind;
import art.arcane.iris.command.CommandIris;
import art.arcane.iris.command.CommandJigsaw;
import art.arcane.iris.command.CommandJigsawAdopt;
import art.arcane.iris.command.CommandObject;
import art.arcane.iris.command.CommandPack;
import art.arcane.iris.command.CommandPregen;
import art.arcane.iris.command.CommandStructure;
import art.arcane.iris.command.CommandStudio;
import art.arcane.iris.command.CommandWhat;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.runtime.IrisEngineService;
import art.arcane.iris.integration.ExternalDataService;
import art.arcane.iris.integration.MultiverseCoreLink;
import art.arcane.iris.pack.PackValidation;
import art.arcane.iris.pack.datapack.DatapackIngestService;
import art.arcane.iris.pack.datapack.DatapackServices;
import art.arcane.iris.pack.datapack.InstalledDatapackVerifier;
import art.arcane.iris.pack.datapack.IrisDatapackInstaller;
import art.arcane.iris.pack.datapack.LoadedDatapackRuntime;
import art.arcane.iris.pack.datapack.ServerRestart;
import art.arcane.iris.platform.bukkit.BoardService;
import art.arcane.iris.platform.generation.EngineBukkitOps;
import art.arcane.iris.studio.StudioService;
import art.arcane.iris.studio.object.ObjectService;
import art.arcane.iris.world.GeneratedWorlds;
import art.arcane.iris.world.WorldCreationServices;
import art.arcane.iris.world.WorldEvacuation;
import art.arcane.iris.world.runtime.WorldDeletionQueue;
import art.arcane.iris.world.runtime.WorldRuntimeControlAccess;

import java.util.List;

import static org.mockito.Mockito.mock;

public final class CommandTrees {
    private static final Iris PLUGIN = mock(Iris.class);
    private static final GeneratedWorlds NO_STUDIO_WORLDS = new GeneratedWorlds(() -> null);

    private CommandTrees() {
    }

    public static CommandIris root() {
        return root(PLUGIN);
    }

    public static CommandIris root(Iris plugin) {
        return root(plugin, new EngineBukkitOps(new FakeScheduler()));
    }

    public static CommandIris root(Iris plugin, EngineBukkitOps engineOps) {
        return new CommandIris(new CommandIris.Subcommands(
                new CommandStudio(mock(StudioService.class), mock(BoardService.class), new FakeScheduler(), IrisSettings::new,
                        new CommandEdit(mock(StudioService.class)), NO_STUDIO_WORLDS, List::of),
                new CommandPregen(),
                new CommandObject(mock(StudioService.class), mock(ObjectService.class), mock(ExternalDataService.class), new FakeScheduler(), plugin),
                new CommandStructure(new FakeScheduler(), mock(ObjectService.class), mock(ExternalDataService.class), NO_STUDIO_WORLDS, List::of),
                new CommandJigsaw(mock(StudioService.class), new FakeScheduler(), new CommandJigsawAdopt(new FakeScheduler())),
                new CommandWhat(new FakeScheduler(), NO_STUDIO_WORLDS, () -> null),
                new CommandEdit(mock(StudioService.class)),
                new CommandDeveloper(mock(IrisEngineService.class), worldCreation(), new FakeScheduler(), NO_STUDIO_WORLDS, plugin),
                new CommandPack(PackValidation.LIVE, mock(StudioService.class), NO_STUDIO_WORLDS, plugin),
                new CommandFind(mock(DatapackIngestService.class), new FakeScheduler(), engineOps),
                new CommandDatapack(mock(DatapackIngestService.class), new FakeScheduler()),
                new CommandDebug(IrisSettings::new, plugin)
        ), mock(StudioService.class), worldCreation(), new FakeScheduler(), IrisSettings::new, NO_STUDIO_WORLDS,
                mock(WorldEvacuation.class));
    }

    private static WorldCreationServices worldCreation() {
        return new WorldCreationServices(datapacks(), mock(MultiverseCoreLink.class), mock(WorldRuntimeControlAccess.class),
                mock(WorldDeletionQueue.class), mock(BukkitWorldGenerator.Factory.class));
    }

    private static DatapackServices datapacks() {
        return new DatapackServices(mock(LoadedDatapackRuntime.class), mock(ServerRestart.class),
                mock(IrisDatapackInstaller.class), mock(InstalledDatapackVerifier.class), mock(DatapackIngestService.class));
    }
}
