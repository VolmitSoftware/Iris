package art.arcane.iris.generation.cache;

import com.sun.management.HotSpotDiagnosticMXBean;

import java.lang.management.ManagementFactory;

/** The options of the running VM. The browser module has its own version of this class. */
final class VmFlag {
    private VmFlag() {
    }

    /** False on a VM that does not know the option. */
    static boolean isOn(String name) {
        try {
            HotSpotDiagnosticMXBean diagnostics = ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class);
            return diagnostics != null && Boolean.parseBoolean(diagnostics.getVMOption(name).getValue());
        } catch (RuntimeException unknown) {
            return false;
        }
    }
}
