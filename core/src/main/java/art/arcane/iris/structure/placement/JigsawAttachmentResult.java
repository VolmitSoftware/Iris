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

package art.arcane.iris.structure.placement;

import java.util.Objects;

/** How an open connector was resolved, with the failure detail when the assembly must fail. */
record JigsawAttachmentResult(Outcome outcome, String detail) {

    JigsawAttachmentResult {
        Objects.requireNonNull(outcome);
        detail = detail == null ? "" : detail;
    }

    static JigsawAttachmentResult success(Outcome outcome) {
        if (outcome == Outcome.NO_MATCH || outcome == Outcome.FAILED) {
            throw new IllegalArgumentException("A successful attachment requires a resolved state");
        }
        return new JigsawAttachmentResult(outcome, "");
    }

    static JigsawAttachmentResult failed(String detail) {
        return new JigsawAttachmentResult(Outcome.FAILED, detail);
    }

    enum Outcome {
        /** A piece attached to the connector. */
        ATTACHED,
        /** The connector closed against a connector of a placed piece. */
        CLOSED,
        /** The branch ends at the connector without a piece. */
        TERMINATED,
        /** No entry of the pool fits the connector. */
        NO_MATCH,
        /** The connector cannot be resolved and the assembly fails. */
        FAILED
    }
}
