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

package art.arcane.iris.platform;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.runtime.EngineComponentCleanup;
import art.arcane.iris.generation.runtime.EngineEffectsProvider;
import art.arcane.iris.generation.runtime.EngineEnvironment;
import art.arcane.iris.generation.runtime.EnginePlatformHooks;
import art.arcane.iris.generation.runtime.EngineServices;
import art.arcane.iris.generation.runtime.EngineWorldManagerProvider;
import art.arcane.iris.generation.cache.PreservationRegistry;
import art.arcane.iris.pack.loading.PackEnvironment;
import art.arcane.iris.platform.protocol.IrisProtocolServer;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;

/**
 * The engine environment of a running adapter: the process-wide settings, platform binding and service registry,
 * each read at the moment the engine asks.
 */
public final class LiveEngineEnvironment {
    private LiveEngineEnvironment() {
    }

    public static EngineEnvironment create() {
        return new EngineEnvironment(IrisSettings::get, IrisPlatforms.live(), new RegisteredServices());
    }

    public static PackEnvironment packEnvironment() {
        EngineEnvironment environment = create();
        return new PackEnvironment(environment.settings(), environment.platform(), environment.services()::preservationOrNull);
    }

    private static final class RegisteredServices implements EngineServices {
        @Override
        public EnginePlatformHooks platformHooks() {
            return IrisServices.get(EnginePlatformHooks.class);
        }

        @Override
        public EnginePlatformHooks platformHooksOrNull() {
            return IrisServices.getOrNull(EnginePlatformHooks.class);
        }

        @Override
        public EngineEffectsProvider effectsProvider() {
            return IrisServices.get(EngineEffectsProvider.class);
        }

        @Override
        public EngineWorldManagerProvider worldManagerProvider() {
            return IrisServices.get(EngineWorldManagerProvider.class);
        }

        @Override
        public PreservationRegistry preservation() {
            return IrisServices.get(PreservationRegistry.class);
        }

        @Override
        public PreservationRegistry preservationOrNull() {
            return IrisServices.getOrNull(PreservationRegistry.class);
        }

        @Override
        public EngineComponentCleanup componentCleanupOrNull() {
            return IrisServices.getOrNull(EngineComponentCleanup.class);
        }

        @Override
        public IrisProtocolServer protocolServerOrNull() {
            return IrisServices.getOrNull(IrisProtocolServer.class);
        }
    }
}
