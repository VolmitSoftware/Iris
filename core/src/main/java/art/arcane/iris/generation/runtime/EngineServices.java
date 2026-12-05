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

package art.arcane.iris.generation.runtime;

import art.arcane.iris.platform.protocol.IrisProtocolServer;
import art.arcane.iris.generation.cache.PreservationRegistry;

/**
 * The adapter-provided collaborators an engine works with.
 * <p>
 * Adapters install these during startup and withdraw them at shutdown, and an engine can outlive either edge, so an
 * implementation answers what is installed at the moment it is asked. The {@code OrNull} lookups serve the paths
 * that must keep going once a collaborator has been withdrawn; the others throw when it is missing.
 */
public interface EngineServices {
    EnginePlatformHooks platformHooks();

    EnginePlatformHooks platformHooksOrNull();

    EngineEffectsProvider effectsProvider();

    EngineWorldManagerProvider worldManagerProvider();

    PreservationRegistry preservation();

    PreservationRegistry preservationOrNull();

    EngineComponentCleanup componentCleanupOrNull();

    IrisProtocolServer protocolServerOrNull();
}
