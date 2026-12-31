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

import art.arcane.iris.generation.procedural.built.BuildRole;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.LocalReference;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.loading.IrisRegistrant;

import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;

@Description("A procedural object built from parts: stems, blobs, branches and clusters, each placing blocks of a role. Anything from a tree to a rock arch to a crystal-studded boulder. Iris bakes a pool of variants from it once. Place it from any object placement as procedural/<path>, or a single variant as procedural/<path>#<index>.")
public final class ProceduralObject extends IrisRegistrant {
    @MinNumber(PackLimits.MIN_PROCEDURAL_VARIANTS)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_VARIANTS)
    @Description("How many different variants to bake. More means more variety for a little memory.")
    private int variants = 6;

    @Description("The seed every variant is baked from. The same seed and settings always bake the same variants.")
    private long seed = 1337;

    @Required
    @Description("Define each named role once. A root part with no role uses the first material.")
    @ArrayType(type = ProceduralMaterial.class, min = 1)
    private List<ProceduralMaterial> materials = List.of();

    @Required
    @Description("The parts the object grows from, each starting at the object's base.")
    @ArrayType(type = ProceduralPart.class, min = 1)
    private List<ProceduralPart> parts = List.of();

    @Description("Named numbers parts share, rolled once per variant.")
    @ArrayType(type = ProceduralParam.class)
    private List<ProceduralParam> params = List.of();

    @Description("Sets of materials, one of which is drawn per variant.")
    @ArrayType(type = ProceduralTheme.class)
    private List<ProceduralTheme> themes = List.of();

    @Description("Modifiers in the order they change the shape, before painting, wear and decoration.")
    @ArrayType(type = ProceduralWarp.class)
    private List<ProceduralWarp> warps = List.of();

    @Description("How time has worn the object down.")
    private ProceduralWear wear;

    @Description("Blocks placed against the finished object, such as vines, moss or fruit.")
    @ArrayType(type = ProceduralDecoration.class)
    private List<ProceduralDecoration> decorations = List.of();

    @Description("If true a block is added wherever two blocks of the object would meet only at an edge or corner, so thin leaning shapes have no gaps. Leaves, plants, chains and pointed dripstone stay as they are. A part can set its own.")
    private boolean joined = false;

    @Description("If true leaves get the distances from wood vanilla needs to keep them. Leaves more than 6 blocks from wood are made persistent; this protects distant foliage. If false all leaves are persistent.")
    private boolean leafDecay = true;

    @Description("If true every block that can hold water is waterlogged, so coral stays alive.")
    private boolean waterlogged = false;

    @MinNumber(PackLimits.MIN_PROCEDURAL_SINK)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_SINK)
    @Description("Sinks the object into the ground by this fraction of its height.")
    private ProceduralValue sink = ProceduralValue.constant(0);

    @LocalReference("materials[].role")
    @Description("When set, ground the lowest layer of this material role on the terrain.")
    private String rootRole;

    @LocalReference("materials[].role")
    @Description("Role that yields to existing wood and structures during tree placement.")
    private String canopyRole;

    @MinNumber(PackLimits.MIN_PROCEDURAL_ROOT_EXTENSION)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_ROOT_EXTENSION)
    @Description("Maximum number of blocks roots may extend downward to reach solid ground.")
    private int rootExtension = 4;

    public String rootRole() { return rootRole; }
    public String canopyRole() { return canopyRole; }
    public int rootExtension() { return rootExtension; }

    @Override
    public String getFolderName() {
        return "procedural";
    }

    @Override
    public String getTypeName() {
        return "Procedural Object";
    }

    public int variants() {
        return variants;
    }

    public long seed() {
        return seed;
    }

    public List<ProceduralMaterial> materials() {
        return materials == null ? List.of() : Collections.unmodifiableList(materials);
    }

    /** The role of a root part that sets none: the first material's. */
    public String defaultRole() {
        return materials().isEmpty() ? "main" : materials().getFirst().role();
    }

    public List<ProceduralPart> parts() {
        return parts == null ? List.of() : Collections.unmodifiableList(parts);
    }

    /** Whether any part is a built one, so the roles of {@link BuildRole} paint too, written as a material or not. */
    public boolean hasBuiltParts() {
        return hasPart(part -> part.built() != null);
    }

    /** Whether where a part's blocks go depends on those of the parts before it. */
    boolean looksAtBlocks() {
        return !warps().isEmpty() || hasPart(part -> part.built() != null || part.object() != null
                || part.colony() != null && (part.colony().avoidance().highest() > 0 || part.colony().sunlight().highest() > 0)
                || part.cluster() != null && part.cluster().layout() == ClusterLayout.SURFACE);
    }

    boolean joinsAnything() {
        return joined || hasPart(part -> Boolean.TRUE.equals(part.joined()));
    }

    private boolean hasPart(Predicate<ProceduralPart> wanted) {
        if (parts != null) {
            for (ProceduralPart root : parts) {
                if (root != null && root.containsPart(wanted)) {
                    return true;
                }
            }
        }
        return false;
    }

    public List<ProceduralParam> params() {
        return params == null ? List.of() : Collections.unmodifiableList(params);
    }

    public List<ProceduralTheme> themes() {
        return themes == null ? List.of() : Collections.unmodifiableList(themes);
    }

    public List<ProceduralWarp> warps() {
        return warps == null ? List.of() : Collections.unmodifiableList(warps);
    }

    public ProceduralWear wear() {
        return wear;
    }

    public List<ProceduralDecoration> decorations() {
        return decorations == null ? List.of() : Collections.unmodifiableList(decorations);
    }

    public boolean joined() {
        return joined;
    }

    public boolean leafDecay() {
        return leafDecay;
    }

    public boolean waterlogged() {
        return waterlogged;
    }

    public ProceduralValue sink() {
        return sink == null ? ProceduralValue.constant(0) : sink;
    }
}
