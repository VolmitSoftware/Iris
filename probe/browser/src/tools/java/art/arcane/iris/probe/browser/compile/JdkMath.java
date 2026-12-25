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

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;
import org.teavm.model.BasicBlock;
import org.teavm.model.ClassHolder;
import org.teavm.model.ClassHolderTransformer;
import org.teavm.model.ClassHolderTransformerContext;
import org.teavm.model.Instruction;
import org.teavm.model.MethodHolder;
import org.teavm.model.MethodReference;
import org.teavm.model.instructions.InvokeInstruction;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;

/**
 * Gives the module the sine, power and so on of the JDK. TeaVM calls the browser's, whose last digits differ from one
 * browser to the next, and noise that hashes a coordinate turns that into another value.
 */
public final class JdkMath implements ClassHolderTransformer {
    private static final String STRICT_MATH = "java/lang/StrictMath";
    private static final String IMPLEMENTATION = "java/lang/FdLibm";
    private static final String PACKAGE = "jdk/math/";
    private static final Set<String> FUNCTIONS = Set.of("sin", "cos", "tan", "asin", "acos", "atan", "atan2", "sinh", "cosh", "tanh",
            "exp", "expm1", "log", "log10", "log1p", "pow", "hypot", "cbrt");

    /** Copies the classes of the running JDK to a name TeaVM does not replace. */
    static void copyTo(Path folder) throws IOException {
        Deque<String> open = new ArrayDeque<>(Set.of(STRICT_MATH));
        Set<String> seen = new HashSet<>(open);
        Remapper names = new Remapper(Opcodes.ASM9) {
            @Override
            public String map(String name) {
                if (!name.equals(STRICT_MATH) && !name.startsWith(IMPLEMENTATION)) {
                    return name;
                }
                if (seen.add(name)) {
                    open.add(name);
                }
                return renamed(name);
            }
        };
        while (!open.isEmpty()) {
            String name = open.poll();
            ClassWriter copy = new ClassWriter(0);
            try (InputStream original = ClassLoader.getSystemResourceAsStream(name + ".class")) {
                new ClassReader(original).accept(new ClassRemapper(copy, names), ClassReader.SKIP_DEBUG);
            }
            Path file = folder.resolve(renamed(name) + ".class");
            Files.createDirectories(file.getParent());
            Files.write(file, copy.toByteArray());
        }
    }

    private static String renamed(String name) {
        return PACKAGE + name.substring(name.lastIndexOf('/') + 1);
    }

    @Override
    public void transformClass(ClassHolder type, ClassHolderTransformerContext context) {
        for (MethodHolder method : type.getMethods()) {
            if (method.getProgram() == null) {
                continue;
            }
            for (BasicBlock block : method.getProgram().getBasicBlocks()) {
                for (Instruction instruction : block) {
                    if (!(instruction instanceof InvokeInstruction call)) {
                        continue;
                    }
                    if (usesJdk(call.getMethod())) {
                        call.setMethod(new MethodReference(renamed(STRICT_MATH).replace('/', '.'), call.getMethod().getDescriptor()));
                    } else if (call.getMethod().getClassName().equals("java.lang.Math") && call.getMethod().getName().equals("powerOfTwoD")) {
                        call.setMethod(new MethodReference("jdk.math.HiddenMath", call.getMethod().getDescriptor()));
                    }
                }
            }
        }
    }

    private static boolean usesJdk(MethodReference method) {
        return (method.getClassName().equals("java.lang.Math") || method.getClassName().equals("java.lang.StrictMath"))
                && FUNCTIONS.contains(method.getName());
    }
}
