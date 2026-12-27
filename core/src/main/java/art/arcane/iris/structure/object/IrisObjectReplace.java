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

package art.arcane.iris.structure.object;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;

import art.arcane.iris.pack.validation.ContentGate;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.util.cache.AtomicCache;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import lombok.experimental.Accessors;

import java.util.LinkedHashMap;
import java.util.Map;

@Snippet("object-block-replacer")
@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
@Description("Find and replace object materials")
@Data
public class IrisObjectReplace {
    public static final int MIN_CHANCE = 0;
    public static final int MAX_CHANCE = 1;

    private final transient AtomicCache<KList<Wanted>> findData = new AtomicCache<>();
    private final transient AtomicCache<KList<NativeBlockState>> replaceData = new AtomicCache<>();
    @ArrayType(min = 1, type = IrisBlockData.class)
    @Required
    @Description("Find this block")
    private KList<IrisBlockData> find = new KList<>();
    @Required
    @Description("Replace it with this block palette")
    private IrisMaterialPalette replace = new IrisMaterialPalette();
    @Description("Exactly match the block data or not")
    private boolean exact = false;
    @MinNumber(MIN_CHANCE)
    @MaxNumber(MAX_CHANCE)
    @Description("Modifies the chance the block is replaced")
    private float chance = 1;

    public KList<Wanted> getFind(IrisData rdata) {
        return findData.aquire(() ->
        {
            KList<Wanted> b = new KList<>();

            for (IrisBlockData i : find) {
                NativeBlockState bx = i.getBlockDataOrPlaceholder(rdata);

                if (bx != null) {
                    b.add(new Wanted(IrisObjectShaping.materialKey(bx), exact ? properties(declaredState(i)) : Map.of()));
                }
            }

            return b;
        });
    }

    public NativeBlockState getReplace(RNG seed, double x, double y, double z, PackRuntime runtime) {
        return getReplace().get(seed, x, y, z, runtime);
    }

    /**
     * A match that stays the same block takes the properties its palette entry names and keeps the others, so a vault goes
     * on facing where it faced.
     */
    public NativeBlockState restate(NativeBlockState old, NativeBlockState to, IrisData rdata) {
        for (IrisBlockData i : replace.getPalette()) {
            if (i.getBlockData(rdata) == to) {
                NativeBlockState changed = old;
                for (Map.Entry<String, String> named : properties(declaredState(i)).entrySet()) {
                    changed = changed.withProperty(named.getKey(), named.getValue());
                }
                return changed;
            }
        }
        return to;
    }

    /**
     * Key-level mirror of the runtime find match, for the version-content gate: it has to decide whether a palette
     * key the server does not have is rewritten by this rule, and a missing key has no resolved state to compare.
     * Non-exact compares the base block; exact requires every property named by the find entry to match, like
     * {@link Wanted} does at runtime.
     */
    public boolean matchesState(String stateKey) {
        String state = ContentGate.normalizeState(stateKey);

        if (state == null) {
            return false;
        }

        String stateBase = ContentGate.baseKey(state);

        for (IrisBlockData f : find) {
            if (f == null) {
                continue;
            }

            String findState = ContentGate.normalizeState(declaredState(f));

            if (findState == null || !ContentGate.baseKey(findState).equals(stateBase)) {
                continue;
            }

            if (!exact || hasAll(properties(findState), state)) {
                return true;
            }
        }

        return false;
    }

    /** The find entry as one state string; {@code block} already carrying properties wins over the data map. */
    private static String declaredState(IrisBlockData block) {
        String declared = block.getBlock();

        if (declared == null) {
            return null;
        }

        return declared.indexOf('[') < 0 ? declared + block.computeProperties() : declared;
    }

    private static boolean hasAll(Map<String, String> required, String state) {
        return required.isEmpty() || properties(state).entrySet().containsAll(required.entrySet());
    }

    private static Map<String, String> properties(String state) {
        int open = state.indexOf('[');
        int close = state.lastIndexOf(']');

        if (open < 0 || close < open) {
            return Map.of();
        }

        Map<String, String> properties = new LinkedHashMap<>();

        for (String part : state.substring(open + 1, close).split(",")) {
            int split = part.indexOf('=');

            if (split > 0) {
                properties.put(part.substring(0, split).trim(), part.substring(split + 1).trim());
            }
        }

        return properties;
    }

    /**
     * What a find entry looks for: a block, and the properties the entry names when it is exact. The other properties may
     * be anything, so an ominous vault is found whichever way it faces.
     */
    public record Wanted(String material, Map<String, String> named) {
        public boolean matches(NativeBlockState state) {
            return IrisObjectShaping.materialKey(state).equals(material) && hasAll(named, state.key());
        }
    }
}
