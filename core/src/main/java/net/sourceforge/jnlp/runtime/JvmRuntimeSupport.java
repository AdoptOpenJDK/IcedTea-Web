package net.sourceforge.jnlp.runtime;

import net.adoptopenjdk.icedteaweb.JavaSystemProperties;

/**
 * Runtime JVM feature detection for dual-path jar loading (legacy URLJarFile callback vs Java 23+).
 */
public final class JvmRuntimeSupport {

    private JvmRuntimeSupport() {
    }

    /**
     * @return true when running on Java 23 or newer (URLJarFile callback API removed).
     */
    public static boolean isJava23OrGreater() {
        return getJavaMajorVersion() >= 23;
    }

    /**
     * @return true when running on Java 24 or newer (SecurityManager permanently disabled, see JEP 486).
     */
    public static boolean isJava24OrGreater() {
        return getJavaMajorVersion() >= 24;
    }

    /**
     * @return true when the legacy {@code URLJarFile.setCallBack} integration should be used.
     */
    public static boolean usesLegacyUrlJarFileCallback() {
        return !isJava23OrGreater();
    }

    /**
     * Indicates whether a {@link SecurityManager} can be installed via
     * {@link System#setSecurityManager(SecurityManager)} on the current JVM.
     *
     * <p>Starting with Java 24 (JEP 486 - "Permanently Disable the Security Manager"),
     * {@code System.setSecurityManager} unconditionally throws
     * {@link UnsupportedOperationException}. On such runtimes IcedTea-Web cannot
     * enforce the JNLP sandbox at the JVM level and must fall back to running
     * applications without a managed SecurityManager.</p>
     *
     * @return true on Java 8 - 23 (SecurityManager can be installed),
     *         false on Java 24+.
     */
    public static boolean isSecurityManagerSupported() {
        return !isJava24OrGreater();
    }

    static int getJavaMajorVersion() {
        String spec = JavaSystemProperties.getJavaSpecVersion();
        if (spec == null || spec.isEmpty()) {
            spec = JavaSystemProperties.getJavaVersion();
        }
        if (spec == null || spec.isEmpty()) {
            return 8;
        }
        if (spec.startsWith("1.")) {
            try {
                return Integer.parseInt(spec.substring(2, 3));
            } catch (NumberFormatException e) {
                return 8;
            }
        }
        final int dot = spec.indexOf('.');
        final String majorToken = dot > 0 ? spec.substring(0, dot) : spec;
        try {
            return Integer.parseInt(majorToken);
        } catch (NumberFormatException e) {
            return 8;
        }
    }
}
