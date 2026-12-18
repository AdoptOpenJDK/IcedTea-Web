package net.sourceforge.jnlp.runtime;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.junit.Assume.assumeTrue;

/**
 * Helpers to create (and sign) jar files in tests.
 */
public final class TestJars {

    private TestJars() {
    }

    /**
     * Creates a jar whose entries contain their own name as content.
     */
    public static File createJar(final File jar, final String... entries) throws IOException {
        final Map<String, byte[]> content = new LinkedHashMap<>();
        for (String entry : entries) {
            content.put(entry, entry.getBytes(StandardCharsets.UTF_8));
        }
        return createJar(jar, null, content);
    }

    /**
     * @param mainAttributes manifest main attributes, null for no manifest
     */
    public static File createJar(final File jar, final Map<String, String> mainAttributes, final Map<String, byte[]> entries) throws IOException {
        final File parent = jar.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Could not create " + parent);
        }
        try (JarOutputStream out = mainAttributes == null
                ? new JarOutputStream(new FileOutputStream(jar))
                : new JarOutputStream(new FileOutputStream(jar), manifest(mainAttributes))) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                out.putNextEntry(new JarEntry(entry.getKey()));
                out.write(entry.getValue());
                out.closeEntry();
            }
        }
        return jar;
    }

    private static Manifest manifest(final Map<String, String> mainAttributes) {
        final Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        for (Map.Entry<String, String> attribute : mainAttributes.entrySet()) {
            manifest.getMainAttributes().putValue(attribute.getKey(), attribute.getValue());
        }
        return manifest;
    }

    /**
     * Signs the jar with a self-signed key (created in the keystore file if it does not exist yet) using the
     * keytool and jarsigner of the running JDK. The test is skipped if these tools are not available.
     */
    public static void sign(final File jar, final File keystore) throws Exception {
        final File keytool = jdkTool("keytool");
        final File jarsigner = jdkTool("jarsigner");
        assumeTrue("keytool and jarsigner of the JDK are required", keytool != null && jarsigner != null);

        if (!keystore.exists()) {
            run(keytool.getPath(), "-genkeypair", "-alias", "test", "-keyalg", "RSA", "-keysize", "2048",
                    "-dname", "CN=IcedTea-Web Test", "-validity", "2", "-storetype", "JKS",
                    "-keystore", keystore.getPath(), "-storepass", "changeit", "-keypass", "changeit");
        }
        run(jarsigner.getPath(), "-keystore", keystore.getPath(), "-storepass", "changeit", "-keypass", "changeit",
                jar.getPath(), "test");
    }

    private static File jdkTool(final String name) {
        final File javaHome = new File(System.getProperty("java.home"));
        final String exe = System.getProperty("os.name").toLowerCase().contains("win") ? name + ".exe" : name;
        for (File dir : Arrays.asList(new File(javaHome, "bin"), new File(javaHome.getParentFile(), "bin"))) {
            final File tool = new File(dir, exe);
            if (tool.canExecute()) {
                return tool;
            }
        }
        return null;
    }

    private static void run(final String... command) throws Exception {
        final Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        copy(process.getInputStream(), output);
        assumeTrue("timeout running " + command[0], process.waitFor(60, TimeUnit.SECONDS));
        assumeTrue("failed: " + Arrays.toString(command) + "\n" + output, process.exitValue() == 0);
    }

    public static byte[] readAll(final InputStream in) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        copy(in, out);
        return out.toByteArray();
    }

    public static void copy(final InputStream in, final OutputStream out) throws IOException {
        try (InputStream input = in) {
            final byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
        }
    }
}
