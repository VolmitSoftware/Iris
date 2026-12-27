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

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.modded.ModdedScheduler;
import art.arcane.iris.modded.ModdedStudioStage;
import art.arcane.iris.world.runtime.EntryTerrain;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandBossBar;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandSource;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandText;
import art.arcane.volmlib.util.localization.LanguageAudience;

import java.util.UUID;
import java.util.function.Supplier;

/** Names the stage an opening studio is in to the player who opened it. The bar belongs to the server thread. */
final class ModdedStudioProgressBar {
    private static final int UPDATE_INTERVAL_TICKS = 2;

    private final NativeCommandSource source;
    private final ModdedScheduler scheduler;
    private volatile Supplier<Content> content = content(ModdedStudioStage.PACK);
    private NativeCommandBossBar bar;

    ModdedStudioProgressBar(NativeCommandSource source, ModdedScheduler scheduler) {
        this.source = source;
        this.scheduler = scheduler;
    }

    void show() {
        if (source.playerId() == null || !IrisSettings.get().getGeneral().isProgressBossBar()) {
            return;
        }
        bar = new NativeCommandBossBar(source, new NativeCommandBossBar.Options(UUID.randomUUID(), title(current())));
        update();
    }

    void stage(ModdedStudioStage stage) {
        content = content(stage);
    }

    void entry(EntryTerrain terrain) {
        content = () -> {
            EntryTerrain.Progress progress = terrain.progress();
            return new Content(progress.text(), 0.50D + 0.45D * progress.fraction());
        };
    }

    void close() {
        if (bar != null) {
            bar.close();
            bar = null;
        }
    }

    private void update() {
        if (bar == null) {
            return;
        }
        Content current = current();
        bar.update(title(current), (float) current.progress(), false);
        scheduler.laterGlobal(this::update, UPDATE_INTERVAL_TICKS);
    }

    private Content current() {
        return LanguageAudience.call(source.playerId(), content);
    }

    private static NativeCommandText title(Content content) {
        return ModdedCommandFeedback.text(content.text(), ModdedCommandFeedback.DARK_GREEN);
    }

    private static Supplier<Content> content(ModdedStudioStage stage) {
        return () -> new Content(IrisLanguage.plain(stage.text()), stage.progress());
    }

    private record Content(String text, double progress) {
    }
}
