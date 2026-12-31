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

package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.generation.procedural.part.ProceduralTheme;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Unset;
import art.arcane.iris.pack.schema.annotation.UnsetValue;
import art.arcane.iris.pack.validation.CompatAction;
import art.arcane.iris.pack.validation.CompatFinding;
import art.arcane.iris.structure.object.IrisObjectCompat;
import art.arcane.iris.structure.object.IrisObjectReplace;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.volmlib.util.math.RNG;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.SplittableRandom;

@Accessors(chain = true)
@NoArgsConstructor
@Description("A structure generated from rules. Set exactly one of town, compound, site, dungeon or assembly.")
@Data
public class IrisStructureLayout {
    @ArrayType(type = IrisLayoutField.class)
    @Description("Values from shared maps, given to every procedural object of the site before it calculates its own params.")
    private KList<IrisLayoutField> environment = new KList<>();

    @ArrayType(type = ProceduralTheme.class)
    @Description("Themes, one of which is drawn for the whole site and given to every procedural object in it. Empty leaves each object its own.")
    private KList<ProceduralTheme> themes = new KList<>();

    @MinNumber(PackLimits.MIN_LAYOUT_DECAY)
    @MaxNumber(PackLimits.MAX_LAYOUT_DECAY)
    @Description("How decayed the site is, from 0 (intact) to 1 (only foundations), rolled once per site. Unset leaves each object its own.")
    @Unset(UnsetValue.NONE)
    private ProceduralValue decay;

    @MinNumber(PackLimits.MIN_LAYOUT_APART)
    @MaxNumber(PackLimits.MAX_LAYOUT_APART)
    @Description("Blocks from the middle of this site to the middle of any other site that sets this too. The smaller number of the two counts, and the larger site stays. 0 lets sites stand side by side.")
    private int apart = 0;

    @Description("Buildings along streets around a center.")
    private IrisTownLayout town;

    @Description("Buildings inside a curtain wall with towers and a gate.")
    private IrisCompoundLayout compound;

    @Description("Objects in a ring, a grid, along an axis or scattered.")
    private IrisSiteLayout site;

    @Description("Rooms and corridors under the ground.")
    private IrisDungeonLayout dungeon;

    @Description("Saved objects joined door to door, on the surface or under it.")
    private IrisAssemblyLayout assembly;

    /** The layout that is set; null when none is. */
    public LayoutPlanner planner() {
        List<LayoutPlanner> set = planners();
        return set.isEmpty() ? null : set.getFirst();
    }

    /** Whether the pieces go into the land as it is, and take nothing of it away. */
    public boolean keepsLand() {
        return site != null && site.getGround() == SiteGround.KEEP;
    }

    /** Every layout that is set. A valid pack sets one. */
    public List<LayoutPlanner> planners() {
        List<LayoutPlanner> set = new ArrayList<>();
        for (LayoutPlanner planner : new LayoutPlanner[]{town, compound, site, dungeon, assembly}) {
            if (planner != null) {
                set.add(planner);
            }
        }
        return set;
    }

    /**
     * Takes the objects this server cannot place out of every piece.
     *
     * @param edit what the structure replaces in its objects
     * @param structure names the structure in the findings, which are added to {@code reasons}
     * @return what removed the last object of a layout that needs some; null when it can still be built
     */
    public CompatFinding dropMissingObjects(IrisData data, KList<IrisObjectReplace> edit, String structure, KList<CompatFinding> reasons) {
        KList<CompatFinding> dropped = new KList<>();
        boolean needed = false;
        boolean left = false;
        for (LayoutPlanner planner : planners()) {
            needed |= planner.needsObjects();
            for (IrisLayoutPiece piece : planner.pieces()) {
                piece.setPlace(IrisObjectCompat.survivors(piece.getPlace(), edit, data, structure, dropped));
                left |= !piece.getPlace().isEmpty();
            }
        }
        reasons.addAll(dropped);
        return !needed || left ? null : dropped.stream().filter(finding -> finding.action() == CompatAction.DROPPED).findFirst().orElse(null);
    }

    /** The theme and decay of the site {@code seed} plans, for every procedural object in it. */
    public ProceduralInputs style(long seed) {
        SplittableRandom seeds = new SplittableRandom(seed);
        RNG themeRng = new RNG(seeds.nextLong());
        RNG decayRng = new RNG(seeds.nextLong());
        ProceduralTheme theme = themes == null || themes.isEmpty() ? null : theme(themeRng);
        OptionalDouble worn = decay == null ? OptionalDouble.empty()
                : OptionalDouble.of(Math.clamp(decay.sample(decayRng, 0), 0, 1));
        return theme == null && worn.isEmpty() ? ProceduralInputs.NONE : new ProceduralInputs(Map.of(), theme, worn);
    }

    private ProceduralTheme theme(RNG rng) {
        int total = 0;
        for (ProceduralTheme theme : themes) {
            total += theme.weight();
        }
        int drawn = rng.nextInt(total);
        for (ProceduralTheme theme : themes) {
            drawn -= theme.weight();
            if (drawn < 0) {
                return theme;
            }
        }
        return themes.getLast();
    }
}
