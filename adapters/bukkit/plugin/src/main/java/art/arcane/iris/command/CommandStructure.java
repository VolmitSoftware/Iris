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

import art.arcane.iris.command.specialhandlers.IrisStructureHandler;
import art.arcane.iris.Iris;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.StructureIndexService;
import art.arcane.iris.studio.object.ObjectSVC;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.structure.placement.IrisStructureLocator;
import art.arcane.iris.structure.nativegen.NativeStructureGenerationPolicy;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.iris.structure.placement.PreparedStructure;
import art.arcane.iris.IrisRuntime;
import art.arcane.iris.platform.bukkit.chunk.LoadedArea;
import art.arcane.iris.structure.placement.StructureReachability;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.structure.nativegen.IrisNativeStructureDecision;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.layout.LayoutAttempt;
import art.arcane.iris.structure.layout.LayoutBounds;
import art.arcane.iris.structure.layout.LayoutPlacer;
import art.arcane.iris.structure.layout.LayoutRefusal;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.structure.nativegen.NativeStructureGenerationStatus;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.iris.localization.C;
import art.arcane.volmlib.util.director.DirectorOrigin;
import art.arcane.volmlib.util.director.annotations.Director;
import art.arcane.volmlib.util.director.annotations.Param;
import art.arcane.iris.world.IrisToolbelt;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.world.task.J;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.generator.structure.Structure;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Function;

import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.BukkitCommandMessages;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.iris.localization.BukkitCommandMessagesExtended;
@Director(name = "structure", aliases = {"struct", "str"}, description = "Iris structure tools (index, info, place)", descriptionKey = "iris.director.commandstructure.director.iris_structure_tools_index_info_place")
public class CommandStructure implements DirectorExecutor {
    private static final long VERIFY_SEARCH_MILLIS = 10_000L;
    private static final int GROUND_CHUNKS_PER_TICK = 4;

    @Director(description = "Regenerate structure-index.json listing all vanilla, datapack & iris structures", descriptionKey = "iris.director.commandstructure.director.regenerate_structure_index_json_listing_all_vanilla_datapack_iris_structures", aliases = {"ls"}, origin = DirectorOrigin.BOTH)
    public void list(
            @Param(description = "The dimension whose pack to index", descriptionKey = "iris.director.commandstructure.param.dimension_whose_pack_index", aliases = "dim")
            IrisDimension dimension
    ) {
        IrisData data = dimension.getLoader();
        if (data == null) {
            sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STRUCTURE_COULD_NOT_RESOLVE_PACK_DIMENSION, MessageArgument.untrusted("value", dimension.getLoadKey())));
            return;
        }
        File file = StructureIndexService.write(data);
        sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STRUCTURE_WROTE_STRUCTURE_INDEX, MessageArgument.untrusted("value", file.getPath())));
    }

    @Director(description = "Verify native structure eligibility and locate Iris-placed structures without running blocking native searches.", descriptionKey = "iris.director.commandstructure.director.verify_native_structure_eligibility_locate_iris_placed_structures_without_running_blocking_native", aliases = {"locateall"}, origin = DirectorOrigin.BOTH, sync = true)
    public void verify(
            @Param(description = "The dimension to verify", descriptionKey = "iris.director.commandstructure.param.dimension_verify", aliases = "dim")
            IrisDimension dimension,
            @Param(description = "Search radius in chunks around the origin (larger is much slower)", descriptionKey = "iris.director.commandstructure.param.search_radius_chunks_around_origin_larger_is_much_slower", defaultValue = "48")
            int radius
    ) {
        World world = resolveIrisWorld(dimension);
        if (world == null) {
            sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STRUCTURE_NO_LOADED_IRIS_WORLD_FOUND_JOIN_CREATE_ONE_FIRST_SEARCH, MessageArgument.untrusted("value", dimension.getLoadKey())));
            return;
        }
        boolean senderIsPlayer = sender() != null && sender().isPlayer();
        Location center = senderIsPlayer && player().getWorld() == world
                ? player().getLocation()
                : world.getSpawnLocation();
        int searchRadius = Math.max(1, Math.min(radius, 1000));
        PlatformChunkGenerator access = IrisToolbelt.access(world);
        Engine engine = access == null ? null : access.getEngine();
        if (engine == null) {
            sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STRUCTURE_SELECTED_IRIS_WORLD_HAS_NO_ACTIVE_GENERATOR_ENGINE));
            return;
        }
        KList<String> structureKeys = new KList<>();
        Registry<Structure> structureRegistry = Bukkit.getRegistry(Structure.class);
        if (structureRegistry != null) {
            for (Structure structure : structureRegistry) {
                NamespacedKey key = structureRegistry.getKey(structure);
                if (key != null) {
                    structureKeys.add(key.toString());
                }
            }
        }
        for (String placedKey : IrisStructureLocator.placedKeys(engine)) {
            if (!structureKeys.contains(placedKey)) {
                structureKeys.add(placedKey);
            }
        }
        VolmitSender commandSender = sender();
        Player target = senderIsPlayer ? player() : null;
        commandSender.sendMessage(IrisLanguage.text(BukkitCommandMessages.COMMAND_STRUCTURE_VERIFYING_STRUCTURES_FROM_WITHIN_CHUNKS, MessageArgument.untrusted("value", world.getName()), MessageArgument.untrusted("value2", center.getBlockX()), MessageArgument.untrusted("value3", center.getBlockZ()), MessageArgument.untrusted("searchRadius", searchRadius)));
        int centerX = center.getBlockX();
        int centerZ = center.getBlockZ();
        J.a(() -> runVerification(engine, structureKeys, centerX, centerZ, searchRadius, commandSender, target));
    }

    private void runVerification(Engine engine, KList<String> structureKeys, int centerX, int centerZ,
                                 int searchRadius, VolmitSender commandSender, Player target) {
        KList<String> messages = new KList<>();
        Map<String, IrisNativeStructureDecision> decisions = new HashMap<>(structureKeys.size());
        boolean requiresNativeReachability = false;
        for (String keyName : structureKeys) {
            IrisNativeStructureDecision decision = NativeStructureGenerationPolicy.resolve(engine, keyName, false);
            decisions.put(keyName, decision);
            requiresNativeReachability |= !IrisStructureLocator.isPlaced(engine, keyName)
                    && decision.generate();
        }
        Set<String> reachable = Set.of();
        if (requiresNativeReachability) {
            try {
                reachable = StructureReachability.reachableKeys(engine);
            } catch (Throwable error) {
                messages.add(C.RED + "Structure verification could not resolve native biome reachability.");
                sendVerificationMessages(commandSender, target, messages);
                Iris.reportError("Could not resolve native structure biome reachability for verification.", error);
                return;
            }
        }
        int located = 0;
        int nativeEligible = 0;
        int disabled = 0;
        int unreachable = 0;
        int searchLimited = 0;
        int errors = 0;
        for (String keyName : structureKeys) {
            IrisNativeStructureDecision decision = decisions.get(keyName);
            if (IrisStructureLocator.isPlaced(engine, keyName)) {
                try {
                    IrisStructureLocator.LocateResult result =
                            IrisStructureLocator.locate(engine, keyName, centerX, centerZ, searchRadius,
                                    (chunkX, chunkZ) -> true, VERIFY_SEARCH_MILLIS);
                    if (result.status() == IrisStructureLocator.LocateStatus.SEARCH_LIMIT_REACHED) {
                        searchLimited++;
                        messages.add(C.YELLOW + "[iris-search-limit] " + C.WHITE + keyName + C.YELLOW
                                + ": the search ended before it had covered the whole radius");
                        continue;
                    }
                    if (!result.found()) {
                        messages.add(C.YELLOW + "[iris-not-found] " + C.WHITE + keyName);
                        continue;
                    }
                    located++;
                    messages.add(C.AQUA + "[iris-planned] " + C.WHITE + keyName + C.GREEN + " @ "
                            + result.originX() + "," + result.baseY() + "," + result.originZ());
                } catch (Throwable error) {
                    errors++;
                    messages.add(C.RED + "[error] " + C.WHITE + keyName + C.RED + ": "
                            + error.getClass().getSimpleName());
                    Iris.reportError("Could not verify Iris-placed structure '" + keyName + "'.", error);
                }
                continue;
            }
            if (!decision.generate()) {
                disabled++;
                messages.add(C.GRAY + "[disabled] " + C.WHITE + keyName);
                continue;
            }
            if (!reachable.contains(keyName.toLowerCase(Locale.ROOT))) {
                unreachable++;
                String missing = StructureReachability.named(StructureReachability.missingBiomeKeys(engine, keyName));
                messages.add(C.YELLOW + "[unreachable] " + C.WHITE + keyName
                        + (missing.isEmpty() ? "" : C.YELLOW + " needs " + missing));
                continue;
            }
            nativeEligible++;
            messages.add(C.GREEN + "[native-eligible] " + C.WHITE + keyName);
        }
        messages.add(C.GREEN + "Structure verify: " + C.WHITE + located + C.GREEN + " Iris placement plans found, "
                + C.WHITE + nativeEligible + C.GREEN + " native structures eligible, "
                + C.WHITE + disabled + C.GREEN + " disabled by policy, "
                + C.WHITE + unreachable + C.GREEN + " biome-unreachable, "
                + C.WHITE + searchLimited + C.GREEN + " density searches safety-limited, "
                + C.WHITE + errors + C.GREEN + " errors. Native eligibility is checked without running blocking live locates.");
        sendVerificationMessages(commandSender, target, messages);
    }

    private void sendVerificationMessages(VolmitSender commandSender, Player target,
                                          KList<String> messages) {
        Runnable send = () -> {
            for (String message : messages) {
                commandSender.sendMessage(message);
            }
        };
        if (target != null) {
            J.runEntity(target, send);
        } else {
            J.s(send);
        }
    }

    private World resolveIrisWorld(IrisDimension dimension) {
        if (sender() != null && sender().isPlayer() && IrisToolbelt.isIrisWorld(player().getWorld())) {
            PlatformChunkGenerator playerGenerator = IrisToolbelt.access(player().getWorld());
            if (matchesDimension(playerGenerator, dimension.getLoadKey())) {
                return player().getWorld();
            }
        }
        for (World w : Bukkit.getWorlds()) {
            if (!IrisToolbelt.isIrisWorld(w)) {
                continue;
            }
            PlatformChunkGenerator gen = IrisToolbelt.access(w);
            if (matchesDimension(gen, dimension.getLoadKey())) {
                return w;
            }
        }
        return null;
    }

    static boolean matchesDimension(PlatformChunkGenerator generator, String dimensionKey) {
        return dimensionKey != null
                && generator != null
                && generator.getEngine() != null
                && generator.getEngine().getDimension() != null
                && dimensionKey.equals(generator.getEngine().getDimension().getLoadKey());
    }

    @Director(description = "Show how many pieces an Iris structure has and how large it is", descriptionKey = "iris.director.commandstructure.director.show_how_many_pieces_iris_structure_has_how_large_it_is", origin = DirectorOrigin.BOTH)
    public void info(
            @Param(description = "The dimension whose pack holds the structure", descriptionKey = "iris.director.commandstructure.param.dimension_whose_pack_holds_structure", aliases = "dim")
            IrisDimension dimension,
            @Param(description = "The iris structure key to inspect", descriptionKey = "iris.director.commandstructure.param.iris_structure_key_inspect", customHandler = IrisStructureHandler.class)
            String structure
    ) {
        IrisData data = dimension.getLoader();
        if (data == null) {
            sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STRUCTURE_COULD_NOT_RESOLVE_PACK_DIMENSION_4, MessageArgument.untrusted("value", dimension.getLoadKey())));
            return;
        }
        IrisStructure s = data.load(IrisStructure.class, structure, false);
        if (s == null) {
            sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STRUCTURE_NO_IRIS_STRUCTURE_THIS_PACK, MessageArgument.untrusted("structure", structure)));
            return;
        }
        LayoutAttempt attempt = LayoutPlacer.sample(data, s, 1234);
        if (attempt.site() == null) {
            sendRefusal(sender(), structure, attempt.refusal());
            return;
        }
        LayoutBounds bounds = attempt.site().plan().bounds();
        sendFootprint(structure, attempt.site().plan().pieces().size(), bounds.width(), bounds.depth());
    }

    private static void sendRefusal(VolmitSender commandSender, String structure, LayoutRefusal refusal) {
        commandSender.sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STRUCTURE_STRUCTURE_DOES_NOT_FIT_HERE, MessageArgument.untrusted("structure", structure), MessageArgument.untrusted("reason", refusal.text())));
    }

    private void sendFootprint(String structure, int pieces, int width, int depth) {
        sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STRUCTURE_STRUCTURE_PIECES_FOOTPRINT_X_BLOCKS_SAMPLE_SEED_1234, MessageArgument.untrusted("structure", structure), MessageArgument.untrusted("value", pieces), MessageArgument.untrusted("value2", width), MessageArgument.untrusted("value3", depth)));
    }

    @Director(description = "Assemble and place an iris structure at your location (studio testing)", descriptionKey = "iris.director.commandstructure.director.assemble_place_iris_structure_at_your_location_studio_testing", aliases = {"p"}, origin = DirectorOrigin.PLAYER, sync = true)
    public void place(
            @Param(description = "The dimension whose pack holds the structure", descriptionKey = "iris.director.commandstructure.param.dimension_whose_pack_holds_structure_2", aliases = "dim")
            IrisDimension dimension,
            @Param(description = "The iris structure key to place", descriptionKey = "iris.director.commandstructure.param.iris_structure_key_place", customHandler = IrisStructureHandler.class)
            String structure
    ) {
        IrisData data = dimension.getLoader();
        if (data == null) {
            sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STRUCTURE_COULD_NOT_RESOLVE_PACK_DIMENSION_5, MessageArgument.untrusted("value", dimension.getLoadKey())));
            return;
        }
        IrisStructure s = data.load(IrisStructure.class, structure, false);
        if (s == null) {
            sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STRUCTURE_NO_IRIS_STRUCTURE_THIS_PACK_2, MessageArgument.untrusted("structure", structure)));
            return;
        }
        Location at = player().getLocation();
        World world = at.getWorld();
        int chunkX = at.getBlockX() >> 4;
        int chunkZ = at.getBlockZ() >> 4;
        VolmitSender commandSender = sender();
        commandSender.sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STRUCTURE_LOADING_GROUND, MessageArgument.untrusted("structure", structure)));
        IrisPosition origin = new IrisPosition(at.getBlockX(), at.getBlockY(), at.getBlockZ());
        LoadedArea.load(IrisRuntime.require().tickets().getHolder(world), chunkX, chunkZ, s.getMaxSizeChunks(), () -> engineOf(world)).whenComplete((area, failure) -> {
            if (failure != null) {
                Iris.reportError("Could not load the ground for structure '" + structure + "'.", failure);
                commandSender.sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STRUCTURE_GROUND_NOT_LOADED, MessageArgument.untrusted("structure", structure)));
                return;
            }
            PreparedStructure.prepare(data, s, origin, CommandObject.createPlacer(world, new HashMap<>(), engineOf(world)),
                            world.getMinHeight(), world.getMaxHeight() - 1,
                            (x, z, turn, task) -> J.runRegion(world, x, z, task, turn / GROUND_CHUNKS_PER_TICK),
                            (x, z) -> area.holds(x, z) ? CompletableFuture.completedFuture(null) : include(area, world, x, z))
                    .whenComplete((prepared, planning) -> {
                        if (planning != null) {
                            area.close();
                            reportFailedPlace(structure, commandSender, planning);
                            return;
                        }
                        if (!J.runRegion(world, chunkX, chunkZ, () -> {
                            try (area) {
                                writePrepared(prepared, structure, world, commandSender);
                            }
                        })) {
                            area.close();
                            reportFailedPlace(structure, commandSender, new RejectedExecutionException("The world or the plugin is closing"));
                        }
                    });
        });
    }

    private static Engine engineOf(World world) {
        PlatformChunkGenerator generator = IrisToolbelt.access(world);
        return generator == null ? null : generator.getEngine();
    }

    /** Spigot loads chunks on the main thread only. */
    private static CompletableFuture<Void> include(LoadedArea area, World world, int chunkX, int chunkZ) {
        return CompletableFuture.supplyAsync(() -> area.include(chunkX, chunkZ), task -> {
            if (!J.runRegion(world, chunkX, chunkZ, task)) {
                throw new RejectedExecutionException("Chunk " + chunkX + ", " + chunkZ + " can not be loaded now");
            }
        }).thenCompose(Function.identity());
    }

    private static void reportFailedPlace(String structure, VolmitSender commandSender, Throwable failure) {
        Iris.reportError("Could not place structure '" + structure + "'.", failure);
        commandSender.sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STRUCTURE_PLACE_FAILED, MessageArgument.untrusted("structure", structure)));
    }

    private static void writePrepared(PreparedStructure prepared, String structure, World world, VolmitSender commandSender) {
        if (Bukkit.getWorld(world.getUID()) != world) {
            reportFailedPlace(structure, commandSender, new IllegalStateException("The world was closed meanwhile"));
            return;
        }
        if (prepared.refusal() != null) {
            sendRefusal(commandSender, structure, prepared.refusal());
            return;
        }
        List<PlacedStructurePiece> pieces = prepared.pieces();
        IrisPosition placed = prepared.position();
        Map<Block, BlockData> future = new HashMap<>();
        try {
            prepared.write(CommandObject.createPlacer(world, future, engineOf(world)));
        } catch (Throwable failure) {
            J.runGlobal(() -> Iris.service(ObjectSVC.class).addChanges(future));
            reportFailedPlace(structure, commandSender, failure);
            return;
        }
        if (pieces.isEmpty()) {
            commandSender.sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STRUCTURE_STRUCTURE_ASSEMBLED_0_PIECES, MessageArgument.untrusted("structure", structure)));
            return;
        }
        J.runGlobal(() -> Iris.service(ObjectSVC.class).addChanges(future));
        int blockChanges = 0;
        for (Map.Entry<Block, BlockData> entry : future.entrySet()) {
            if (!entry.getKey().getBlockData().equals(entry.getValue())) {
                blockChanges++;
            }
        }
        if (blockChanges == 0) {
            commandSender.sendMessage(IrisLanguage.text(
                    BukkitCommandMessagesExtended.COMMAND_STRUCTURE_PLACEMENT_CHANGED_NO_BLOCKS,
                    MessageArgument.untrusted("structure", structure),
                    MessageArgument.untrusted("value", pieces.size())));
            return;
        }
        commandSender.sendMessage(IrisLanguage.text(
                BukkitCommandMessagesExtended.COMMAND_STRUCTURE_PLACED_PIECES,
                MessageArgument.untrusted("structure", structure),
                MessageArgument.untrusted("value", pieces.size()),
                MessageArgument.untrusted("value2", blockChanges),
                MessageArgument.untrusted("x", placed.getX()),
                MessageArgument.untrusted("y", placed.getY()),
                MessageArgument.untrusted("z", placed.getZ())));
    }

}
