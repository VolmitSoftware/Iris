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

package art.arcane.iris.structure.nativegen;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;

import java.util.Objects;

/** The placed-feature settings of an engine. Both platform generators ask here, so their passes cannot drift. */
public final class NativeFeatureGenerationPolicy {
    private static final IrisImportedFeatureControl DEFAULT = new IrisImportedFeatureControl();

    private NativeFeatureGenerationPolicy() {
    }

    /** An explicit {@code "importedFeatures": null} in the dimension file counts as a missing block. */
    public static IrisImportedFeatureControl control(Engine engine) {
        Engine activeEngine = Objects.requireNonNull(engine, "Native feature policy requires an engine");
        IrisDimension dimension = Objects.requireNonNull(activeEngine.getDimension(),
                "Native feature policy requires a bound dimension");
        IrisImportedFeatureControl control = dimension.getImportedFeatures();
        return control == null ? DEFAULT : control;
    }
}
