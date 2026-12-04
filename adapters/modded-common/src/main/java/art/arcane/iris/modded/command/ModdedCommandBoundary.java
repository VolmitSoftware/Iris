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

package art.arcane.iris.modded.command;

import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.spi.TaskBoundary;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandSource;
import art.arcane.volmlib.util.director.runtime.DirectorRuntimeMessages;
import art.arcane.volmlib.util.localization.LanguageAudience;
import art.arcane.volmlib.util.localization.MessageArgument;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

/**
 * The frame every Iris command runs in on the mod loaders: it speaks the sender's language and keeps an
 * {@link Error} from leaving the command. Minecraft's command path catches only {@link Exception}, so an error
 * thrown by a command body, such as a {@link LinkageError} from an optional mod, would otherwise reach the server
 * tick. The error is reported to the log through {@link TaskBoundary}, which rethrows a {@link VirtualMachineError},
 * and to the sender in the words the Bukkit command dispatcher uses. Exceptions still go to Minecraft, which reports
 * them to the sender itself.
 */
final class ModdedCommandBoundary {
    static final int COMMAND_FAILED = 0;

    private ModdedCommandBoundary() {
    }

    static Command<NativeCommandSource> guard(Command<NativeCommandSource> body) {
        return new GuardedCommand(body);
    }

    record GuardedCommand(Command<NativeCommandSource> body) implements Command<NativeCommandSource> {
        @Override
        public int run(CommandContext<NativeCommandSource> context) throws CommandSyntaxException {
            try (LanguageAudience.Scope audience = LanguageAudience.open(context.getSource().playerId())) {
                return runContainingErrors(context);
            }
        }

        private int runContainingErrors(CommandContext<NativeCommandSource> context) throws CommandSyntaxException {
            try {
                return body.run(context);
            } catch (Error failure) {
                reportFailure(context, failure);
                return COMMAND_FAILED;
            }
        }

        private static void reportFailure(CommandContext<NativeCommandSource> context, Error failure) {
            String command = "/" + context.getInput();
            TaskBoundary.report("Iris command " + command + " failed", failure);
            ModdedCommandFeedback.fail(context.getSource(), IrisLanguage.plain(DirectorRuntimeMessages.EXECUTION_FAILED,
                    MessageArgument.untrusted("command", command),
                    MessageArgument.untrusted("reason", String.valueOf(failure))));
        }
    }
}
