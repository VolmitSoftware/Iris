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

import art.arcane.iris.generation.procedural.part.HandHold.Number;
import art.arcane.volmlib.util.documentation.Description;

import java.util.Map;

import static art.arcane.iris.generation.procedural.part.HandHold.bent;

@Description("How a hand is held. The hand's own settings change single numbers of it.")
public enum HandPose {
    @Description("Raised with the fingers stretched and spread.")
    OPEN(bent(-2, -5, -3, 2).curled(0.14, 0.08, 0.12, 0.2).thumb(50, 14, 0.12).arm(4, 14, -10).with(Number.SPREAD, 13)),
    @Description("Stretched out toward something, the fingers a little bent.")
    REACHING(bent(4, 14, 20, 28).curled(0.12, 0.2, 0.28, 0.36).thumb(46, 30, 0.2).arm(14, 34, -24).with(Number.SPREAD, 10)),
    @Description("Closing around something.")
    GRASPING(bent(30, 34, 38, 42).curled(0.5, 0.5, 0.54, 0.6).thumb(46, 62, 0.35).arm(8, 20, -18).with(Number.SPREAD, 10).with(Number.CLAWS, 0.4)),
    @Description("Closed, the thumb beside the fingers.")
    FIST(bent(68, 72, 74, 74).curled(1, 1.03, 1.03, 1.03).thumb(25, 38, 0.3).arm(3, 10, -4).with(Number.CLAWS, 0)),
    @Description("The first finger stretched, the others closed.")
    POINTING(bent(2, 66, 74, 78).curled(0.04, 0.86, 0.9, 0.94).thumb(10, 42, 0.25).arm(10, 40, 0).with(Number.SPREAD, 2)),
    @Description("Spread, with the fingertips hooked and long claws.")
    CLAW(bent(-16, -14, -12, -8).curled(0.58, 0.6, 0.62, 0.64).thumb(58, 26, 0.5).arm(2, 20, 30).with(Number.SPREAD, 15).with(Number.CLAWS, 1)),
    @Description("The palm turned back, the first finger hooked to call somebody over.")
    BECKONING(bent(16, 52, 62, 68).curled(0.46, 0.8, 0.86, 0.9).thumb(36, 30, 0.25).arm(14, 44, 14).with(Number.SPREAD, 4).with(Number.TWIST, 170)),
    @Description("Hanging over from the wrist.")
    LIMP(bent(12, 18, 24, 30).curled(0.2, 0.26, 0.3, 0.36).thumb(26, 30, 0.2).arm(2, 44, 76).with(Number.SPREAD, 6)),
    @Description("The arm bent over, gripping the ground with the fingertips.")
    CRAWLING(bent(6, 6, 8, 12).curled(0.42, 0.4, 0.42, 0.46).thumb(56, 40, 0.3).arm(-6, 124, -46).with(Number.SPREAD, 13).with(Number.BURIED, 0.3)
            .with(Number.CLAWS, 0.6).with(Number.PLANTED, 1)),
    @Description("Only the hand out of the ground, pulling itself up by its fingertips.")
    DIGGING(bent(14, 12, 14, 18).curled(0.46, 0.42, 0.46, 0.52).thumb(50, 44, 0.4).arm(12, 26, 78).with(Number.SPREAD, 11).with(Number.BURIED, 0.74)
            .with(Number.CLAWS, 0.8).with(Number.PLANTED, 1)),
    @Description("Only the fingers out of the ground.")
    BURIED(bent(8, 4, 8, 14).curled(0.34, 0.26, 0.34, 0.44).thumb(44, 40, 0.3).arm(12, 0, 0).with(Number.SPREAD, 13).with(Number.BURIED, 1.7).with(Number.CLAWS, 0.4)),
    @Description("Open and tilted to one side.")
    WAVING(bent(-4, -6, -4, 0).curled(0.06, 0.04, 0.06, 0.1).thumb(56, 6, 0.05).arm(-2, 16, -6).with(Number.SPREAD, 14).with(Number.TILT, 26)),
    @Description("The wrist bent back and the palm held out flat to stop somebody.")
    WARDING(bent(-6, -8, -7, -4).curled(0.05, 0.03, 0.05, 0.1).thumb(54, 4, 0.05).arm(22, 46, -74).with(Number.SPREAD, 8)),
    @Description("The palm up and the fingers closed to a bowl.")
    CUPPED(bent(44, 46, 46, 44).curled(0.34, 0.32, 0.34, 0.38).thumb(26, 58, 0.1).arm(20, 24, -54).with(Number.SPREAD, 1).with(Number.TWIST, 180).with(Number.CUP, 1)),
    @Description("Two flat hands, palm against palm.")
    PRAYING(bent(0, 0, 0, 0).curled(0.03, 0.02, 0.03, 0.05).thumb(10, -8, 0).arm(6, 0, 0).with(Number.CUP, 0.05)),
    @Description("The palm up on a straight arm, the fingers around what lies in it.")
    HOLDING(bent(30, 32, 34, 38).curled(0.36, 0.32, 0.34, 0.4).thumb(58, 48, 0.2).arm(0, 12, -84).with(Number.SPREAD, 15).with(Number.CUP, 0.6).with(Number.CLAWS, 0.3)),
    @Description("Two arms that almost touch: this one points firmly at the other, which is held as in AWAKENING.")
    CREATING(bent(4, 26, 40, 52).curled(0.06, 0.3, 0.4, 0.5).thumb(34, 34, 0.3).arm(22, 62, -12).with(Number.SPREAD, 5)),
    @Description("The wrist hanging and the first finger half raised, as if just waking.")
    AWAKENING(bent(6, 24, 34, 42).curled(0.3, 0.42, 0.5, 0.56).thumb(30, 30, 0.3).arm(6, 52, 40).with(Number.SPREAD, 6));

    private final HandHold hold;

    HandPose(HandHold hold) {
        this.hold = hold;
    }

    HandHold hold() {
        return hold;
    }

    /** How two hands meet that are held like this without saying so. */
    public HandPair pair() {
        return switch (this) {
            case PRAYING -> HandPair.PALMS;
            case CREATING -> HandPair.TIPS;
            default -> HandPair.NONE;
        };
    }

    /** How the second hand of a pair is held when nothing says so. */
    public HandPose partner() {
        return this == CREATING ? AWAKENING : this;
    }

    /** Its numbers by name. Angles are in degrees; bend and curl have one for each of four fingers. */
    public Map<String, Object> numbers() {
        return hold.named();
    }
}
