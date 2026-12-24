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

package art.arcane.iris.generation.procedural.part;

import art.arcane.volmlib.util.documentation.Description;

@Description("The form of the space a colony grows into, from the end nearest its base to the far end.")
public enum ColonyCrown {
    @Description("A ball.")
    ROUND {
        @Override
        double width(double t) {
            return Math.sqrt(Math.max(0, 1 - (2 * t - 1) * (2 * t - 1)));
        }
    },
    @Description("Widest at the near end, rounded at the far end.")
    DOME {
        @Override
        double width(double t) {
            return Math.sqrt(Math.max(0, 1 - t * t));
        }
    },
    @Description("Widest at the near end, narrowing to a point.")
    CONE {
        @Override
        double width(double t) {
            return 1 - 0.95 * t;
        }
    },
    @Description("Narrow at the near end, opening up toward the far end.")
    VASE {
        @Override
        double width(double t) {
            return t < 0.8 ? 0.15 + 0.85 * t / 0.8 : Math.sqrt(Math.max(0, 1 - Math.pow((t - 0.8) / 0.2, 2) * 0.75));
        }
    },
    @Description("As wide all the way.")
    COLUMN {
        @Override
        double width(double t) {
            return 1;
        }
    },
    @Description("A flat layer at the far end, over bare branches.")
    UMBRELLA {
        @Override
        double width(double t) {
            return t < 0.72 ? 0 : 1 - 0.35 * (t - 0.72) / 0.28;
        }
    },
    @Description("Three flat layers with gaps between them, like a cedar.")
    TIERS {
        @Override
        double width(double t) {
            double layer = t * 3;
            return layer % 1 < 0.72 ? 0 : 1 - 0.25 * Math.min(2, Math.floor(layer));
        }
    };

    /** How wide the form is {@code t} of the way from the near end to the far end, as a fraction of its radius. */
    abstract double width(double t);
}
