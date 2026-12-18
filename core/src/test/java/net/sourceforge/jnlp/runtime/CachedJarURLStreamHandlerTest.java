package net.sourceforge.jnlp.runtime;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.security.CodeSource;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.jar.JarFile;

import static net.sourceforge.jnlp.runtime.TestJars.createJar;
import static net.sourceforge.jnlp.runtime.TestJars.readAll;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Class loaders created with {@link CachedJarURLStreamHandler#FACTORY} load jars by their remote location from the
 * cached copy, ignoring the Class-Path attribute of the manifest.
 */
public class CachedJarURLStreamHandlerTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    /** unique per test as the mapping of CachedJarFileManager is global */
    private String remoteBase;

    @Before
    public void setUp() {
        remoteBase = "http://example.invalid/" + tmp.getRoot().getName() + "/";
    }

    /** Pretends the jar was downloaded from {@code remoteBase + path} to the given local file. */
    private URL cached(final String path, final File local) throws Exception {
        final URL remote = new URL(remoteBase + path);
        CachedJarFileManager.getInstance().addMapping(remote, local.toURI().toURL());
        return remote;
    }

    private URLClassLoader classLoader(final URL... urls) {
        return new URLClassLoader(urls, null, CachedJarURLStreamHandler.FACTORY);
    }

    @Test
    public void classPathAttributeOfManifestIsIgnored() throws Exception {
        final File lib = createJar(new File(tmp.getRoot(), "lib/b.jar"), "b.txt");
        cached("lib/b.jar", lib); // would be found if the Class-Path attribute was followed
        final File app = createJar(new File(tmp.getRoot(), "a.jar"),
                Collections.singletonMap("Class-Path", "lib/b.jar"), entries("a.txt", "a"));
        final URL remoteApp = cached("a.jar", app);

        try (URLClassLoader cl = classLoader(remoteApp)) {
            assertNotNull(cl.getResource("a.txt"));
            assertNull("Class-Path must not be followed", cl.getResource("b.txt"));
        }
    }

    @Test
    public void classPathOfLocalJarIsFollowedByTheJdk() throws Exception {
        // documents the limitation: local (file:) jars are opened by the JDK directly, not by the handler
        final File lib = createJar(new File(tmp.getRoot(), "lib/b.jar"), "b.txt");
        final File app = createJar(new File(tmp.getRoot(), "a.jar"),
                Collections.singletonMap("Class-Path", "lib/b.jar"), entries("a.txt", "a"));
        try (URLClassLoader cl = classLoader(app.toURI().toURL())) {
            assertNotNull(cl.getResource("b.txt"));
        }
        assertTrue(lib.isFile());
    }

    @Test
    public void resourcesHaveRemoteUrlAndAreReadFromCache() throws Exception {
        final URL remoteApp = cached("a.jar", createJar(new File(tmp.getRoot(), "a.jar"), null, entries("dir/a.txt", "content of a")));

        try (URLClassLoader cl = classLoader(remoteApp)) {
            final URL resource = cl.getResource("dir/a.txt");
            assertEquals("jar:" + remoteApp + "!/dir/a.txt", resource.toString());
            assertEquals("content of a", read(resource.openStream()));
            assertEquals("content of a", read(cl.getResourceAsStream("dir/a.txt")));

            final URLConnection connection = resource.openConnection();
            assertEquals("content of a".length(), connection.getContentLength());
            assertEquals("text/plain", connection.getContentType());
            assertEquals("text/plain", connection.getHeaderField("content-type"));
        }
    }

    @Test
    public void jarUrlWithDotSegmentsIsKeptAsItIs() throws Exception {
        // e.g. <jar href="../../lib/app.jar"> resolved against the codebase: only the entry part is normalized
        final URL remoteApp = cached("x/../../y/a.jar", createJar(new File(tmp.getRoot(), "a.jar"), null, entries("dir/a.txt", "content of a")));

        try (URLClassLoader cl = classLoader(remoteApp)) {
            final URL resource = cl.getResource("dir/a.txt");
            assertEquals("jar:" + remoteApp + "!/dir/a.txt", resource.toString());
            assertEquals("content of a", read(resource.openStream()));
        }
    }

    @Test
    public void entryPartIsResolvedAndNormalized() throws Exception {
        final Map<String, byte[]> content = new LinkedHashMap<>();
        content.put("dir/sub/a.txt", "a".getBytes(StandardCharsets.UTF_8));
        content.put("dir/b.txt", "b".getBytes(StandardCharsets.UTF_8));
        content.put("c.txt", "c".getBytes(StandardCharsets.UTF_8));
        final URL remoteJar = cached("a.jar", createJar(new File(tmp.getRoot(), "a.jar"), null, content));

        try (URLClassLoader cl = classLoader(remoteJar)) {
            final URL a = cl.getResource("dir/sub/a.txt");
            assertEquals("b", read(new URL(a, "../b.txt").openStream()));
            assertEquals("c", read(new URL(a, "/c.txt").openStream()));
            assertEquals("c", read(new URL(a, "../../c.txt").openStream()));

            // same resolution as the JDK's own jar handler (which is used for a URL without our handler as context)
            final URL jdkContext = new URL("jar:http://example.invalid/x/../app.jar!/dir/sub/a.txt");
            final URL ourContext = new URL(a, "jar:http://example.invalid/x/../app.jar!/dir/sub/a.txt");
            for (String spec : new String[]{"../b.txt", "/c.txt", "./../../c.txt", "x/./y/../z.txt", "#frag", "..", "."}) {
                assertEquals(spec, new URL(jdkContext, spec).toString(), new URL(ourContext, spec).toString());
            }
        }
    }

    @Test
    public void entryPathNormalization() {
        assertEquals("/a/b", CachedJarURLStreamHandler.normalizeEntryPath("/a/b"));
        assertEquals("/b", CachedJarURLStreamHandler.normalizeEntryPath("/a/../b"));
        assertEquals("/a/b", CachedJarURLStreamHandler.normalizeEntryPath("/a/./b"));
        assertEquals("/", CachedJarURLStreamHandler.normalizeEntryPath("/a/.."));
        assertEquals("/a/", CachedJarURLStreamHandler.normalizeEntryPath("/a/."));
        assertEquals("/b", CachedJarURLStreamHandler.normalizeEntryPath("/../b"));
    }

    @Test
    public void classesHaveRemoteCodeSourceAndKeepTheirSigners() throws Exception {
        final String classEntry = Probe.class.getName().replace('.', '/') + ".class";
        final Map<String, byte[]> content = new LinkedHashMap<>();
        content.put(classEntry, readAll(Probe.class.getClassLoader().getResourceAsStream(classEntry)));
        final File jar = createJar(new File(tmp.getRoot(), "signed.jar"),
                Collections.singletonMap("Class-Path", "other.jar"), content);
        TestJars.sign(jar, new File(tmp.getRoot(), "test.jks"));
        final URL remoteJar = cached("signed.jar", jar);

        try (URLClassLoader cl = classLoader(remoteJar)) {
            final Class<?> probe = cl.loadClass(Probe.class.getName());
            assertNotSame(Probe.class, probe);
            final CodeSource codeSource = probe.getProtectionDomain().getCodeSource();
            assertEquals(remoteJar, codeSource.getLocation());
            assertNotNull("signature must still be verified after removing Class-Path", codeSource.getCodeSigners());
        }
    }

    @Test
    public void multiReleaseJarIsOpenedForRunningJavaVersion() throws Exception {
        final Map<String, byte[]> content = new LinkedHashMap<>();
        content.put("r.txt", "base".getBytes(StandardCharsets.UTF_8));
        content.put("META-INF/versions/9/r.txt", "9".getBytes(StandardCharsets.UTF_8));
        final URL remoteJar = cached("mr.jar", createJar(new File(tmp.getRoot(), "mr.jar"),
                Collections.singletonMap("Multi-Release", "true"), content));

        final boolean java9OrGreater = !System.getProperty("java.specification.version").startsWith("1.");
        try (URLClassLoader cl = classLoader(remoteJar)) {
            assertEquals(java9OrGreater ? "9" : "base", read(cl.getResourceAsStream("r.txt")));
            assertEquals(java9OrGreater ? "9" : "base", read(cl.getResource("r.txt").openStream()));
        }
    }

    @Test
    public void missingEntryIsNotFound() throws Exception {
        final URL remoteJar = cached("a.jar", createJar(new File(tmp.getRoot(), "a.jar"), "a.txt"));
        try (URLClassLoader cl = classLoader(remoteJar)) {
            // relative to a resource URL of the class loader, hence handled by CachedJarURLStreamHandler
            new URL(cl.getResource("a.txt"), "missing.txt").openConnection().getInputStream();
            fail("expected FileNotFoundException");
        } catch (FileNotFoundException expected) {
            // ok
        }
    }

    @Test
    public void jarFileIsSharedAndReopenedAfterClose() throws Exception {
        final URL remoteJar = cached("a.jar", createJar(new File(tmp.getRoot(), "a.jar"), "a.txt"));
        final JarFile first = CachedJarFileManager.getInstance().retrieve(remoteJar);
        assertSame(first, CachedJarFileManager.getInstance().retrieve(new URL(remoteJar + "#runtime")));

        first.close();
        final JarFile second = CachedJarFileManager.getInstance().retrieve(remoteJar);
        assertNotSame(first, second);
        assertNotNull(second.getJarEntry("a.txt"));
    }

    @Test
    public void connectionWithoutCachesClosesItsJarFileWithTheStream() throws Exception {
        final URL remoteJar = cached("a.jar", createJar(new File(tmp.getRoot(), "a.jar"), "a.txt"));
        try (URLClassLoader cl = classLoader(remoteJar)) {
            final JarURLConnection connection = (JarURLConnection) cl.getResource("a.txt").openConnection();
            connection.setUseCaches(false);
            final JarFile jarFile = connection.getJarFile();
            assertNotSame(CachedJarFileManager.getInstance().retrieve(remoteJar), jarFile);
            assertEquals("a.txt", read(connection.getInputStream()));
            try {
                jarFile.size();
                fail("jar file of the connection must be closed together with its stream");
            } catch (IllegalStateException expected) {
                // closed
            }
        }
    }

    private static Map<String, byte[]> entries(final String name, final String content) {
        return Collections.singletonMap(name, content.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(final InputStream in) throws Exception {
        return new String(readAll(in), StandardCharsets.UTF_8);
    }

    /** Loaded from a signed jar in {@link #classesHaveRemoteCodeSourceAndKeepTheirSigners()}. */
    public static class Probe {
    }
}
