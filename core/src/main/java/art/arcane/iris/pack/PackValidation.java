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

package art.arcane.iris.pack;

import java.io.File;

/**
 * Validates packs against the running platform and names the platform context a validation is good for. A
 * published validation only matches while the context it was made under is still the current one.
 */
public interface PackValidation {
    PackValidation LIVE = new PackValidation() {
        @Override
        public PackValidationResult validate(File packFolder) {
            return PackValidator.validate(packFolder);
        }

        @Override
        public String contextFingerprint() {
            return PackValidationCache.contextFingerprint();
        }
    };

    PackValidationResult validate(File packFolder);

    String contextFingerprint();
}
