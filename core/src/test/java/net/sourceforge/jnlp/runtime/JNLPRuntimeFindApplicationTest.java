package net.sourceforge.jnlp.runtime;

import net.adoptopenjdk.icedteaweb.client.parts.dialogs.security.appletextendedsecurity.AppletSecurityLevel;
import net.adoptopenjdk.icedteaweb.manifest.ManifestAttributesChecker;
import net.adoptopenjdk.icedteaweb.resources.UpdatePolicy;
import net.adoptopenjdk.icedteaweb.testing.mock.DummyJNLPFileWithJar;
import net.adoptopenjdk.icedteaweb.testing.util.FileTestUtils;
import net.sourceforge.jnlp.config.ConfigurationConstants;
import net.sourceforge.jnlp.runtime.classloader.DelegatingClassLoader;
import net.sourceforge.jnlp.runtime.classloader.JNLPClassLoader;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

/**
 * Without SecurityManager (Java 24+) {@link JNLPRuntime#getApplication()} determines the application by the context
 * class loader of the current thread or, if that fails, uses the only running launched application.
 * <p>
 * The runtime is not initialized in unit tests, hence there is no {@link JNLPSecurityManager} and
 * {@link JNLPRuntime#getApplication()} takes the path without SecurityManager on every Java version.
 */
public class JNLPRuntimeFindApplicationTest {

    private static String securityLevel;
    private static String manifestAttributesCheck;
    private static String noSandbox;

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    /** applications created by a test, destroyed after it so that they do not count as running for other tests */
    private final List<ApplicationInstance> applications = new ArrayList<>();

    private ClassLoader originalContextClassLoader;
    private ClassLoader originalDelegate;

    @BeforeClass
    public static void configure() {
        securityLevel = JNLPRuntime.getConfiguration().getProperty(ConfigurationConstants.KEY_SECURITY_LEVEL);
        manifestAttributesCheck = JNLPRuntime.getConfiguration().getProperty(ConfigurationConstants.KEY_ENABLE_MANIFEST_ATTRIBUTES_CHECK);
        noSandbox = JNLPRuntime.getConfiguration().getProperty(ConfigurationConstants.KEY_NOSANDBOX);
        // the class loaders of the tests load unsigned jars without any prompt, also on Java 24+ (no sandbox there)
        JNLPRuntime.getConfiguration().setProperty(ConfigurationConstants.KEY_SECURITY_LEVEL, AppletSecurityLevel.ALLOW_UNSIGNED.toChars());
        JNLPRuntime.getConfiguration().setProperty(ConfigurationConstants.KEY_ENABLE_MANIFEST_ATTRIBUTES_CHECK, String.valueOf(ManifestAttributesChecker.MANIFEST_ATTRIBUTES_CHECK.NONE));
        JNLPRuntime.getConfiguration().setProperty(ConfigurationConstants.KEY_NOSANDBOX, String.valueOf(true));
    }

    @AfterClass
    public static void restoreConfiguration() {
        JNLPRuntime.getConfiguration().setProperty(ConfigurationConstants.KEY_SECURITY_LEVEL, securityLevel);
        JNLPRuntime.getConfiguration().setProperty(ConfigurationConstants.KEY_ENABLE_MANIFEST_ATTRIBUTES_CHECK, manifestAttributesCheck);
        JNLPRuntime.getConfiguration().setProperty(ConfigurationConstants.KEY_NOSANDBOX, noSandbox);
    }

    @Before
    public void rememberClassLoaders() {
        originalContextClassLoader = Thread.currentThread().getContextClassLoader();
        originalDelegate = DelegatingClassLoader.getInstance().getClassLoader();
    }

    @After
    public void cleanUp() {
        Thread.currentThread().setContextClassLoader(originalContextClassLoader);
        DelegatingClassLoader.getInstance().setClassLoader(originalDelegate);
        for (ApplicationInstance application : applications) {
            application.destroy();
        }
    }

    /**
     * Creates an application with its own {@link JNLPClassLoader}, like {@code Launcher#createApplication}.
     */
    private ApplicationInstance application() throws Exception {
        final File jar = new File(tmp.newFolder(), "app.jar");
        FileTestUtils.createJarWithContents(jar);
        final DummyJNLPFileWithJar jnlpFile = new DummyJNLPFileWithJar(jar);
        final JNLPClassLoader loader = new JNLPClassLoader(jnlpFile, UpdatePolicy.ALWAYS);
        final ApplicationInstance application = new ApplicationInstance(jnlpFile, new ThreadGroup("test"), loader);
        loader.setApplication(application);
        applications.add(application);
        return application;
    }

    /**
     * Creates an application and registers it like {@code Launcher#launchApplication}.
     */
    private ApplicationInstance launchedApplication() throws Exception {
        final ApplicationInstance application = application();
        JNLPRuntime.addLaunchedApplication(application);
        return application;
    }

    private static <T> T withContextClassLoader(final ClassLoader contextClassLoader, final Callable<T> call) throws Exception {
        final Thread thread = Thread.currentThread();
        final ClassLoader original = thread.getContextClassLoader();
        thread.setContextClassLoader(contextClassLoader);
        try {
            return call.call();
        } finally {
            thread.setContextClassLoader(original);
        }
    }

    @Test
    public void applicationOfContextClassLoader() throws Exception {
        final ApplicationInstance app = application();
        assertEquals(Optional.of(app), withContextClassLoader(app.getClassLoader(), JNLPRuntime::findApplicationViaContextClassLoader));
        assertSame(app, withContextClassLoader(app.getClassLoader(), JNLPRuntime::getApplication));
    }

    @Test
    public void applicationOfParentOfContextClassLoader() throws Exception {
        final ApplicationInstance app = application();
        final ClassLoader child = new URLClassLoader(new URL[0], app.getClassLoader());
        assertEquals(Optional.of(app), withContextClassLoader(child, JNLPRuntime::findApplicationViaContextClassLoader));
    }

    @Test
    public void contextClassLoaderWinsOverLaunchedApplication() throws Exception {
        final ApplicationInstance app = application();
        launchedApplication();
        assertSame(app, withContextClassLoader(app.getClassLoader(), JNLPRuntime::getApplication));
    }

    @Test
    public void delegatingClassLoaderIsUnwrapped() throws Exception {
        // context class loader of an event dispatch thread (re)started after the launch, e.g. after AWT auto-shutdown
        final ApplicationInstance app = application();
        final DelegatingClassLoader delegating = DelegatingClassLoader.getInstance();
        delegating.setClassLoader(app.getClassLoader());
        assertEquals(Optional.of(app), withContextClassLoader(delegating, JNLPRuntime::findApplicationViaContextClassLoader));
    }

    @Test(timeout = 10_000)
    public void delegatingClassLoaderDelegatingToItselfDoesNotLoop() throws Exception {
        final DelegatingClassLoader delegating = DelegatingClassLoader.getInstance();
        delegating.setClassLoader(delegating);
        assertFalse(withContextClassLoader(delegating, JNLPRuntime::findApplicationViaContextClassLoader).isPresent());
    }

    @Test
    public void onlyRunningApplicationIfContextClassLoaderIsUnknown() throws Exception {
        // e.g. a thread of the common ForkJoinPool, which has the system class loader as context class loader
        final ApplicationInstance launched = launchedApplication();
        final ClassLoader system = ClassLoader.getSystemClassLoader();
        assertFalse(withContextClassLoader(system, JNLPRuntime::findApplicationViaContextClassLoader).isPresent());
        assertSame(launched, JNLPRuntime.findApplicationViaLaunchedApplications());
        assertSame(launched, withContextClassLoader(system, JNLPRuntime::getApplication));
        assertSame(launched, withContextClassLoader(null, JNLPRuntime::getApplication));
    }

    @Test
    public void stoppedApplicationsAreIgnored() throws Exception {
        final ApplicationInstance stopped = launchedApplication();
        stopped.destroy();
        assertNull(JNLPRuntime.findApplicationViaLaunchedApplications());

        final ApplicationInstance running = launchedApplication();
        assertSame(running, JNLPRuntime.findApplicationViaLaunchedApplications());
    }

    @Test
    public void noApplicationIfSeveralAreRunning() throws Exception {
        launchedApplication();
        launchedApplication();
        assertNull(JNLPRuntime.findApplicationViaLaunchedApplications());
        assertNull(withContextClassLoader(ClassLoader.getSystemClassLoader(), JNLPRuntime::getApplication));
    }

    @Test
    public void noApplicationIfNoneWasLaunched() throws Exception {
        application(); // not launched, hence not registered
        assertNull(JNLPRuntime.findApplicationViaLaunchedApplications());
        assertNull(withContextClassLoader(ClassLoader.getSystemClassLoader(), JNLPRuntime::getApplication));
    }
}
