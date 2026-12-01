package me.thomas.serverpanel.process;

import me.thomas.serverpanel.platform.Platform;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProcessMetricsTest {

    @Test
    void readsResidentMemoryOfThisProcess() {
        long bytes = ProcessMetrics.residentBytes(ProcessHandle.current().pid());
        assertTrue(bytes > 0,
                "expected a non-zero resident set size from the " + Platform.family()
                        + " probe on " + Platform.describe());
    }

    @Test
    void reportsZeroForAProcessThatDoesNotExist() {
        assertEquals(0, ProcessMetrics.residentBytes(9_999_999L));
        assertEquals(0, ProcessMetrics.residentBytes(0));
    }
}
