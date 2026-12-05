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

package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.geometry.WorldHeights;

import art.arcane.volmlib.nativelib.terrain.NativeWorld;

import java.util.concurrent.CompletableFuture;

/** The world an engine generates into and the platform services it runs with. */
public interface EngineWorldAccess extends WorldHeights {
    EngineTarget getTarget();

    EnginePlatformHooks getPlatformHooks();

    EngineEnvironment getEnvironment();

    EngineWorldManager getWorldManager();

    boolean isStudio();

    int getCacheID();

    CompletableFuture<Long> getHash32();

    default IrisWorld getWorld() {
        return getTarget().getWorld();
    }

    /** The platform world this engine writes into; a missing binding fails as "{@code needer} a bound ... world". */
    default NativeWorld requirePlatformWorld(String needer) {
        IrisWorld world = getWorld();
        if (world == null) {
            throw new IllegalStateException(needer + " a bound Iris world");
        }
        if (world.platformWorld() == null) {
            throw new IllegalStateException(needer + " a bound platform world");
        }
        return world.platformWorld();
    }

    @Override
    default int getMaxHeight() {
        return getTarget().getWorld().maxHeight();
    }

    @Override
    default int getMinHeight() {
        return getTarget().getWorld().minHeight();
    }

    default void setMinHeight(int min) {
        getTarget().getWorld().minHeight(min);
    }

    @Override
    default int getHeight() {
        return getWorld().getHeight();
    }

    default MultiBurst burst() {
        return getTarget().getBurster();
    }
}
