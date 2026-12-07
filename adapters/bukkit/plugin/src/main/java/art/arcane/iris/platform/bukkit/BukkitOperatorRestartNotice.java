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

package art.arcane.iris.platform.bukkit;

import art.arcane.iris.localization.BukkitRuntimeMessages;
import art.arcane.iris.platform.bukkit.plugin.VolmitPlugin;
import art.arcane.iris.localization.ChatReport;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.pack.datapack.InstalledDatapackVerifier;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/** Warns every operator online that new custom biomes only work after a restart. */
public final class BukkitOperatorRestartNotice implements InstalledDatapackVerifier.RestartNotice {
    @Override
    public void announceToOperators() {
        for (Player i : Bukkit.getOnlinePlayers()) {
            if (i.isOp() || i.hasPermission("iris.all")) {
                VolmitSender sender = new VolmitSender(i, VolmitPlugin.hosted().getTag());
                sender.sendReport(ChatReport.of(ChatReport.Tone.WARNING,
                                IrisLanguage.text(BukkitRuntimeMessages.SERVER_CONFIGURATOR_THERE_ARE_SOME_IRIS_PACKS_THAT_HAVE_CUSTOM_BIOMES_THEM))
                        .hint(IrisLanguage.text(BukkitRuntimeMessages.SERVER_CONFIGURATOR_YOU_NEED_RESTART_YOUR_SERVER_USE_THESE_PACKS), null)
                        .build());
            }
        }
    }
}
