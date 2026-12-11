/*
 * Iris is a World Generator for Minecraft Bukkit Servers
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

package art.arcane.iris.studio.map;

import art.arcane.iris.generation.runtime.EnginePlatformHooks;
import art.arcane.iris.spi.IrisServices;

import java.nio.file.Path;
import java.util.List;

/**
 * What players' clients see of the server's blocks: a plugin may send its blocks as vanilla states and give those
 * states the plugin block's look in its resource pack. The studio draws blocks the same way.
 */
public final class ClientLooks {
    private ClientLooks() {
    }

    /** The state to draw a block as, such as the vanilla state a plugin's block is sent to clients as. */
    public static String blockState(String blockState) {
        EnginePlatformHooks hooks = IrisServices.getOrNull(EnginePlatformHooks.class);
        return hooks == null ? blockState : hooks.clientBlockState(blockState);
    }

    /** The plugins' resource packs, a pack listed earlier drawn over the later ones and all of them over the client's. */
    static List<Path> resourcePacks() {
        EnginePlatformHooks hooks = IrisServices.getOrNull(EnginePlatformHooks.class);
        return hooks == null ? List.of() : hooks.clientResourcePacks();
    }
}
