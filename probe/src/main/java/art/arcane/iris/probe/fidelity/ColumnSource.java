package art.arcane.iris.probe.fidelity;

import java.io.IOException;

public interface ColumnSource extends AutoCloseable {
    String label();

    int minY();

    int maxY();

    FidelityColumn column(int x, int z) throws Exception;

    @Override
    void close() throws IOException;
}
