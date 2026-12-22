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

package art.arcane.iris.probe.studio;

import art.arcane.iris.generation.runtime.PreservationRegistry;
import art.arcane.iris.probe.InertPreservation;
import art.arcane.iris.probe.StubPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;

import java.nio.file.Path;

final class StudioPlatform {
    private StudioPlatform() {
    }

    static void bind(Path root) {
        StubPlatform.bindGenerationStateHandlers();
        StubPlatform.errorSink(Throwable::printStackTrace);
        IrisPlatforms.bind(new StubPlatform(root.resolve("platform").toFile()));
        IrisServices.register(PreservationRegistry.class, new InertPreservation());
    }

    static void unbind() {
        IrisPlatforms.unbind();
        IrisServices.remove(PreservationRegistry.class);
        StubPlatform.errorSink(null);
    }
}
