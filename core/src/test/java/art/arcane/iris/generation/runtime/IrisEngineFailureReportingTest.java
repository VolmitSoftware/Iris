package art.arcane.iris.generation.runtime;

import java.util.List;
import art.arcane.iris.spi.LogLevel;
import org.junit.Rule;
import art.arcane.iris.testsupport.LogCapture;
import org.junit.Test;

import java.lang.reflect.Field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

public class IrisEngineFailureReportingTest {
    @Rule
    public final LogCapture logs = LogCapture.install();

    @Test
    public void failedGenerationReportsOnceAndRetainsItsCause() throws Exception {
        IrisEngine engine = mock(IrisEngine.class);
        IllegalStateException failure = new IllegalStateException("Hydrology raster failed");
        Field platformHooks = IrisEngine.class.getDeclaredField("platformHooks");
        platformHooks.setAccessible(true);
        platformHooks.set(engine, mock(EnginePlatformHooks.class));
        doThrow(failure).when(engine).openGenerationHistoryCoordinateScope(-352, -144);
        doCallRealMethod().when(engine).generate(-352, -144, null, null, false);
        doCallRealMethod().when(engine).fail("Failed to generate -352, -144", failure);
        doCallRealMethod().when(engine).hasFailed();

        WrongEngineBroException reported = assertThrows(WrongEngineBroException.class,
                () -> engine.generate(-352, -144, null, null, false));

        assertSame(failure, reported.getCause());
        assertTrue(engine.hasFailed());
        assertEquals(List.of(new LogCapture.Line(LogLevel.ERROR, "Failed to generate -352, -144")), logs.lines());
        assertEquals(List.of(new LogCapture.Report(null, failure)), logs.reports());
    }
}
