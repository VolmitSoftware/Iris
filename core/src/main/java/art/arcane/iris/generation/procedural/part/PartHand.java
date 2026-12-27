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

import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.LocalReference;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Unset;
import art.arcane.iris.pack.schema.annotation.UnsetValue;
import art.arcane.volmlib.util.documentation.Description;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Description("A hand on an arm that grows from here, held in a pose. Its own settings change what the pose sets. Values given as a curve run over where the hand sits on its parent, except those of the fingers, which run from the finger beside the thumb (0) to the last one (1), and elbow, which runs from the first elbow to the last.")
public final class PartHand {
    @Description("How the hand is held.")
    private HandPose pose = HandPose.OPEN;

    @Description("A second pose, for a hand somewhere between the two.")
    @Unset(UnsetValue.NONE)
    private HandPose into;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How far the hand is from its pose toward the second one, from 0 to 1.")
    private ProceduralValue blend = ProceduralValue.constant(0);

    @Description("Whether it is a left or a right hand. In a pair it is the first hand, and the other one mirrors it.")
    private HandSide side = HandSide.EITHER;

    @Description("Whether two hands grow here, and how they meet. Unset, two for poses that need them, such as PRAYING.")
    @Unset(value = UnsetValue.SETTING, setting = "pose")
    private HandPair pair;

    @Description("How the second hand of a pair is held.")
    @Unset(value = UnsetValue.SETTING, setting = "pose")
    private HandPose otherPose;

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_REACH)
    @Description("How many empty blocks lie between the two hands of a pair. Unset, none, and a few between two fingertips.")
    @Unset(value = UnsetValue.SETTING, setting = "pair")
    private ProceduralValue gap;

    @MinNumber(0)
    @MaxNumber(8)
    @Description("How far apart the arms of a pair start, as a multiple of the size of a hand. Unset, as far as suits the pose.")
    @Unset(UnsetValue.FITTED)
    private ProceduralValue apart;

    @MinNumber(PackLimits.MIN_PROCEDURAL_HAND_SIZE)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_HAND_SIZE)
    @Description("How long the hand is from the wrist to the tip of the longest finger when it is stretched, in blocks. The arm, the palm and the fingers are measured by it.")
    private ProceduralValue size = ProceduralValue.constant(12);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("If above 0, the hand is this fraction of its parent's length instead, for hands that grow from arms.")
    private ProceduralValue sizeScale = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_HAND_FINGERS)
    @Description("How many fingers the hand has beside the thumb.")
    private ProceduralValue fingers = ProceduralValue.constant(4);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_HAND_SCALE)
    @Description("How long the fingers are, as a multiple of what they usually are.")
    private ProceduralValue length = ProceduralValue.constant(1);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_HAND_SCALE)
    @Description("How thick the fingers and the arm are, as a multiple of what they usually are.")
    private ProceduralValue thickness = ProceduralValue.constant(1);

    @MinNumber(PackLimits.MIN_PROCEDURAL_FACING)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_FACING)
    @Description("How far the fingers bend at the knuckles, in degrees: 90 points them out of the palm, below 0 bends them back.")
    @Unset(value = UnsetValue.SETTING, setting = "pose")
    private ProceduralValue bend;

    @MinNumber(-1)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_HAND_CURL)
    @Description("How far the fingers roll in, from 0 (straight) to 1 (as in a fist).")
    @Unset(value = UnsetValue.SETTING, setting = "pose")
    private ProceduralValue curl;

    @MinNumber(PackLimits.MIN_PROCEDURAL_PITCH)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_PITCH)
    @Description("The angle between one finger and the next, in degrees.")
    @Unset(value = UnsetValue.SETTING, setting = "pose")
    private ProceduralValue spread;

    @Description("The thumb.")
    private HandThumb thumb = new HandThumb();

    @Description("Single fingers that differ from the others.")
    @ArrayType(type = HandFinger.class)
    private List<HandFinger> each = List.of();

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance that a finger is not there.")
    private ProceduralValue missing = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance that a finger is broken off, with a stump of bone left.")
    private ProceduralValue broken = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_HAND_CLAWS)
    @Description("How long the nails are: 0 is none, 0.2 short nails, 1 long claws.")
    @Unset(value = UnsetValue.SETTING, setting = "pose")
    private ProceduralValue claws;

    @Description("The palm.")
    private HandPalm palm = new HandPalm();

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How hollow the palm is, from 0 (flat) to 1 (a bowl).")
    @Unset(value = UnsetValue.SETTING, setting = "pose")
    private ProceduralValue cup;

    @MinNumber(PackLimits.MIN_PROCEDURAL_FACING)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_FACING)
    @Description("How far the hand bends at the wrist, in degrees: 90 lets it hang toward the palm, -90 bends it back.")
    @Unset(value = UnsetValue.SETTING, setting = "pose")
    private ProceduralValue wrist;

    @MinNumber(PackLimits.MIN_PROCEDURAL_FACING)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_FACING)
    @Description("How far the hand bends sideways at the wrist, in degrees toward the thumb. Below 0 it bends the other way.")
    @Unset(value = UnsetValue.SETTING, setting = "pose")
    private ProceduralValue tilt;

    @MinNumber(PackLimits.MIN_PROCEDURAL_FACING)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_FACING)
    @Description("How far the forearm turns the hand about itself, in degrees: 180 shows the back of the hand where the palm was.")
    @Unset(value = UnsetValue.SETTING, setting = "pose")
    private ProceduralValue twist;

    @Description("The arm.")
    private HandArm arm = new HandArm();

    @MinNumber(PackLimits.MIN_PROCEDURAL_FACING)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_FACING)
    @Description("How far the arm bends at its elbow, in degrees, toward the side the palm looks to. Below 0 it bends the other way.")
    @Unset(value = UnsetValue.SETTING, setting = "pose")
    private ProceduralValue elbow;

    @MinNumber(PackLimits.MIN_PROCEDURAL_FACING)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_FACING)
    @Description("How far the arm leans from the start, in degrees, toward the side the palm looks to.")
    @Unset(value = UnsetValue.SETTING, setting = "pose")
    private ProceduralValue lean;

    @MinNumber(0)
    @MaxNumber(2.8)
    @Description("How much of the arm lies before the spot it grows from, such as under the ground: 0 is none, 1 all of it up to the wrist, 2 the hand up to the knuckles.")
    @Unset(value = UnsetValue.SETTING, setting = "pose")
    private ProceduralValue buried;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How much there is around the bones, from 0 (bare bones) to 1 (a full arm and a thick palm).")
    private ProceduralValue flesh = ProceduralValue.constant(0.5);

    @MinNumber(0)
    @MaxNumber(2)
    @Description("How far the joints stand out, from 0 to 2.")
    private ProceduralValue joints = ProceduralValue.constant(1);

    @MinNumber(0)
    @MaxNumber(2)
    @Description("How thick the sinews are that wind up the arm and run over the back of the hand to the fingers, from 0 (none) to 2.")
    private ProceduralValue sinews = ProceduralValue.constant(0.5);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How crooked the hand is, from 0 to 1: how far each joint strays from its pose and how much the fingers differ.")
    private ProceduralValue gnarl = ProceduralValue.constant(0.3);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How furrowed the surface is, from 0 (smooth) to 1.")
    private ProceduralValue roughness = ProceduralValue.constant(0.4);

    @MinNumber(PackLimits.MIN_PROCEDURAL_PITCH)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_PITCH)
    @Description("The angle in degrees above the horizon the arm grows toward: 90 is straight up, -90 straight down. Unset, it carries on its parent's direction (up for a root part).")
    @Unset(UnsetValue.PARENT)
    private ProceduralValue pitch;

    @MinNumber(PackLimits.MIN_PROCEDURAL_FACING)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_FACING)
    @Description("The compass direction in degrees the arm grows toward when pitch is set. Unset, its facing.")
    @Unset(value = UnsetValue.SETTING, setting = "facing")
    private ProceduralValue azimuth;

    @MinNumber(PackLimits.MIN_PROCEDURAL_FACING)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_FACING)
    @Description("The compass direction in degrees the palm looks to and the arm bends toward. Unset, away from the center of its cluster or branch, or a random way.")
    @Unset(UnsetValue.OUTWARD)
    private ProceduralValue facing;

    @LocalReference("materials[].role")
    @Description("The role of the arm. Unset, the part's own.")
    @Unset(UnsetValue.PARENT)
    private String armRole;

    @LocalReference("materials[].role")
    @Description("The role of the inside of the hand. Unset, the part's own.")
    @Unset(UnsetValue.PARENT)
    private String palmRole;

    @LocalReference("materials[].role")
    @Description("The role of the fingers. Unset, the part's own.")
    @Unset(UnsetValue.PARENT)
    private String fingerRole;

    @LocalReference("materials[].role")
    @Description("The role of the knuckles, the elbows and the bone in broken fingers. Unset, the part's own.")
    @Unset(UnsetValue.PARENT)
    private String jointRole;

    @LocalReference("materials[].role")
    @Description("The role of the sinews. Unset, the part's own.")
    @Unset(UnsetValue.PARENT)
    private String sinewRole;

    @LocalReference("materials[].role")
    @Description("The role of the nails. Unset, the part's own.")
    @Unset(UnsetValue.PARENT)
    private String nailRole;

    @LocalReference("materials[].role")
    @Description("The role of what fills the hollow of the hand as far up as it holds, such as water. Unset, it stays empty.")
    @Unset(UnsetValue.NONE)
    private String poolRole;

    @LocalReference("materials[].role")
    @Description("The role of what runs over the edge of a filled hand and falls to the ground, such as falling water. Unset, nothing runs over.")
    @Unset(UnsetValue.NONE)
    private String fallRole;

    @Description("The part that grows at the tip of every finger. Its at slides it back along the finger, and values given as a curve run from the thumb (0) to the last finger (1).")
    private ProceduralPart part;

    public HandPose pose() {
        return pose == null ? HandPose.OPEN : pose;
    }

    public HandPose into() {
        return into;
    }

    public ProceduralValue blend() {
        return blend == null ? ProceduralValue.constant(0) : blend;
    }

    public HandSide side() {
        return side == null ? HandSide.EITHER : side;
    }

    public HandPair pair() {
        return pair;
    }

    public HandPose otherPose() {
        return otherPose;
    }

    public ProceduralValue gap() {
        return gap;
    }

    public ProceduralValue apart() {
        return apart;
    }

    public ProceduralValue size() {
        return size == null ? ProceduralValue.constant(12) : size;
    }

    public ProceduralValue sizeScale() {
        return sizeScale == null ? ProceduralValue.constant(0) : sizeScale;
    }

    public ProceduralValue fingers() {
        return fingers == null ? ProceduralValue.constant(4) : fingers;
    }

    public ProceduralValue length() {
        return length == null ? ProceduralValue.constant(1) : length;
    }

    public ProceduralValue thickness() {
        return thickness == null ? ProceduralValue.constant(1) : thickness;
    }

    public ProceduralValue bend() {
        return bend;
    }

    public ProceduralValue curl() {
        return curl;
    }

    public ProceduralValue spread() {
        return spread;
    }

    public HandThumb thumb() {
        return thumb == null ? new HandThumb() : thumb;
    }

    public List<HandFinger> each() {
        return each == null ? List.of() : each;
    }

    public ProceduralValue missing() {
        return missing == null ? ProceduralValue.constant(0) : missing;
    }

    public ProceduralValue broken() {
        return broken == null ? ProceduralValue.constant(0) : broken;
    }

    public ProceduralValue claws() {
        return claws;
    }

    public HandPalm palm() {
        return palm == null ? new HandPalm() : palm;
    }

    public ProceduralValue cup() {
        return cup;
    }

    public ProceduralValue wrist() {
        return wrist;
    }

    public ProceduralValue tilt() {
        return tilt;
    }

    public ProceduralValue twist() {
        return twist;
    }

    public HandArm arm() {
        return arm == null ? new HandArm() : arm;
    }

    public ProceduralValue elbow() {
        return elbow;
    }

    public ProceduralValue lean() {
        return lean;
    }

    public ProceduralValue buried() {
        return buried;
    }

    public ProceduralValue flesh() {
        return flesh == null ? ProceduralValue.constant(0.5) : flesh;
    }

    public ProceduralValue joints() {
        return joints == null ? ProceduralValue.constant(1) : joints;
    }

    public ProceduralValue sinews() {
        return sinews == null ? ProceduralValue.constant(0.5) : sinews;
    }

    public ProceduralValue gnarl() {
        return gnarl == null ? ProceduralValue.constant(0.3) : gnarl;
    }

    public ProceduralValue roughness() {
        return roughness == null ? ProceduralValue.constant(0.4) : roughness;
    }

    public ProceduralValue pitch() {
        return pitch;
    }

    public ProceduralValue azimuth() {
        return azimuth;
    }

    public ProceduralValue facing() {
        return facing;
    }

    public String armRole() {
        return armRole;
    }

    public String palmRole() {
        return palmRole;
    }

    public String fingerRole() {
        return fingerRole;
    }

    public String jointRole() {
        return jointRole;
    }

    public String sinewRole() {
        return sinewRole;
    }

    public String nailRole() {
        return nailRole;
    }

    public String poolRole() {
        return poolRole;
    }

    public String fallRole() {
        return fallRole;
    }

    public ProceduralPart part() {
        return part;
    }

    /** The roles it names for its regions. */
    public Map<String, String> roles() {
        Map<String, String> roles = new LinkedHashMap<>();
        roles.put("armRole", armRole);
        roles.put("palmRole", palmRole);
        roles.put("fingerRole", fingerRole);
        roles.put("jointRole", jointRole);
        roles.put("sinewRole", sinewRole);
        roles.put("nailRole", nailRole);
        roles.put("poolRole", poolRole);
        roles.put("fallRole", fallRole);
        roles.values().removeIf(role -> role == null || role.isBlank());
        return roles;
    }
}
