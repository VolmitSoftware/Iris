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
package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.generation.procedural.built.BuiltPart;
import art.arcane.iris.generation.procedural.built.FurnitureBlock;
import art.arcane.iris.generation.procedural.built.PartBlocks;
import art.arcane.iris.generation.procedural.built.PartBox;
import art.arcane.iris.generation.procedural.built.PartBuilding;
import art.arcane.iris.generation.procedural.built.PartDrawing;
import art.arcane.iris.generation.procedural.built.PartRoof;
import art.arcane.iris.generation.procedural.built.PartSteps;
import art.arcane.iris.generation.procedural.built.PartWall;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.IntegerOptions;
import art.arcane.iris.pack.schema.annotation.LocalReference;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.iris.pack.schema.annotation.Unset;
import art.arcane.iris.pack.schema.annotation.UnsetValue;
import art.arcane.volmlib.util.documentation.Description;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

@Snippet("procedural-part")
@Description("One piece of a procedural object. Set at most one shape, or choose between alternatives; children grow from this part.")
public final class ProceduralPart {
    private static final Map<String, Function<ProceduralPart, Object>> SHAPES = shapesByName();

    @LocalReference("materials[].role")
    @Description("The role of the blocks this part places, matching a material's role, such as wood or leaves. Unset, it takes its parent's role.")
    @Unset(UnsetValue.PARENT)
    private String role;

    @Description("Turn off this part and its children while keeping their settings.")
    private boolean enabled = true;

    @Description("Reroll this part and its children without changing the other branches.")
    private int salt = 0;

    public boolean enabled() { return enabled; }
    public int salt() { return salt; }

    @Description("Where on its parent this part sits, from the base (0) to the tip (1). Unset, it sits at the tip of a stem, the top of a blob or in the palm of a hand. A copy slides there from its place in the layout, and one on a colony or a hand slides back along its branch or finger.")
    @Unset(value = UnsetValue.NUMBER, number = PartShape.TIP)
    private ProceduralValue at;

    @Description("Moves this part from where it sits, in blocks.")
    private PartOffset offset;

    @Description("How this part's blocks combine with the blocks earlier parts placed.")
    private PartMode mode = PartMode.ADD;

    @MinNumber(PackLimits.MIN_PROCEDURAL_DENSITY)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_DENSITY)
    @Description("The fraction of this part's blocks that are placed, for sparse leaves or eroded carving.")
    private ProceduralValue density = ProceduralValue.constant(1);

    @Description("How the density is spread over the blocks.")
    private PartPattern pattern = PartPattern.RANDOM;

    @MinNumber(1)
    @Description("The size of the patches in blocks for the PATCHES pattern.")
    private ProceduralValue scale = ProceduralValue.constant(3);

    @MinNumber(0)
    @Description("Thins the blocks toward the edge of the shape: 1 thins evenly, 2 keeps a dense core.")
    private ProceduralValue falloff = ProceduralValue.constant(0);

    @Description("If true a block is added wherever a block of this part would meet another only at an edge or corner, so a thin leaning stem has no gaps. Leaves, plants, chains and pointed dripstone stay as they are, and so do buildings and placed objects. If false its blocks may float, so checking the pack does not warn about them. Unset, it takes its parent's, and a part at the base takes that of the object.")
    @Unset(UnsetValue.PARENT)
    private Boolean joined;

    @Description("A line that grows from here: a trunk, branch, spire, stalk or shard.")
    private PartStem stem;

    @Description("A rounded volume: a leaf crown, boulder, cap or coral head.")
    private PartBlob blob;

    @Description("Copies of a part grown out of this part's parent along its length.")
    private PartBranches branches;

    @Description("Copies of a part placed around this spot.")
    private PartCluster cluster;

    @Description("Branches that grow toward free space inside a crown.")
    private PartColony colony;

    @Description("A hand on an arm, or two that meet, held in a pose.")
    private PartHand hand;

    @Description("A solid cut from noise.")
    private PartField field;

    @Description("Another object placed here.")
    private PartObject object;

    @Description("A square block of material, solid or hollow.")
    private PartBox box;

    @Description("A straight wall.")
    private PartWall wall;

    @Description("A roof over the parent, or over its own width and depth.")
    private PartRoof roof;

    @Description("Steps up from here, straight or winding.")
    private PartSteps steps;

    @Description("A whole building.")
    private PartBuilding building;

    @Description("Single blocks around this spot, such as a bench, a lamp or a market stall. Its front is to the south.")
    @ArrayType(type = FurnitureBlock.class)
    private List<FurnitureBlock> blocks = List.of();

    @Description("Blocks drawn layer by layer, for a house or a piece no other shape gives. Its front is to the south.")
    private PartDrawing drawing;

    @IntegerOptions({0, 90, 180, 270})
    @Description("Degrees a box, wall, roof, steps, building, set of blocks or drawing is turned clockwise, seen from above. What grows from it is not turned.")
    private int turn = 0;

    @Description("If true a box, wall, roof, steps, building, set of blocks or drawing is drawn the other way round, left for right, before it is turned. What grows from it is not.")
    private boolean mirror = false;

    @Description("Alternatives, one of which grows here instead of this part's own shape.")
    @ArrayType(type = ProceduralChoice.class)
    private List<ProceduralChoice> choose = List.of();

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance this part grows at all, with everything on it.")
    private ProceduralValue chance = ProceduralValue.constant(1);

    @Description("What has to hold for this part to grow.")
    private ProceduralCondition when;

    @FreeText
    @Description("Names this spot for whatever places the object, such as entrance for where a path arrives from the front, the south.")
    private String anchor = "";

    @Description("The parts that grow from this one.")
    @ArrayType(type = ProceduralPart.class)
    private List<ProceduralPart> children = List.of();

    public String role() {
        return role;
    }

    public ProceduralValue at() {
        return at;
    }

    public PartOffset offset() {
        return offset;
    }

    public PartMode mode() {
        return mode == null ? PartMode.ADD : mode;
    }

    public ProceduralValue density() {
        return density == null ? ProceduralValue.constant(1) : density;
    }

    public PartPattern pattern() {
        return pattern == null ? PartPattern.RANDOM : pattern;
    }

    public ProceduralValue scale() {
        return scale == null ? ProceduralValue.constant(3) : scale;
    }

    public ProceduralValue falloff() {
        return falloff == null ? ProceduralValue.constant(0) : falloff;
    }

    /** Whether its blocks are joined by their sides or, when false, may float; null when it takes its parent's. */
    public Boolean joined() {
        return joined;
    }

    public PartStem stem() {
        return stem;
    }

    public PartBlob blob() {
        return blob;
    }

    public PartBranches branches() {
        return branches;
    }

    public PartCluster cluster() {
        return cluster;
    }

    public PartColony colony() {
        return colony;
    }

    public PartHand hand() {
        return hand;
    }

    public PartField field() {
        return field;
    }

    public PartObject object() {
        return object;
    }

    /** The shape drawn square to the block grid; null when this part has none. */
    public BuiltPart built() {
        if (box != null) {
            return box;
        }
        if (wall != null) {
            return wall;
        }
        if (roof != null) {
            return roof;
        }
        if (steps != null) {
            return steps;
        }
        if (building != null) {
            return building;
        }
        return blocks == null || blocks.isEmpty() ? drawing : new PartBlocks(blocks);
    }

    /** Quarter turns the built part makes. */
    int quarterTurns() {
        return Math.floorMod(turn / 90, 4);
    }

    /** Whether the built part is drawn with left and right swapped. */
    boolean mirror() {
        return mirror;
    }

    public List<ProceduralChoice> choose() {
        if (choose == null || choose.isEmpty()) {
            return List.of();
        }
        for (ProceduralChoice choice : choose) {
            if (choice == null) {
                List<ProceduralChoice> present = new ArrayList<>(choose.size());
                for (ProceduralChoice entry : choose) {
                    if (entry != null) {
                        present.add(entry);
                    }
                }
                return Collections.unmodifiableList(present);
            }
        }
        return Collections.unmodifiableList(choose);
    }

    public ProceduralValue chance() {
        return chance == null ? ProceduralValue.constant(1) : chance;
    }

    public ProceduralCondition when() {
        return when;
    }

    public String anchor() {
        return anchor == null ? "" : anchor;
    }

    public List<ProceduralPart> children() {
        return children == null ? List.of() : Collections.unmodifiableList(children);
    }

    /** The settings names of the shapes that are set; a sound part has at most one. */
    public List<String> shapes() {
        return SHAPES.entrySet().stream().filter(shape -> isSet(shape.getValue().apply(this))).map(Map.Entry::getKey).toList();
    }

    private static boolean isSet(Object shape) {
        if (shape instanceof List<?> entries) {
            for (Object entry : entries) {
                if (entry != null) {
                    return true;
                }
            }
            return false;
        }
        return shape != null;
    }

    /** The settings names of every shape there is. */
    public static List<String> shapeNames() {
        return List.copyOf(SHAPES.keySet());
    }

    private static Map<String, Function<ProceduralPart, Object>> shapesByName() {
        Map<String, Function<ProceduralPart, Object>> shapes = new LinkedHashMap<>();
        shapes.put("stem", part -> part.stem);
        shapes.put("blob", part -> part.blob);
        shapes.put("branches", part -> part.branches);
        shapes.put("cluster", part -> part.cluster);
        shapes.put("colony", part -> part.colony);
        shapes.put("hand", part -> part.hand);
        shapes.put("field", part -> part.field);
        shapes.put("object", part -> part.object);
        shapes.put("box", part -> part.box);
        shapes.put("wall", part -> part.wall);
        shapes.put("roof", part -> part.roof);
        shapes.put("steps", part -> part.steps);
        shapes.put("building", part -> part.building);
        shapes.put("blocks", part -> part.blocks);
        shapes.put("drawing", part -> part.drawing);
        shapes.put("choose", part -> part.choose);
        return shapes;
    }

    /** {@code part}, then every part inside it: its children, the part it copies and its alternatives, and theirs. */
    public static List<ProceduralPart> withAllInside(ProceduralPart part) {
        List<ProceduralPart> all = new ArrayList<>();
        if (part != null) {
            all.add(part);
            for (int index = 0; index < all.size(); index++) {
                all.get(index).appendInside(all);
            }
        }
        return all;
    }

    boolean containsPart(Predicate<ProceduralPart> wanted) {
        if (wanted.test(this)) {
            return true;
        }
        List<ProceduralPart> pending = new ArrayList<>();
        appendInside(pending);
        for (int index = 0; index < pending.size(); index++) {
            ProceduralPart next = pending.get(index);
            if (wanted.test(next)) {
                return true;
            }
            next.appendInside(pending);
        }
        return false;
    }

    private void appendInside(List<ProceduralPart> parts) {
        if (children != null) {
            for (ProceduralPart child : children) {
                if (child != null) {
                    parts.add(child);
                }
            }
        }
        ProceduralPart copy = copied();
        if (copy != null) {
            parts.add(copy);
        }
        if (choose != null) {
            for (ProceduralChoice choice : choose) {
                if (choice != null && choice.part() != null) {
                    parts.add(choice.part());
                }
            }
        }
    }

    /** The part this one places copies of; null when it places none. */
    public ProceduralPart copied() {
        if (branches != null) {
            return branches.part();
        }
        if (cluster != null) {
            return cluster.part();
        }
        if (colony != null) {
            return colony.part();
        }
        return hand == null ? null : hand.part();
    }

    /** Whether nothing grows from this part at all, which leaves the spot empty when it is an alternative. */
    boolean isEmpty() {
        for (Function<ProceduralPart, Object> shape : SHAPES.values()) {
            if (isSet(shape.apply(this))) {
                return false;
            }
        }
        return (children == null || children.isEmpty()) && anchor().isBlank();
    }
}
