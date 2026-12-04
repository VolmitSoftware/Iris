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

package art.arcane.iris.platform.generation;

import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.studio.StudioMode;
import art.arcane.iris.studio.jigsaw.JigsawStudioActivation;
import art.arcane.iris.studio.jigsaw.JigsawStudioSession;
import art.arcane.iris.studio.object.ObjectStudioLayout;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;

/** How a studio or authoring world differs from a production world in what its generator builds and runs. */
final class StudioGenerationRules {
    private StudioGenerationRules() {
    }

    static IrisEngine.InitializationMode selectInitializationMode(boolean studio, boolean jigsawStudioActive,
                                                                 boolean objectStudioActive, boolean initialEntry) {
        if (!studio) {
            return initialEntry ? IrisEngine.InitializationMode.WORLD_CREATION : IrisEngine.InitializationMode.RUNTIME;
        }
        return jigsawStudioActive
                ? IrisEngine.InitializationMode.JIGSAW_STUDIO
                : objectStudioActive
                ? IrisEngine.InitializationMode.OBJECT_STUDIO
                : IrisEngine.InitializationMode.STUDIO;
    }

    static boolean shouldPersistWorldRegistration(boolean studio) {
        return !studio;
    }

    static boolean usesFlatStudioTerrain(boolean studio, boolean authoringStudio, StudioMode mode) {
        return studio && (authoringStudio || mode == StudioMode.OBJECT_BUFFET);
    }

    static int authoringBaseHeight(int minimumY, int maximumY) {
        int floorY = Math.max(minimumY, ObjectStudioLayout.FLOOR_Y);
        return floorY < maximumY ? floorY + 1 : minimumY;
    }

    static boolean shouldRunStudioHotload(boolean studio, boolean closing, boolean jigsawStudioActive) {
        return studio && !closing && !jigsawStudioActive;
    }

    static boolean shouldGenerateNativeStructures(
            boolean authoringStudio,
            boolean studioEntryBootstrapActive,
            boolean initializationFailed
    ) {
        return !authoringStudio && !studioEntryBootstrapActive && !initializationFailed;
    }

    /** The jigsaw studio session the pack's generator request is bound to, or null when none is open for it. */
    static @Nullable ActiveJigsawStudio activeJigsawStudio(String packKey) {
        JigsawStudioActivation.Request request = JigsawStudioActivation.getGeneratorRequest(packKey);
        if (request == null) {
            return null;
        }
        JigsawStudioSession session = JigsawStudioActivation.getGeneratorSession(packKey);
        if (session == null || !session.sessionId().equals(request.requestId())) {
            return null;
        }
        return new ActiveJigsawStudio(request, session);
    }

    /**
     * Gson nulls unknown enum names, so a pack carrying a removed or typo'd studioMode must not NPE the generator.
     * Only studio worlds ask: a shipped pack that forgot to reset studioMode must never replace production terrain
     * with a debug generator.
     */
    static StudioMode declaredStudioMode(IrisDimension dimension) {
        return Optional.ofNullable(dimension.getStudioMode()).orElse(StudioMode.NORMAL);
    }

    record ActiveJigsawStudio(JigsawStudioActivation.Request request, JigsawStudioSession session) {
    }
}
