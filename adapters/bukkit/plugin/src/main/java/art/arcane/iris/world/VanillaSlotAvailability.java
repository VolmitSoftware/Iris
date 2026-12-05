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

import art.arcane.iris.Iris;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.ExactWorldSlotPathPolicy.SlotKind;
import art.arcane.iris.world.task.Scheduler;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Whether the server allows the vanilla Nether and End, read once on the main thread and reused by staging. */
final class VanillaSlotAvailability {
    private static final long RESOLUTION_TIMEOUT_SECONDS = 30L;
    private static volatile VanillaLevelContext vanillaLevelContext;

    private VanillaSlotAvailability() {
    }

    /**
     * Captures vanilla-slot availability on the main thread at startup so staging never blocks
     * on a main-thread hop while holding the manager monitor. The context is stable for the
     * process lifetime because slot replacements only commit across a restart.
     */
    static void capture() {
        try {
            vanillaLevelContext = new VanillaLevelContext(
                    Iris.instance.getServer().getAllowNether(),
                    Iris.instance.getServer().getAllowEnd()
            );
        } catch (Exception failure) {
            IrisLogging.reportError("Could not capture vanilla-slot availability at startup;"
                    + " world replacement staging will resolve it on demand.", failure);
        }
    }

    static void requireEnabled(SlotKind slotKind) throws IOException {
        if (slotKind != SlotKind.VANILLA_NETHER && slotKind != SlotKind.VANILLA_END) {
            return;
        }
        VanillaLevelContext context = vanillaLevelContext;
        if (context == null) {
            context = resolveVanillaLevelContext();
            vanillaLevelContext = context;
        }
        ReplacementSlotRules.requireVanillaSlotEnabled(slotKind, context.allowNether(), context.allowEnd());
    }

    private static VanillaLevelContext resolveVanillaLevelContext() throws IOException {
        CompletableFuture<VanillaLevelContext> contextFuture = Scheduler.supplyOnServerThread(() -> new VanillaLevelContext(
                Iris.instance.getServer().getAllowNether(),
                Iris.instance.getServer().getAllowEnd()
        ));
        if (contextFuture == null) {
            throw new IOException("Could not schedule vanilla-slot availability resolution.");
        }
        try {
            return contextFuture.get(RESOLUTION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IOException("Vanilla-slot availability resolution was interrupted.", failure);
        } catch (ExecutionException | TimeoutException failure) {
            throw new IOException("Could not resolve vanilla-slot availability.", failure);
        }
    }

    private record VanillaLevelContext(boolean allowNether, boolean allowEnd) {
    }
}
