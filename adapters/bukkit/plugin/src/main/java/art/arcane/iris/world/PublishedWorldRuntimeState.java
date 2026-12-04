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

package art.arcane.iris.world;

import art.arcane.iris.world.ExactWorldSlotPathPolicy.SlotKind;
import art.arcane.iris.world.lifecycle.WorldReplacementJournal.Transaction;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.volmlib.util.bukkit.WorldIdentity;
import org.bukkit.World;
import java.io.IOException;
import java.util.Objects;

/** What a replaced world actually loaded with, compared against its replacement journal before commit. */
record PublishedWorldRuntimeState(
        WorldSlotKey worldKey,
        boolean irisWorld,
        long seed,
        World.Environment bukkitEnvironment,
        String dimension,
        IrisEnvironment dimensionEnvironment
) {
    PublishedWorldRuntimeState {
        Objects.requireNonNull(worldKey, "worldKey");
        Objects.requireNonNull(bukkitEnvironment, "bukkitEnvironment");
    }

    static PublishedWorldRuntimeState capture(World world) {
        World requiredWorld = Objects.requireNonNull(world, "world");
        WorldSlotKey worldKey = ReplacementSlotRules.toWorldSlotKey(WorldIdentity.key(requiredWorld));
        boolean irisWorld = IrisToolbelt.isIrisWorld(requiredWorld);
        long seed = requiredWorld.getSeed();
        World.Environment bukkitEnvironment = requiredWorld.getEnvironment();
        PlatformChunkGenerator generator = irisWorld ? IrisToolbelt.access(requiredWorld) : null;
        String dimension = null;
        IrisEnvironment dimensionEnvironment = null;
        if (generator != null) {
            IrisDimension runtimeDimension = generator.getTarget().getDimension();
            dimension = runtimeDimension.getLoadKey();
            dimensionEnvironment = runtimeDimension.getEnvironment();
        }
        return new PublishedWorldRuntimeState(
                worldKey,
                irisWorld,
                seed,
                bukkitEnvironment,
                dimension,
                dimensionEnvironment
        );
    }

    static void validate(
            PublishedWorldRuntimeState runtimeState,
            Transaction transaction,
            SlotKind slotKind
    ) throws IOException {
        PublishedWorldRuntimeState requiredRuntimeState = Objects.requireNonNull(runtimeState, "runtimeState");
        Transaction requiredTransaction = Objects.requireNonNull(transaction, "transaction");
        SlotKind requiredSlotKind = Objects.requireNonNull(slotKind, "slotKind");
        if (!requiredTransaction.worldKey().equals(requiredRuntimeState.worldKey())) {
            throw new IOException("Loaded world identity does not match the replacement journal.");
        }
        if (!requiredRuntimeState.irisWorld()) {
            throw new IOException("The replaced world did not load with an Iris generator.");
        }
        if (requiredRuntimeState.seed() != requiredTransaction.seed()) {
            throw new IOException("The replaced world loaded with an unexpected seed.");
        }
        World.Environment expectedEnvironment = ReplacementSlotRules.expectedEnvironment(requiredTransaction.worldKey());
        if (expectedEnvironment != null && requiredRuntimeState.bukkitEnvironment() != expectedEnvironment) {
            throw new IOException("The replaced world loaded with an unexpected environment.");
        }
        if (requiredRuntimeState.dimension() == null
                || requiredRuntimeState.dimensionEnvironment() == null
                || !requiredTransaction.dimension().equals(requiredRuntimeState.dimension())) {
            throw new IOException("The replaced world loaded an unexpected Iris dimension.");
        }
        ReplacementSlotRules.requireCompatibleEnvironment(requiredSlotKind, requiredRuntimeState.dimensionEnvironment());
    }
}
