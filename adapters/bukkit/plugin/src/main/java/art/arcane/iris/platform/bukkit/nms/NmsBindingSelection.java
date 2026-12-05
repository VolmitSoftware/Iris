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

package art.arcane.iris.platform.bukkit.nms;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.platform.bukkit.nms.v1X.NMSBinding1X;
import art.arcane.iris.spi.IrisLogging;

/**
 * Chooses the NMS binding the plugin installs: the native binding, or the fallback when native support is turned off
 * in the settings.
 */
public final class NmsBindingSelection {
    private NmsBindingSelection() {
    }

    public static INMSBinding select() {
        boolean disableNms = IrisSettings.get().getGeneral().isDisableNMS();
        if (disableNms) {
            IrisLogging.debug("Craftbukkit BUKKIT <-> " + NMSBinding1X.class.getSimpleName() + " Successfully Bound");
            IrisLogging.warn("NMS support is disabled. Iris world creation is unavailable until general.disableNMS=false.");
            return new NMSBinding1X();
        }
        return new BukkitBinding();
    }
}
