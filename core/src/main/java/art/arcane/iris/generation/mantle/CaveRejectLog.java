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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Debug log of cave placements that placed nothing, throttled per scope, reason, placement and object so a
 * placer that fails in every chunk logs once per interval with a count of what it suppressed.
 */
final class CaveRejectLog {
    private static final long THROTTLE_MS = 5000L;
    private static final Map<String, ThrottleState> THROTTLE_STATE = new ConcurrentHashMap<>();

    enum Reason {
        NULL_OBJECT,
        NO_ANCHOR,
        PLACE_NEGATIVE,
        CONTAINMENT,
        NO_WRITES,
        EXCEPTION
    }

    /** One cave placer's run in one chunk; every reject it reports shares these. */
    record PlacerRun(
            Supplier<IrisSettings> settings,
            String scope,
            int chunkX,
            int chunkZ,
            IrisObjectPlacement placement,
            int density,
            CaveAnchorSettings anchorSettings
    ) {
        void reject(Reason reason, IrisObject object, int densityIndex, Integer anchorY, Throwable error) {
            if (!settings.get().getGeneral().isDebug()) {
                return;
            }
            log(this, reason, object, densityIndex, anchorY, error);
        }
    }

    private CaveRejectLog() {
    }

    private static void log(PlacerRun placer, Reason reason, IrisObject object, int densityIndex, Integer anchorY, Throwable error) {
        IrisObjectPlacement placement = placer.placement();
        String placementKeys = placement == null ? "none" : placement.getPlace().toString(",");
        String objectKey = object == null ? "null" : object.getLoadKey();
        String throttleKey = placer.scope() + "|" + reason + "|" + placementKeys + "|" + objectKey;
        ThrottleState state = THROTTLE_STATE.computeIfAbsent(throttleKey, (k) -> new ThrottleState());
        if (!state.claimLogSlot()) {
            return;
        }
        int suppressed = state.suppressed.getAndSet(0);
        CaveAnchorSettings anchor = placer.anchorSettings();
        String anchorYText = anchorY == null ? "none" : String.valueOf(anchorY);
        String errorText = error == null ? "none" : error.getClass().getSimpleName() + ":" + String.valueOf(error.getMessage());
        IrisLogging.debug("Cave object reject: scope=" + placer.scope()
                + " reason=" + reason
                + " chunk=" + placer.chunkX() + "," + placer.chunkZ()
                + " object=" + objectKey
                + " placements=" + placementKeys
                + " densityIndex=" + densityIndex
                + " density=" + placer.density()
                + " anchorMode=" + anchor.mode()
                + " anchorSearchAttempts=" + anchor.searchAttempts()
                + " anchorScanStep=" + anchor.scanStep()
                + " minDepthBelowSurface=" + anchor.minDepthBelowSurface()
                + " anchorY=" + anchorYText
                + " forcePlace=" + (placement != null && placement.isForcePlace())
                + " carvingSupport=" + (placement == null ? "none" : placement.getCarvingSupport())
                + " bottom=" + (placement != null && placement.isBottom())
                + " suppressed=" + suppressed
                + " error=" + errorText);
    }

    private static final class ThrottleState {
        private final AtomicLong lastLogMs = new AtomicLong(0L);
        private final AtomicInteger suppressed = new AtomicInteger(0);

        private boolean claimLogSlot() {
            long now = System.currentTimeMillis();
            long last = lastLogMs.get();
            if ((now - last) < THROTTLE_MS || !lastLogMs.compareAndSet(last, now)) {
                suppressed.incrementAndGet();
                return false;
            }
            return true;
        }
    }
}
