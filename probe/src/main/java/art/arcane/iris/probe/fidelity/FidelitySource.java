package art.arcane.iris.probe.fidelity;

import java.io.IOException;

public interface FidelitySource extends AutoCloseable {
    String label();

    int minY();

    int maxY();

    FidelityChunk sample(int chunkX, int chunkZ) throws Exception;

    @Override
    void close() throws IOException;
}
