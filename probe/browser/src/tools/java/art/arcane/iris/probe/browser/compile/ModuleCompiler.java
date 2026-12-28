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

import com.google.gson.Gson;
import org.teavm.backend.javascript.JSModuleType;
import org.teavm.diagnostics.DefaultProblemTextConsumer;
import org.teavm.diagnostics.Problem;
import org.teavm.tooling.TeaVMTargetType;
import org.teavm.tooling.TeaVMTool;
import org.teavm.tooling.TeaVMToolException;
import org.teavm.vm.TeaVMOptimizationLevel;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/** Translates the compiled module to WebAssembly and to a script, and puts TeaVM's runtime in front of the loader. */
public final class ModuleCompiler {
    private static final String RUNTIME = "org/teavm/backend/wasm/wasm-gc-runtime.min.js";
    // String.intern fails in WebAssembly once the browser has collected an equal string, so none is ever collected.
    private static final String WEAK_STRING = "createStringWeakRef(e,t){n.register(e,t);return new WeakRef(e)}";
    private static final String KEPT_STRING = "createStringWeakRef(e){return{deref:()=>e}}";
    private static final String WASM = "noise.wasm";
    private static final String SCRIPT = "noise-script.js";
    private static final String LOADER = "noise.js";
    private static final String READS = "reads.json";

    private ModuleCompiler() {
    }

    public static void main(String[] args) throws IOException, TeaVMToolException {
        Path output = Path.of(args[0]);
        Path work = Path.of(args[1]);
        List<Path> classPath = new ArrayList<>();
        for (String entry : args[3].split(File.pathSeparator)) {
            classPath.add(Path.of(entry));
        }
        Files.createDirectories(output);
        compile(TeaVMTargetType.WEBASSEMBLY_GC, args[4], output.resolve(WASM), work, classPath);
        Path script = work.resolve(SCRIPT);
        compile(TeaVMTargetType.JAVASCRIPT, args[4], script, work, classPath);
        Files.writeString(output.resolve(SCRIPT), "globalThis.IrisNoiseScript = function () {\nconst exports = {};\n"
                + Files.readString(script).strip() + "\nreturn exports;\n};\n");
        Files.writeString(output.resolve(LOADER), runtime().strip() + "\n" + Files.readString(Path.of(args[2])));
        Files.writeString(output.resolve(READS), new Gson().toJson(SourceGenerator.reads()));
    }

    /** Fails with every class and method that TeaVM lacks and the module reaches. */
    static void compile(TeaVMTargetType target, String mainClass, Path output, Path work, List<Path> classPath) throws IOException, TeaVMToolException {
        Path math = work.resolve("math");
        JdkMath.copyTo(math);
        List<File> files = new ArrayList<>();
        classPath.forEach(entry -> files.add(entry.toFile()));
        files.add(math.toFile());
        TeaVMTool tool = new TeaVMTool();
        try (URLClassLoader classes = new URLClassLoader(urls(files), ModuleCompiler.class.getClassLoader())) {
            tool.setClassLoader(classes);
            tool.setClassPath(files);
            tool.setTargetType(target);
            tool.setJsModuleType(JSModuleType.COMMON_JS);
            tool.setTargetDirectory(output.getParent().toFile());
            tool.setTargetFileName(output.getFileName().toString());
            tool.setMainClass(mainClass);
            tool.setObfuscated(true);
            tool.setStrict(false);
            tool.setOptimizationLevel(TeaVMOptimizationLevel.ADVANCED);
            tool.getTransformers().add(JdkMath.class.getName());
            if (target == TeaVMTargetType.JAVASCRIPT) {
                tool.getTransformers().add(ScriptArithmetic.class.getName());
            }
            tool.generate();
        }
        List<Problem> problems = tool.getProblemProvider().getSevereProblems();
        if (!problems.isEmpty()) {
            throw new IllegalStateException(describe(problems));
        }
        TreeSet<String> unread = UnreadProperties.in(tool.getDependencyInfo(), SourceGenerator.PARTS);
        if (!unread.isEmpty()) {
            throw new IllegalStateException("The browser module uses properties that it does not read from the pack. Add them to SourceGenerator.PARTS:\n  "
                    + String.join("\n  ", unread));
        }
    }

    private static String describe(List<Problem> problems) {
        TreeSet<String> lines = new TreeSet<>();
        for (Problem problem : problems) {
            DefaultProblemTextConsumer text = new DefaultProblemTextConsumer();
            problem.render(text);
            boolean located = problem.getLocation() != null && problem.getLocation().getMethod() != null;
            lines.add(text.getText() + (located ? ", used by " + problem.getLocation().getMethod() : ""));
        }
        return "The browser module uses what TeaVM cannot translate. Use another method, or add a class to probe/browser/src/platform:\n  "
                + String.join("\n  ", lines);
    }

    private static URL[] urls(List<File> files) throws MalformedURLException {
        URL[] urls = new URL[files.size()];
        for (int index = 0; index < urls.length; index++) {
            urls[index] = files.get(index).toURI().toURL();
        }
        return urls;
    }

    private static String runtime() throws IOException {
        try (InputStream source = TeaVMTool.class.getClassLoader().getResourceAsStream(RUNTIME)) {
            String text = new String(source.readAllBytes(), StandardCharsets.UTF_8);
            if (!text.contains(WEAK_STRING)) {
                throw new IllegalStateException("The runtime of TeaVM makes its interned strings in another way now. Run memory.cjs without KEPT_STRING and drop it if it passes.");
            }
            return text.replace(WEAK_STRING, KEPT_STRING);
        }
    }
}
