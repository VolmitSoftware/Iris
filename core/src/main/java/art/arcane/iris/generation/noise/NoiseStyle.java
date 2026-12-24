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

package art.arcane.iris.generation.noise;

import art.arcane.volmlib.util.documentation.Description;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.noise.CNGFactory;
import art.arcane.volmlib.util.noise.NoiseType;
import art.arcane.volmlib.util.stream.ProceduralStream;
@Description("Styles of noise")
public enum NoiseStyle {
    @Description("Always 1.")
    FLAT(rng -> new CNG(rng, NoiseType.FLAT, 1D, 1), NoiseType.FLAT),

    @Description("A new random value for every block, like TV static. For scattering blocks, not for terrain.")
    STATIC(rng -> new CNG(rng, NoiseType.WHITE, 1D, 1), NoiseType.WHITE),

    @Description("Smooth, round hills and hollows of one size. The cheapest smooth noise.")
    SIMPLEX(rng -> new CNG(rng, 1D, 1)),

    @Description("Soft shapes with finer and finer detail on top: SIMPLEX with 4 octaves.")
    CLOUDS(rng -> new CNG(rng, 1D, 4)),

    @Description("Flat patches of random height that melt into each other.")
    CLOVER(rng -> new CNG(rng, NoiseType.CLOVER, 1D, 1).bake(), NoiseType.CLOVER),

    @Description("SIMPLEX pulled into wisps and folds. The signature noise of Iris.")
    IRIS(rng -> CNG.signature(rng)),

    @Description("Broad flowing folds, calmer and wider than IRIS.")
    NOWHERE(rng -> CNG.signaturePerlin(rng).bake()),

    @Description("Long flowing lines, like ripples on water.")
    FRACTAL_WATER(rng -> new CNG(rng, 1D, 1).fractureWith(new CNG(rng.nextParallelRNG(1), NoiseType.FRACTAL_FBM_SIMPLEX, 1D, 4).scale(0.06), 5000), NoiseType.FRACTAL_FBM_SIMPLEX),

    @Description("Dense curls and swirls, like smoke. Rough as terrain.")
    FRACTAL_SMOKE(rng -> new CNG(rng, 1D, 1).fractureWith(new CNG(rng.nextParallelRNG(1), NoiseType.FRACTAL_BILLOW_SIMPLEX, 1D, 5).scale(0.2), 1000), NoiseType.FRACTAL_BILLOW_SIMPLEX),

    @Description("Bundles of curved streaks that turn around cell borders.")
    SIMPLEX_VASCULAR(rng -> new CNG(rng.nextParallelRNG(1), NoiseType.SIMPLEX, 1D, 1).scale(1).fractureWith(new CNG(rng.nextParallelRNG(8), NoiseType.VASCULAR, 1D, 1).scale(1), 200), NoiseType.SIMPLEX),

    @Description("SIMPLEX broken along cell borders, like shifted glass.")
    SIMPLEX_CELLS(rng -> new CNG(rng.nextParallelRNG(1), NoiseType.SIMPLEX, 1D, 1).scale(1).fractureWith(new CNG(rng.nextParallelRNG(8), NoiseType.CELLULAR, 1D, 1).scale(1), 200), NoiseType.SIMPLEX),

    @Description("Rounded pillows with narrow creases between them.")
    FRACTAL_BILLOW_SIMPLEX(rng -> new CNG(rng, NoiseType.FRACTAL_BILLOW_SIMPLEX, 1D, 1), NoiseType.FRACTAL_BILLOW_SIMPLEX),

    @Description("Puffed bumps with sharp creases and fine detail: FRACTAL_BILLOW_SIMPLEX with 4 octaves.")
    BILLOWS(rng -> new CNG(rng, NoiseType.FRACTAL_BILLOW_SIMPLEX, 1D, 4), NoiseType.FRACTAL_BILLOW_SIMPLEX),

    @Description("FRACTAL_BILLOW_SIMPLEX with creases bent like IRIS.")
    FRACTAL_BILLOW_IRIS(rng -> CNG.signature(rng, NoiseType.FRACTAL_BILLOW_SIMPLEX), NoiseType.FRACTAL_BILLOW_SIMPLEX),

    @Description("Narrow connected ridges around rounded hollows.")
    FRACTAL_RM_SIMPLEX(rng -> new CNG(rng, NoiseType.FRACTAL_RIGID_MULTI_SIMPLEX, 1D, 1), NoiseType.FRACTAL_RIGID_MULTI_SIMPLEX),

    @Description("Ridge lines drawn out into long flowing curves.")
    NOWHERE_SUPERFRACTAL(rng -> CNG.signaturePerlin(rng, NoiseType.FRACTAL_RIGID_MULTI_SIMPLEX).bake(), NoiseType.FRACTAL_RIGID_MULTI_SIMPLEX),

    @Description("Straight-edged cells, each with its own level height.")
    CELLULAR(rng -> new CNG(rng, NoiseType.CELLULAR, 1D, 1), NoiseType.CELLULAR),

    @Description("Level cells with ragged, wavy borders.")
    CELLULAR_IRIS(rng -> CNG.signature(rng, NoiseType.CELLULAR), NoiseType.CELLULAR),

    @Description("Level cells melted into long curved patches, like camouflage.")
    NOWHERE_CELLULAR(rng -> CNG.signaturePerlin(rng, NoiseType.CELLULAR).bake(), NoiseType.CELLULAR),

    @Description("A peak in the middle of every cell that falls to 0 at its border.")
    CELLULAR_HEIGHT(rng -> new CNG(rng, NoiseType.CELLULAR_HEIGHT, 1D, 1), NoiseType.CELLULAR_HEIGHT),

    @Description("Cell peaks with folded, wavy slopes.")
    CELLULAR_HEIGHT_IRIS(rng -> CNG.signature(rng, NoiseType.CELLULAR_HEIGHT), NoiseType.CELLULAR_HEIGHT),

    @Description("A net of ridges along the cell borders, with a hollow in every cell.")
    VASCULAR(rng -> new CNG(rng, NoiseType.VASCULAR, 1D, 1), NoiseType.VASCULAR),

    @Description("The border net of VASCULAR with folded, wavy lines.")
    VASCULAR_IRIS(rng -> CNG.signature(rng, NoiseType.VASCULAR), NoiseType.VASCULAR),

    @Description("The border net of VASCULAR drawn out into long flowing curves.")
    NOWHERE_VASCULAR(rng -> CNG.signaturePerlin(rng, NoiseType.VASCULAR).bake(), NoiseType.VASCULAR),

    @Description("Large overlapping blocks like tinted glass, with straight edges in every direction.")
    SHARDS(rng -> new CNG(rng, NoiseType.SHARDS, 1D, 1), NoiseType.SHARDS),

    @Description("Round pits that press against each other, with walls between them.")
    GLOB(rng -> new CNG(rng, NoiseType.GLOB, 1D, 1), NoiseType.GLOB),

    @Description("Regular hexagons, each with one level height. Neighbours are close in height.")
    HEXAGON(rng -> new CNG(rng, NoiseType.HEXAGON, 1D, 1), NoiseType.HEXAGON),

    @Description("Large whole hexagons next to hexagons divided into many small ones.")
    HEX_RANDOM_SIZE(rng -> new CNG(rng, NoiseType.HEX_RANDOM_SIZE, 1D, 1), NoiseType.HEX_RANDOM_SIZE),

    @Description("Hexagons filled with smaller hexagons, over and over, on a soft height field.")
    HEX_JAMES(rng -> new CNG(rng, NoiseType.HEX_JAMES, 1D, 1), NoiseType.HEX_JAMES),

    @Description("Triangles made of smaller triangles, in rows.")
    SIERPINSKI_TRIANGLE(rng -> new CNG(rng, NoiseType.SIERPINSKI_TRIANGLE, 1D, 1), NoiseType.SIERPINSKI_TRIANGLE),

    @Description("Warped gyroid sheets form rounded mazes in 2D and interconnected labyrinths in 3D.")
    GYROID(rng -> new CNG(rng, NoiseType.GYROID, 1D, 1), NoiseType.GYROID),

    @Description("Fivefold wave interference forms non-repeating stars, rosettes, and crystalline contours.")
    QUASICRYSTAL(rng -> new CNG(rng, NoiseType.QUASICRYSTAL, 1D, 1), NoiseType.QUASICRYSTAL),

    @Description("Connected quarter-circle ribbons form tiled loops that twist continuously through height.")
    TRUCHET(rng -> new CNG(rng, NoiseType.TRUCHET, 1D, 1), NoiseType.TRUCHET),

    @Description("Scattered bowls with raised rims form crater fields in 2D and hollow shells in 3D.")
    CRATER(rng -> new CNG(rng, NoiseType.CRATER, 1D, 1), NoiseType.CRATER),

    @Description("Seeded spiral arms form swirling eddies in 2D and winding funnels in 3D.")
    VORTEX(rng -> new CNG(rng, NoiseType.VORTEX, 1D, 1), NoiseType.VORTEX),

    @Description("Seeded crescent dunes with asymmetric slopes and smooth height-dependent drift.")
    DUNE(rng -> new CNG(rng, NoiseType.DUNE, 1D, 1), NoiseType.DUNE),

    @Description("Folded sedimentary bands with varying thickness through the volume.")
    STRATA(rng -> new CNG(rng, NoiseType.STRATA, 1D, 1), NoiseType.STRATA),

    @Description("Distorted growth rings and knot-like forms with variation through height.")
    WOOD(rng -> new CNG(rng, NoiseType.WOOD, 1D, 1), NoiseType.WOOD),

    @Description("Seeded oriented wave packets form a sparse directional ripple texture.")
    GABOR(rng -> new CNG(rng, NoiseType.GABOR, 1D, 1), NoiseType.GABOR),

    @Description("Turbulent stone veins separate broad smooth regions.")
    MARBLE(rng -> new CNG(rng, NoiseType.MARBLE, 1D, 1), NoiseType.MARBLE),

    @Description("Overlapping scalloped scales form a seeded tiled surface.")
    SCALES(rng -> new CNG(rng, NoiseType.SCALES, 1D, 1), NoiseType.SCALES),

    @Description("Standing-wave nodes form plate-like figures that change through height.")
    CHLADNI(rng -> new CNG(rng, NoiseType.CHLADNI, 1D, 1), NoiseType.CHLADNI),

    @Description("Mirrored wedge motifs repeat at a local scale with seeded variation.")
    KALEIDOSCOPE(rng -> new CNG(rng, NoiseType.KALEIDOSCOPE, 1D, 1), NoiseType.KALEIDOSCOPE),

    @Description("Recursive cubic voids form a three-dimensional sponge with square-hole slices.")
    MENGER_SPONGE(rng -> new CNG(rng, NoiseType.MENGER_SPONGE, 1D, 1), NoiseType.MENGER_SPONGE),

    @Description("Orthogonal tracks and ring pads form connected circuits that shift through height.")
    CIRCUIT(rng -> new CNG(rng, NoiseType.CIRCUIT, 1D, 1), NoiseType.CIRCUIT),

    @Description("Broad level shelves at six heights, joined by gentle ramps. About 60% of the area is truly level.")
    PLATEAU(rng -> new CNG(rng, NoiseType.PLATEAU, 1D, 1), NoiseType.PLATEAU),

    @Description("Mesa steps: level treads with steep risers and ragged outlines.")
    TERRACE(rng -> new CNG(rng, NoiseType.TERRACE, 1D, 1), NoiseType.TERRACE),

    @Description("Stacked slabs with cut-out edges: level tops and sudden drops. Overhanging shelves in 3D.")
    LEDGES(rng -> new CNG(rng, NoiseType.LEDGES, 1D, 1), NoiseType.LEDGES),

    @Description("Level blocks shifted up and down along long straight breaks.")
    FAULTS(rng -> new CNG(rng, NoiseType.FAULTS, 1D, 1), NoiseType.FAULTS),

    @Description("Six-sided basalt columns whose flat tops climb in steps along a slow slope.")
    COLUMNS(rng -> new CNG(rng, NoiseType.COLUMNS, 1D, 1), NoiseType.COLUMNS),

    @Description("Wide bowls with level floors at different heights and broad soft rims.")
    BASIN(rng -> new CNG(rng, NoiseType.BASIN, 1D, 1), NoiseType.BASIN),

    @Description("Level ground broken by round pits with steep walls. The opposite of KARST.")
    SINKHOLES(rng -> new CNG(rng, NoiseType.SINKHOLES, 1D, 1), NoiseType.SINKHOLES),

    @Description("A level top cut by winding channels that branch into shallower side channels.")
    RAVINE(rng -> new CNG(rng, NoiseType.RAVINE, 1D, 1), NoiseType.RAVINE),

    @Description("A level plain with shallow channels that split and join again around islands.")
    BRAIDED(rng -> new CNG(rng, NoiseType.BRAIDED, 1D, 1), NoiseType.BRAIDED),

    @Description("Level cells walled in by low rims, like dried mud or salt pans.")
    POLYGONS(rng -> new CNG(rng, NoiseType.POLYGONS, 1D, 1), NoiseType.POLYGONS),

    @Description("Groups of steep towers and cones with open level ground between them.")
    KARST(rng -> new CNG(rng, NoiseType.KARST, 1D, 1), NoiseType.KARST),

    @Description("Soft, rounded domes of mixed size with level gaps.")
    MOUNDS(rng -> new CNG(rng, NoiseType.MOUNDS, 1D, 1), NoiseType.MOUNDS),

    @Description("Low stretched hills lined up like a school of fish, with level ground between them.")
    DRUMLINS(rng -> new CNG(rng, NoiseType.DRUMLINS, 1D, 1), NoiseType.DRUMLINS),

    @Description("One-sided hills that all face the same way: a long gentle back slope and a steep front.")
    CUESTA(rng -> new CNG(rng, NoiseType.CUESTA, 1D, 1), NoiseType.CUESTA),

    @Description("Broken plates tilted against each other, with pressure ridges along the seams.")
    PLATES(rng -> new CNG(rng, NoiseType.PLATES, 1D, 1), NoiseType.PLATES),

    @Description("Long connected mountain chains with passes, and level ground between them.")
    RANGES(rng -> new CNG(rng, NoiseType.RANGES, 1D, 1), NoiseType.RANGES),

    @Description("Rough, ridged peaks above calm, nearly flat valley floors.")
    ALPINE(rng -> new CNG(rng, NoiseType.ALPINE, 1D, 1), NoiseType.ALPINE),

    @Description("Ridges and slopes cut by gullies that run downhill.")
    ERODED(rng -> new CNG(rng, NoiseType.ERODED, 1D, 1), NoiseType.ERODED),

    @Description("Broken ring islands around calm shallow lagoons.")
    ATOLLS(rng -> new CNG(rng, NoiseType.ATOLLS, 1D, 1), NoiseType.ATOLLS),

    @Description("Fine wind-cut ridges that all run the same way.")
    SASTRUGI(rng -> new CNG(rng, NoiseType.SASTRUGI, 1D, 1), NoiseType.SASTRUGI),

    @Description("A soft mask, 0 or 1 almost everywhere. Use it to mix two other noises.")
    PATCHES(rng -> new CNG(rng, NoiseType.PATCHES, 1D, 1), NoiseType.PATCHES),

    @Description("Winding threads that thicken, thin out and end. Round tubes in 3D.")
    VEINS(rng -> new CNG(rng, NoiseType.VEINS, 1D, 1), NoiseType.VEINS);

    private final CNGFactory f;
    private final NoiseType type;

    NoiseStyle(CNGFactory f) {
        this(f, NoiseType.SIMPLEX);
    }

    NoiseStyle(CNGFactory f, NoiseType type) {
        this.f = f;
        this.type = type;
    }

    public ProceduralStream<Double> stream(RNG seed) {
        return create(seed).stream();
    }

    public ProceduralStream<Double> stream(long seed) {
        return create(new RNG(seed)).stream();
    }

    public CNG create(RNG seed) {
        CNG cng = f.create(seed).bake().scale(type.getCoordinateScale()).bake();
        return cng;
    }

    public IrisGeneratorStyle style() {
        return new IrisGeneratorStyle(this);
    }
}
