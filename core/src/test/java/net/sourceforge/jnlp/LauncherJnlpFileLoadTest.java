package net.sourceforge.jnlp;

import net.adoptopenjdk.icedteaweb.testing.ServerAccess;
import net.sourceforge.jnlp.config.PathsAndFiles;
import net.sourceforge.jnlp.runtime.JNLPRuntime;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.net.URL;
import java.nio.file.Files;

import static java.nio.charset.StandardCharsets.UTF_8;
import static net.sourceforge.jnlp.JnlpFileLoadException.Kind.SERVER_NOT_REACHABLE;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeTrue;

/**
 * Tests the {@link JnlpFileLoadException} thrown by {@link Launcher#launch(URL)} if the JNLP file cannot be loaded.
 */
public class LauncherJnlpFileLoadTest {

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private File cacheBackup;

    @Before
    public void setUp() throws Exception {
        // a launch handler would show a dialog
        assumeTrue(JNLPRuntime.getDefaultLaunchHandler() == null);

        cacheBackup = PathsAndFiles.CACHE_DIR.getFile();
        PathsAndFiles.CACHE_DIR.setValue(temporaryFolder.newFolder("cache").getCanonicalPath());
    }

    @After
    public void tearDown() throws Exception {
        if (cacheBackup != null) {
            PathsAndFiles.CACHE_DIR.setValue(cacheBackup.getCanonicalPath());
        }
    }

    @Test
    public void exceptionContainsAlreadyParsedFileIfNewerVersionFromHrefCannotBeLoaded() throws Exception {
        final URL href = new URL("http://localhost:" + ServerAccess.findFreePort() + "/volta/launcher.jnlp");
        final File localJnlp = writeJnlp("local.jnlp", "VOLTA Dev", href);

        try {
            new Launcher().launch(localJnlp.toURI().toURL());
            fail("JnlpFileLoadException expected");
        } catch (JnlpFileLoadException e) {
            assertEquals(SERVER_NOT_REACHABLE, e.getKind());
            assertNotNull("already parsed file expected", e.getFile());
            assertEquals("VOLTA Dev", e.getApplicationName().orElse(null));
        }
    }

    @Test
    public void exceptionContainsNoFileIfInitialJnlpFileCannotBeLoaded() throws Exception {
        // different path than in the other test: resources are shared per JVM and the port is ignored when comparing their URLs
        final URL location = new URL("http://localhost:" + ServerAccess.findFreePort() + "/initial/launcher.jnlp");

        try {
            new Launcher().launch(location);
            fail("JnlpFileLoadException expected");
        } catch (JnlpFileLoadException e) {
            assertEquals(SERVER_NOT_REACHABLE, e.getKind());
            assertNull(e.getFile());
            assertFalse(e.getApplicationName().isPresent());
        }
    }

    private File writeJnlp(String fileName, String title, URL href) throws Exception {
        final String jnlp = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<jnlp spec=\"1.0+\" codebase=\"" + new URL(href, ".") + "\" href=\"" + href + "\">\n"
                + "  <information><title>" + title + "</title><vendor>Example</vendor></information>\n"
                + "  <resources><j2se version=\"1.8+\"/><jar href=\"app.jar\" main=\"true\"/></resources>\n"
                + "  <application-desc main-class=\"Main\"/>\n"
                + "</jnlp>\n";
        final File file = new File(temporaryFolder.getRoot(), fileName);
        Files.write(file.toPath(), jnlp.getBytes(UTF_8));
        return file;
    }
}
