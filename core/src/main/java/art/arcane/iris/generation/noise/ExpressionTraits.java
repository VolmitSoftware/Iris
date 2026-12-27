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
package art.arcane.iris.generation.noise;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * What the value of an expression depends on besides the point it is read at. Everything it reads is looked at with
 * it, and what cannot be told counts as a dependency.
 *
 * @param repeatable the same seed and point always give the same value, since no engine is read
 * @param seedFree every caller gets the same value, whatever its seed
 * @param ignoresY the second coordinate changes nothing
 */
record ExpressionTraits(boolean repeatable, boolean seedFree, boolean ignoresY) {
    private static final ExpressionTraits UNKNOWN = new ExpressionTraits(false, false, false);
    private static final ExpressionTraits NOISE = new ExpressionTraits(true, false, false);

    static ExpressionTraits of(IrisExpression expression, NoiseRuntime runtime) {
        return new Reader(runtime, new IdentityHashMap<>()).expression(expression);
    }

    static ExpressionTraits of(IrisGeneratorStyle style, NoiseRuntime runtime) {
        return new Reader(runtime, new IdentityHashMap<>()).style(style);
    }

    private record Reader(NoiseRuntime runtime, Map<IrisExpression, ExpressionTraits> read) {
        private ExpressionTraits expression(IrisExpression expression) {
            if (expression == null || expression.getClass() != IrisExpression.class) {
                return UNKNOWN;
            }
            // An expression that reads itself finds this entry.
            ExpressionTraits known = read.putIfAbsent(expression, UNKNOWN);
            if (known != null) {
                return known;
            }
            boolean repeatable = true;
            boolean seedFree = true;
            boolean ignoresY = !mentionsY(expression.getExpression());
            for (IrisExpressionLoad variable : expression.getVariables()) {
                if (variable.getEngineValue() != null || variable.getEngineStreamValue() != null) {
                    repeatable = false;
                    ignoresY = false;
                } else if (variable.getStyleValue() != null) {
                    ExpressionTraits style = style(variable.getStyleValue());
                    repeatable &= style.repeatable;
                    seedFree &= style.seedFree;
                    ignoresY &= style.ignoresY;
                }
            }
            for (IrisExpressionFunction function : expression.getFunctions()) {
                if (function.getEngineStreamValue() != null) {
                    repeatable = false;
                } else if (function.getStyleValue() != null) {
                    ExpressionTraits style = style(function.getStyleValue());
                    repeatable &= style.repeatable;
                    seedFree &= style.seedFree;
                }
            }
            ExpressionTraits traits = new ExpressionTraits(repeatable, seedFree, ignoresY);
            read.put(expression, traits);
            return traits;
        }

        private ExpressionTraits style(IrisGeneratorStyle style) {
            if (style.getClass() != IrisGeneratorStyle.class) {
                return UNKNOWN;
            }
            ExpressionTraits source = style.getExpression() == null ? NOISE : expression(runtime.loadExpression(style.getExpression()));
            // The bends, cells and stored grids of a style are rolled from its own seed or the caller's.
            boolean bare = style.getFracture() == null && style.getCellularFrequency() == 0D && style.getCacheSize() == 0;
            return new ExpressionTraits(source.repeatable && (style.getFracture() == null || style(style.getFracture()).repeatable),
                    style.isSeeded() || bare && source.seedFree, bare && source.ignoresY);
        }

        private static boolean mentionsY(String formula) {
            for (int index = 0; index < formula.length(); index++) {
                if ((formula.charAt(index) == 'y' || formula.charAt(index) == 'Y') && !isInsideName(formula, index)) {
                    return true;
                }
            }
            return false;
        }

        private static boolean isInsideName(String formula, int index) {
            char before = index == 0 ? ' ' : formula.charAt(index - 1);
            char after = index + 1 == formula.length() ? ' ' : formula.charAt(index + 1);
            return Character.isLetter(before) || before == '_' || Character.isLetterOrDigit(after) || after == '_';
        }
    }
}
