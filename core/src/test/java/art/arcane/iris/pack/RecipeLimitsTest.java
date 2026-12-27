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

package art.arcane.iris.pack;

import art.arcane.iris.generation.procedural.built.BuiltPart;
import art.arcane.iris.generation.procedural.part.HandArm;
import art.arcane.iris.generation.procedural.part.HandFinger;
import art.arcane.iris.generation.procedural.part.HandPalm;
import art.arcane.iris.generation.procedural.part.HandThumb;
import art.arcane.iris.generation.procedural.part.PartColony;
import art.arcane.iris.generation.procedural.part.PartField;
import art.arcane.iris.generation.procedural.part.PartHand;
import art.arcane.iris.generation.procedural.part.PartObject;
import art.arcane.iris.generation.procedural.part.ProceduralChoice;
import art.arcane.iris.generation.procedural.part.ProceduralObject;
import art.arcane.iris.generation.procedural.part.ProceduralTheme;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.generation.procedural.part.ProceduralWear;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.IntegerOptions;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.structure.layout.IrisStructureLayout;
import art.arcane.volmlib.util.documentation.Description;
import com.google.gson.Gson;
import org.junit.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class RecipeLimitsTest {
    private static final String RECIPE = "{\"materials\":[{\"role\":\"wall\"}],\"parts\":[%s]%s}";
    private static final Set<String> PACKAGES = Set.of(ProceduralObject.class.getPackageName(), BuiltPart.class.getPackageName(), IrisStructureLayout.class.getPackageName());
    /** Parts grown from lines and blobs have numbers that may be anything, so only these are held to have limits. */
    private static final Set<Class<?>> LIMITED_PARTS = Set.of(PartField.class, PartColony.class, PartHand.class, HandPalm.class, HandArm.class, HandThumb.class,
            HandFinger.class, PartObject.class, ProceduralChoice.class, ProceduralTheme.class, ProceduralWear.class);

    @Test
    public void aBuiltPartNamesTheNumberOutsideItsLimits() {
        assertPartRefused("box.width must be between 1 and 64", "\"box\":{\"width\":[3,65]}");
        assertPartRefused("box.height must be between 1 and 64", "\"box\":{\"height\":0}");
        assertPartRefused("box.depth must be between 1 and 64", "\"box\":{\"depth\":100}");
        assertPartRefused("box.taper must be between 0 and 64", "\"box\":{\"taper\":-0.5}");
        assertPartRefused("box.walls must be between 1 and 64", "\"box\":{\"walls\":0}");
        assertPartRefused("wall.length must be between 1 and 64", "\"wall\":{\"length\":80}");
        assertPartRefused("wall.height must be between 1 and 64", "\"wall\":{\"height\":80}");
        assertPartRefused("wall.thickness must be between 1 and 64", "\"wall\":{\"thickness\":0}");
        assertPartRefused("wall.pillars must be between 2 and 64", "\"wall\":{\"pillars\":1}");
        assertPartRefused("wall.broken must be between 0 and 1", "\"wall\":{\"broken\":-1}");
        assertPartRefused("wall.openings[0].count must be between 0 and 64", "\"wall\":{\"openings\":[{\"count\":-1}]}");
        assertPartRefused("wall.openings[0].width must be between 1 and 64", "\"wall\":{\"openings\":[{\"width\":0}]}");
        assertPartRefused("wall.openings[0].height must be between 1 and 64", "\"wall\":{\"openings\":[{\"height\":0}]}");
        assertPartRefused("wall.openings[0].sill must be between 0 and 64", "\"wall\":{\"openings\":[{\"sill\":-2}]}");
        assertPartRefused("roof.width must be between 1 and 64", "\"roof\":{\"width\":0}");
        assertPartRefused("roof.depth must be between 1 and 64", "\"roof\":{\"depth\":70}");
        assertPartRefused("roof.pitch must be between 0.25 and 4", "\"roof\":{\"pitch\":[0.1,1]}");
        assertPartRefused("roof.overhang must be between 0 and 3", "\"roof\":{\"overhang\":4}");
        assertPartRefused("roof.flare must be between 0 and 64", "\"roof\":{\"flare\":-1}");
        assertPartRefused("roof.parapet must be between 0 and 9", "\"roof\":{\"parapet\":10}");
        assertPartRefused("steps.height must be between 1 and 64", "\"steps\":{\"height\":65}");
        assertPartRefused("steps.width must be between 1 and 64", "\"steps\":{\"width\":0}");
        assertPartRefused("blocks[1].right must be between -64 and 64", "\"blocks\":[{},{\"right\":-65}]");
        assertPartRefused("blocks[0].up must be between -64 and 64", "\"blocks\":[{\"up\":65}]");
        assertPartRefused("blocks[0].out must be between -64 and 64", "\"blocks\":[{\"out\":65}]");
        assertPartRefused("drawing.layers[0].height must be between 1 and 128", "\"drawing\":{\"layers\":[{\"height\":129}]}");
        assertPartRefused("drawing.layers[1].right must be between 0 and 128", "\"drawing\":{\"layers\":[{},{\"right\":-1}]}");
        assertPartRefused("drawing.layers[0].out must be between 0 and 128", "\"drawing\":{\"layers\":[{\"out\":-1}]}");
    }

    @Test
    public void aBuildingNamesTheNumberOutsideItsLimits() {
        assertPartRefused("building.width must be between 5 and 64", "\"building\":{\"width\":4}");
        assertPartRefused("building.depth must be between 5 and 64", "\"building\":{\"depth\":65}");
        assertPartRefused("building.storeys must be between 1 and 12", "\"building\":{\"storeys\":[1,20]}");
        assertPartRefused("building.wingStoreys must be between 1 and 12", "\"building\":{\"wingStoreys\":0}");
        assertPartRefused("building.storeyHeight must be between 4 and 9", "\"building\":{\"storeyHeight\":3}");
        assertPartRefused("building.raised must be between 0 and 3", "\"building\":{\"raised\":4}");
        assertPartRefused("building.jetty must be between 0 and 1", "\"building\":{\"jetty\":2}");
        assertPartRefused("building.taper must be between 0 and 1", "\"building\":{\"taper\":2}");
        assertPartRefused("building.crown must be between 0 and 1", "\"building\":{\"crown\":2}");
        assertPartRefused("building.lean must be between 0 and 3", "\"building\":{\"lean\":4}");
        assertPartRefused("building.sway must be between 0 and 2", "\"building\":{\"sway\":3}");
        assertPartRefused("building.swell must be between 0 and 2", "\"building\":{\"swell\":[1,3]}");
        assertPartRefused("building.foot must be between 0 and 4", "\"building\":{\"foot\":5}");
        assertPartRefused("building.skirt must be between 0 and 3", "\"building\":{\"skirt\":4}");
        assertPartRefused("building.oriels must be between 0 and 1", "\"building\":{\"oriels\":2}");
        assertPartRefused("building.galleries must be between 0 and 1", "\"building\":{\"galleries\":2}");
        assertPartRefused("building.attic must be between 0 and 1", "\"building\":{\"attic\":2}");
        assertPartRefused("building.slantedWindows must be between 0 and 1", "\"building\":{\"slantedWindows\":2}");
        assertPartRefused("building.chimneys[0].width must be between 1 and 3", "\"building\":{\"chimneys\":[{\"width\":4}]}");
        assertPartRefused("building.chimneys[1].rise must be between 0 and 12", "\"building\":{\"chimneys\":[{},{\"rise\":13}]}");
        assertPartRefused("building.bay must be between 1 and 9", "\"building\":{\"bay\":10}");
        assertPartRefused("building.roomSize must be between 6 and 4096", "\"building\":{\"roomSize\":5}");
        assertPartRefused("building.balcony must be between 0 and 1", "\"building\":{\"balcony\":2}");
        assertPartRefused("building.leanTo must be between 0 and 1", "\"building\":{\"leanTo\":-1}");
        assertPartRefused("building.windows[0].width must be between 1 and 9", "\"building\":{\"windows\":[{\"width\":0}]}");
        assertPartRefused("building.windows[0].height must be between 1 and 9", "\"building\":{\"windows\":[{\"height\":10}]}");
        assertPartRefused("building.windows[1].chance must be between 0 and 1", "\"building\":{\"windows\":[{},{\"chance\":3}]}");
        assertPartRefused("building.doors[0].width must be between 1 and 3", "\"building\":{\"doors\":[{\"width\":7}]}");
        assertPartRefused("building.rooms[0].weight must be between 1 and 1000", "\"building\":{\"rooms\":[{\"weight\":0}]}");
        assertPartRefused("building.rooms[0].least must be between 0 and 256", "\"building\":{\"rooms\":[{\"least\":-1}]}");
        assertPartRefused("building.rooms[0].most must be between 0 and 256", "\"building\":{\"rooms\":[{\"most\":300}]}");
        assertPartRefused("building.rooms[0].smallest must be between 1 and 4096", "\"building\":{\"rooms\":[{\"smallest\":0}]}");
        assertPartRefused("building.rooms[0].largest must be between 0 and 4096", "\"building\":{\"rooms\":[{\"largest\":5000}]}");
        assertPartRefused("building.rooms[0].furniture[0].count must be between 0 and 64", "\"building\":{\"rooms\":[{\"furniture\":[{\"count\":65}]}]}");
        assertPartRefused("building.rooms[0].furniture[0].row must be between 1 and 64", "\"building\":{\"rooms\":[{\"furniture\":[{\"row\":0}]}]}");
        assertPartRefused("building.rooms[0].furniture[0].chance must be between 0 and 1", "\"building\":{\"rooms\":[{\"furniture\":[{\"chance\":2}]}]}");
    }

    @Test
    public void whatGrowsNamesTheNumberOutsideItsLimits() {
        assertPartRefused("field.radius must be between 0.5 and 96", "\"field\":{\"radius\":120}");
        assertPartRefused("field.height must be between -256 and 256", "\"field\":{\"height\":-300}");
        assertPartRefused("field.profile must be between 0 and 2", "\"field\":{\"profile\":[[0,1],[1,-1]]}");
        assertPartRefused("field.facing must be between -360 and 360", "\"field\":{\"facing\":[0,720]}");
        assertPartRefused("field.lean must be between -256 and 256", "\"field\":{\"lean\":300}");
        assertPartRefused("field.scale must be between 1 and 256", "\"field\":{\"scale\":0}");
        assertPartRefused("field.layer must be between 1 and 256", "\"field\":{\"layer\":0}");
        assertPartRefused("field.holeSize must be between 1 and 256", "\"field\":{\"holeSize\":0}");
        assertPartRefused("field.shell must be between 0 and 256", "\"field\":{\"shell\":-1}");
        assertPartRefused("field.terraces must be between 0 and 256", "\"field\":{\"terraces\":-1}");
        assertPartRefused("colony.radius must be between 0.5 and 96", "\"colony\":{\"radius\":0}");
        assertPartRefused("colony.height must be between 1 and 256", "\"colony\":{\"height\":0}");
        assertPartRefused("colony.profile must be between 0 and 2", "\"colony\":{\"profile\":3}");
        assertPartRefused("colony.sweep must be between -256 and 256", "\"colony\":{\"sweep\":300}");
        assertPartRefused("colony.trunk must be between 0 and 256", "\"colony\":{\"trunk\":300}");
        assertPartRefused("colony.trunkRadius must be between 0 and 256", "\"colony\":{\"trunkRadius\":300}");
        assertPartRefused("colony.spacing must be between 1 and 256", "\"colony\":{\"spacing\":0.5}");
        assertPartRefused("colony.reach must be between 1 and 256", "\"colony\":{\"reach\":300}");
        assertPartRefused("colony.droop must be between -2 and 2", "\"colony\":{\"droop\":3}");
        assertPartRefused("colony.pitch must be between -90 and 90", "\"colony\":{\"pitch\":120}");
        assertPartRefused("colony.azimuth must be between -360 and 360", "\"colony\":{\"azimuth\":400}");
        assertPartRefused("colony.facing must be between -360 and 360", "\"colony\":{\"facing\":-400}");
        assertPartRefused("hand.size must be between 2 and 128", "\"hand\":{\"size\":[12,130]}");
        assertPartRefused("hand.fingers must be between 0 and 8", "\"hand\":{\"fingers\":9}");
        assertPartRefused("hand.curl must be between -1 and 1.5", "\"hand\":{\"curl\":2}");
        assertPartRefused("hand.buried must be between 0 and 2.8", "\"hand\":{\"buried\":3}");
        assertPartRefused("hand.thumb.missing must be between 0 and 1", "\"hand\":{\"thumb\":{\"missing\":2}}");
        assertPartRefused("hand.each[1].finger must be between 1 and 8", "\"hand\":{\"each\":[{\"finger\":1},{\"finger\":0}]}");
        assertPartRefused("hand.arm.elbows must be between 0 and 6", "\"hand\":{\"arm\":{\"elbows\":7}}");
        assertPartRefused("hand.palm.width must be between 0 and 4", "\"hand\":{\"palm\":{\"width\":5}}");
        assertPartRefused("hand.part.wall.broken must be between 0 and 1", "\"hand\":{\"part\":{\"wall\":{\"broken\":2}}}");
        assertPartRefused("cluster.facing must be between -360 and 360", "\"cluster\":{\"facing\":400,\"part\":{}}");
        assertPartRefused("cluster.rows must be between 1 and 256", "\"cluster\":{\"rows\":0,\"part\":{}}");
        assertPartRefused("cluster.spacing must be between 0 and 256", "\"cluster\":{\"spacing\":-1,\"part\":{}}");
        assertPartRefused("cluster.part.object.facing must be between -360 and 360", "\"cluster\":{\"part\":{\"object\":{\"place\":[\"hut\"],\"facing\":400}}}");
        assertPartRefused("choose[0].weight must be between 1 and 1000", "\"choose\":[{\"weight\":0,\"part\":{}}]");
        assertPartRefused("colony.part.wall.broken must be between 0 and 1", "\"colony\":{\"part\":{\"wall\":{\"broken\":2}}}");
        assertPartRefused("children[0].density must be between 0 and 1", "\"stem\":{},\"children\":[{\"density\":2,\"blob\":{}}]");
    }

    @Test
    public void theRecipeItselfNamesTheNumberOutsideItsLimits() {
        assertRefused("wear.decay must be between 0 and 1", "", ",\"wear\":{\"decay\":[0.5,1.5]}");
        assertRefused("wear.rubble must be between 0 and 1", "", ",\"wear\":{\"rubble\":-0.1}");
        assertRefused("wear.overgrowth[0].chance must be between 0 and 1", "", ",\"wear\":{\"overgrowth\":[{\"chance\":2}]}");
        assertRefused("themes[0].weight must be between 1 and 1000", "", ",\"themes\":[{\"weight\":2000,\"materials\":[{\"role\":\"wall\"}]}]");
        assertRefused("variants must be between 1 and 64", "", ",\"variants\":0");
        assertRefused("sink must be between 0 and 1", "", ",\"sink\":2");
        assertRefused("rootExtension must be between 0 and 16", "", ",\"rootExtension\":17");
    }

    @Test
    public void numbersInsideTheirLimitsAndNumbersFromParamsPass() {
        RecipeLimits.check(recipe("{\"box\":{\"width\":[1,64],\"taper\":0.25},\"children\":[null,{\"roof\":{\"pitch\":4}}]}",
                ",\"wear\":{\"decay\":1,\"rubble\":0}"));
        RecipeLimits.check(recipe("{\"box\":{\"width\":[1,{\"param\":\"wide\"}],\"height\":{\"param\":\"wide\",\"times\":-9}}}",
                ",\"params\":[{\"name\":\"wide\",\"value\":900}]"));
    }

    @Test
    public void everyNumberOfABuiltPartOrALayoutHasLimits() {
        List<String> open = new ArrayList<>();
        for (Class<?> type : settings()) {
            boolean limited = !type.getPackageName().equals(ProceduralObject.class.getPackageName()) || LIMITED_PARTS.contains(type);
            for (Field field : type.getDeclaredFields()) {
                if (limited && isNumber(field) && !field.isAnnotationPresent(IntegerOptions.class)
                        && !(field.isAnnotationPresent(MinNumber.class) && field.isAnnotationPresent(MaxNumber.class))) {
                    open.add(type.getSimpleName() + "." + field.getName());
                }
            }
        }
        assertEquals(List.of(), open);
    }

    @Test
    public void everyDefaultKeepsToItsLimits() throws ReflectiveOperationException {
        List<String> outside = new ArrayList<>();
        int checked = 0;
        for (Class<?> type : settings()) {
            Constructor<?> constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            Object defaults = constructor.newInstance();
            for (Field field : type.getDeclaredFields()) {
                field.setAccessible(true);
                Object value = isNumber(field) ? field.get(defaults) : null;
                double[] ends = value instanceof ProceduralValue rolled ? new double[]{rolled.lowest(), rolled.highest()}
                        : value instanceof Number number ? new double[]{number.doubleValue(), number.doubleValue()} : null;
                if (ends != null && NumberLimits.problem(field, ends[0], ends[1]) != null) {
                    outside.add(type.getSimpleName() + "." + field.getName());
                }
                checked += ends == null ? 0 : 1;
            }
        }
        assertEquals(List.of(), outside);
        assertTrue("only " + checked, checked > 150);
    }

    /** Every class a recipe or a layout is read into. */
    private static Set<Class<?>> settings() {
        Set<Class<?>> found = new LinkedHashSet<>();
        Deque<Class<?>> left = new ArrayDeque<>(List.of(ProceduralObject.class, IrisStructureLayout.class));
        while (!left.isEmpty()) {
            Class<?> type = left.remove();
            if (type.isEnum() || type == ProceduralValue.class || !PACKAGES.contains(type.getPackageName()) || !found.add(type)) {
                continue;
            }
            for (Field field : type.getDeclaredFields()) {
                if (field.isAnnotationPresent(Description.class)) {
                    left.add(typeOf(field));
                }
            }
        }
        return found;
    }

    private static boolean isNumber(Field field) {
        Class<?> type = typeOf(field);
        return field.isAnnotationPresent(Description.class)
                && (type == ProceduralValue.class || Number.class.isAssignableFrom(type) || type.isPrimitive() && type != boolean.class);
    }

    private static Class<?> typeOf(Field field) {
        ArrayType list = field.getAnnotation(ArrayType.class);
        return list == null ? field.getType() : list.type();
    }

    private static void assertPartRefused(String message, String part) {
        assertRefused("parts[0]." + message, part, "");
    }

    private static void assertRefused(String message, String part, String settings) {
        ProceduralObject recipe = recipe("{" + part + "}", settings);
        assertEquals(message, assertThrows(message, IllegalArgumentException.class, () -> RecipeLimits.check(recipe)).getMessage());
    }

    private static ProceduralObject recipe(String part, String settings) {
        return new Gson().fromJson(RECIPE.formatted(part, settings), ProceduralObject.class);
    }
}
