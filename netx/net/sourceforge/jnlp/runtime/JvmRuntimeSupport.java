package net.sourceforge.jnlp.runtime;

/**
 * Runtime JVM feature detection.
 */
public final class JvmRuntimeSupport {

    private JvmRuntimeSupport() {
    }

    /**
     * @return true if the current JVM has Pack200, which was removed in Java 14 (see JEP 367).
     */
    public static boolean isPack200Supported() {
        try {
            final Class<?> c = ClassLoader.getSystemClassLoader().loadClass("java.util.jar.Pack200");
            return c != null;
        } catch (Exception | Error e) {
            return false;
        }
    }
}
