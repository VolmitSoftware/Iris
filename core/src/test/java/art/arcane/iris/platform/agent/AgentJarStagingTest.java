package art.arcane.iris.platform.agent;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class AgentJarStagingTest {
    private static final byte[] AGENT_BYTES = "agent jar bytes".getBytes(StandardCharsets.UTF_8);

    @Rule
    public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void anAsciiPathIsUsedInPlace() throws IOException {
        File agent = writeAgent(temporary.newFolder("minecraft server"), AGENT_BYTES);

        Optional<File> attachable = AgentJarStaging.attachableJar(agent, List.of(temporary.newFolder("staging")));

        assertEquals(Optional.of(agent.getAbsoluteFile()), attachable);
        assertFalse(new File(temporary.getRoot(), "staging/iris-agent").exists());
    }

    @Test
    public void aNonAsciiPathIsStagedInTheFirstAsciiRoot() throws IOException {
        File agent = writeAgent(temporary.newFolder("minecraft složky"), AGENT_BYTES);
        File staging = temporary.newFolder("staging");

        File staged = AgentJarStaging.attachableJar(agent, List.of(staging)).orElseThrow();

        assertEquals(new File(staging, "iris-agent").getAbsoluteFile(), staged.getParentFile());
        assertTrue(AgentJarStaging.isAsciiPath(staged.getPath()));
        assertArrayEquals(AGENT_BYTES, Files.readAllBytes(staged.toPath()));
    }

    @Test
    public void nonAsciiStagingRootsAreSkipped() throws IOException {
        File agent = writeAgent(temporary.newFolder("složky"), AGENT_BYTES);
        File unusable = temporary.newFolder("uživatel");
        File usable = temporary.newFolder("public");

        File staged = AgentJarStaging.attachableJar(agent, List.of(unusable, usable)).orElseThrow();

        assertEquals(new File(usable, "iris-agent").getAbsoluteFile(), staged.getParentFile());
        assertFalse(new File(unusable, "iris-agent").exists());
    }

    @Test
    public void noAsciiStagingRootLeavesNothingToAttach() throws IOException {
        File agent = writeAgent(temporary.newFolder("složky"), AGENT_BYTES);

        Optional<File> attachable = AgentJarStaging.attachableJar(agent, List.of(temporary.newFolder("uživatel")));

        assertTrue(attachable.isEmpty());
    }

    @Test
    public void restagingTheSameAgentReusesItsFile() throws IOException {
        File agent = writeAgent(temporary.newFolder("složky"), AGENT_BYTES);
        File staging = temporary.newFolder("staging");

        File first = AgentJarStaging.attachableJar(agent, List.of(staging)).orElseThrow();
        long firstModified = first.lastModified();
        File second = AgentJarStaging.attachableJar(agent, List.of(staging)).orElseThrow();

        assertEquals(first, second);
        assertEquals(firstModified, second.lastModified());
        assertEquals(1, new File(staging, "iris-agent").list().length);
    }

    @Test
    public void aChangedAgentGetsItsOwnFile() throws IOException {
        File server = temporary.newFolder("složky");
        File staging = temporary.newFolder("staging");

        File first = AgentJarStaging.attachableJar(writeAgent(server, AGENT_BYTES), List.of(staging)).orElseThrow();
        byte[] updated = "updated agent jar bytes".getBytes(StandardCharsets.UTF_8);
        File second = AgentJarStaging.attachableJar(writeAgent(server, updated), List.of(staging)).orElseThrow();

        assertNotEquals(first, second);
        assertArrayEquals(AGENT_BYTES, Files.readAllBytes(first.toPath()));
        assertArrayEquals(updated, Files.readAllBytes(second.toPath()));
    }

    @Test
    public void asciiPathsAcceptPrintableAsciiOnly() {
        assertTrue(AgentJarStaging.isAsciiPath("C:\\minecraft server\\plugins\\Iris\\agent.jar"));
        assertFalse(AgentJarStaging.isAsciiPath("E:\\minecraft složky\\plugins\\Iris\\agent.jar"));
        assertFalse(AgentJarStaging.isAsciiPath("/srv/服务器/plugins/Iris/agent.jar"));
        assertFalse(AgentJarStaging.isAsciiPath("tab\there"));
    }

    private static File writeAgent(File folder, byte[] content) throws IOException {
        File agent = new File(folder, "agent.jar");
        Files.write(agent.toPath(), content);
        return agent;
    }
}
