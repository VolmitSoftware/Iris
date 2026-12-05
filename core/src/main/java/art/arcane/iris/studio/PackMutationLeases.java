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

package art.arcane.iris.studio;

import art.arcane.iris.localization.FeedbackSink;
import art.arcane.iris.localization.ChatReport;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.PackDownloadMessages;
import art.arcane.iris.spi.TaskBoundary;
import art.arcane.iris.world.lifecycle.LifecycleOperationCoordinator;

import java.util.Locale;
import java.util.Optional;

/** Takes the pack-mutation lease for a Studio pack operation, telling the sender when another operation holds it. */
public final class PackMutationLeases {
    private PackMutationLeases() {
    }

    static Optional<LifecycleOperationCoordinator.Lease> acquire(
            FeedbackSink sender,
            LifecycleOperationCoordinator.OperationKind operationKind,
            String target
    ) {
        try {
            return Optional.of(LifecycleOperationCoordinator.get().acquire(
                    LifecycleOperationCoordinator.Domain.PACK_MUTATION,
                    operationKind,
                    target
            ));
        } catch (LifecycleOperationCoordinator.BusyException busy) {
            sender.sendMessage(ChatReport.Tone.WARNING.paint(busyMessage(busy.currentOperation())));
            return Optional.empty();
        }
    }

    static void release(LifecycleOperationCoordinator.Lease lease) {
        TaskBoundary.run("Lifecycle idle callback failed after a studio pack operation.", lease::close);
    }

    public static String busyMessage(LifecycleOperationCoordinator.ActiveOperation operation) {
        if (operation.domain() == LifecycleOperationCoordinator.Domain.PACK_MUTATION
                && operation.kind() == LifecycleOperationCoordinator.OperationKind.PACK_DOWNLOAD) {
            return IrisLanguage.plain(PackDownloadMessages.IN_PROGRESS);
        }
        return "Iris pack changes are busy with " + operation.kind().name().toLowerCase(Locale.ROOT)
                + " for '" + operation.target() + "'. Try again when it completes.";
    }
}
