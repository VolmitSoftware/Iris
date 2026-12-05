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

package art.arcane.iris.world.task.jobs;

import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.RuntimeUiMessages;
import art.arcane.volmlib.util.format.Form;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.iris.localization.ProgressFeedback;
import art.arcane.iris.world.task.Scheduling;
import art.arcane.volmlib.util.scheduling.PrecisionStopwatch;

import java.util.concurrent.CompletableFuture;

public interface Job {
    int PLAYER_PROGRESS_INTERVAL_TICKS = 4;
    int CONSOLE_PROGRESS_INTERVAL_TICKS = 100;

    String getName();

    void execute();

    void completeWork();

    int getTotalWork();

    default int getWorkRemaining() {
        return getTotalWork() - getWorkCompleted();
    }

    int getWorkCompleted();

    default String getProgressString() {
        return Form.pc(getProgress(), 0);
    }

    default double getProgress() {
        return (double) getWorkCompleted() / (double) getTotalWork();
    }


    default CompletableFuture<Void> execute(ProgressFeedback sender) {
        return execute(sender, () -> {
        });
    }


    default CompletableFuture<Void> execute(ProgressFeedback sender, Runnable whenComplete) {
        return execute(sender, false, whenComplete);
    }

    default CompletableFuture<Void> execute(ProgressFeedback sender, boolean silentMsg, Runnable whenComplete) {
        PrecisionStopwatch p = PrecisionStopwatch.start();
        CompletableFuture<Void> f = Scheduling.completeAsync(this::execute);
        int c = Scheduling.repeatAsync(() -> {
            if (sender.isPlayer()) {
                sender.sendProgress(getProgress(), getName());
                sender.showProgressLane("iris:job", getName() + " " + getProgressString(), getProgress(), 4000L);
            } else {
                sender.sendMessage(getName() + ": " + getProgressString());
            }
        }, sender.isPlayer() ? PLAYER_PROGRESS_INTERVAL_TICKS : CONSOLE_PROGRESS_INTERVAL_TICKS);
        f.whenComplete((fs, ff) -> {
            Scheduling.cancelRepeating(c);
            if (sender.isPlayer()) {
                sender.sendAction(" ");
                sender.hideProgressLane("iris:job");
            }
            if (!silentMsg) {
                sender.sendSuccess(IrisLanguage.text(
                        RuntimeUiMessages.JOB_COMPLETED,
                        MessageArgument.untrusted("job", getName()),
                        MessageArgument.trusted("duration", Form.duration(p.getMilliseconds(), 1))
                ));
            }
            whenComplete.run();
        });
        return f;
    }
}
