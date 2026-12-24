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

import art.arcane.iris.generation.image.IrisLandmark;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.teavm.tooling.TeaVMTargetType;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class ModuleCompilerTest {
    @Rule
    public final TemporaryFolder work = new TemporaryFolder();

    @Test
    public void aMethodThatTeaVmLacksStopsTheBuildWithItsName() {
        String message = refused(UsesProcesses.class);
        assertTrue(message, message.contains("java.lang.ProcessHandle"));
        assertTrue(message, message.contains("UsesProcesses.main"));
    }

    @Test
    public void aPropertyThatIsNotReadFromThePackStopsTheBuildWithItsName() {
        String message = refused(UsesLandmark.class);
        assertTrue(message, message.contains("IrisLandmark.spacing, used by"));
    }

    private String refused(Class<?> module) {
        List<Path> classPath = Stream.of(System.getProperty("java.class.path").split(File.pathSeparator)).map(Path::of).toList();
        Path folder = work.getRoot().toPath();
        return assertThrows(IllegalStateException.class, () -> ModuleCompiler.compile(TeaVMTargetType.WEBASSEMBLY_GC,
                module.getName(), folder.resolve("module.wasm"), folder, classPath)).getMessage();
    }

    static final class UsesProcesses {
        public static void main(String[] args) {
            System.out.println(ProcessHandle.current().pid());
        }
    }

    static final class UsesLandmark {
        public static void main(String[] args) {
            System.out.println(new IrisLandmark().getSpacing());
        }
    }
}
