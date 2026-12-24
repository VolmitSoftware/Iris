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

package art.arcane.iris.probe.browser.compile;

import org.teavm.dependency.DependencyInfo;
import org.teavm.model.BasicBlockReader;
import org.teavm.model.ClassReader;
import org.teavm.model.FieldReader;
import org.teavm.model.FieldReference;
import org.teavm.model.ElementModifier;
import org.teavm.model.MethodReader;
import org.teavm.model.MethodReference;
import org.teavm.model.ValueType;
import org.teavm.model.VariableReader;
import org.teavm.model.instructions.AbstractInstructionReader;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Finds what the module asks of a partly read type although nobody reads it from the pack. It would get the default
 * and draw something else than Iris.
 */
final class UnreadProperties extends AbstractInstructionReader {
    // They look at the whole object and decide nothing about it.
    private static final Set<String> COMPARISONS = Set.of("equals", "hashCode", "toString");

    private final Map<Class<?>, List<String>> parts;
    private final TreeSet<String> found = new TreeSet<>();
    private final DependencyInfo module;
    private MethodReference reader;

    private UnreadProperties(DependencyInfo module, Map<Class<?>, List<String>> parts) {
        this.module = module;
        this.parts = parts;
    }

    static TreeSet<String> in(DependencyInfo module, Map<Class<?>, List<String>> parts) {
        UnreadProperties unread = new UnreadProperties(module, parts);
        for (MethodReference method : module.getReachableMethods()) {
            unread.read(method);
        }
        return unread.found;
    }

    private void read(MethodReference reference) {
        ClassReader owner = module.getClassSource().get(reference.getClassName());
        MethodReader method = owner == null ? null : owner.getMethod(reference.getDescriptor());
        if (method == null || method.getProgram() == null || COMPARISONS.contains(method.getName())) {
            return;
        }
        reader = reference;
        for (BasicBlockReader block : method.getProgram().getBasicBlocks()) {
            block.readAllInstructions(this);
        }
    }

    @Override
    public void getField(VariableReader receiver, VariableReader instance, FieldReference field, ValueType type) {
        for (Map.Entry<Class<?>, List<String>> part : parts.entrySet()) {
            if (part.getKey().getName().equals(field.getClassName()) && !part.getValue().contains(field.getFieldName())
                    && isProperty(field)) {
                found.add(field + ", used by " + reader);
            }
        }
    }

    private boolean isProperty(FieldReference reference) {
        FieldReader field = module.getClassSource().get(reference.getClassName()).getField(reference.getFieldName());
        return !field.hasModifier(ElementModifier.STATIC) && !field.hasModifier(ElementModifier.TRANSIENT);
    }
}
