package net.sourceforge.jnlp.security;

import net.sourceforge.jnlp.config.Defaults;
import net.sourceforge.jnlp.config.DeploymentConfiguration;
import net.sourceforge.jnlp.runtime.JNLPRuntime;
import net.sourceforge.jnlp.util.logging.OutputController;
import net.sourceforge.jnlp.util.logging.StdInOutErrController;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;


import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.cert.Certificate;
import java.util.Enumeration;

import static net.sourceforge.jnlp.config.ConfigurationConstants.KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class KeystoreFileTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Before
    public void forgetPasswordsOfPreviousTests() {
        KeystorePasswordAttempter.INSTANCE.reset();
    }

    @Test
    public void persistsCertificateRemovalOnlyAfterCorrectPassword() throws Exception {
        File file = folder.newFile();
        KeyStore roots = KeyStore.getInstance("JKS");
        try (FileInputStream input = new FileInputStream(new File(System.getProperty("java.home"), "lib/security/cacerts"))) {
            roots.load(input, null);
        }
        Enumeration<String> aliases = roots.aliases();
        Certificate removed = roots.getCertificate(aliases.nextElement());
        Certificate retained = roots.getCertificate(aliases.nextElement());
        KeyStore store = KeyStore.getInstance("JKS");
        store.load(null, null);
        store.setCertificateEntry("remove", removed);
        store.setCertificateEntry("retain", retained);
        char[] password = "secret".toCharArray();
        try (FileOutputStream output = new FileOutputStream(file)) {
            store.store(output, password);
        }
        byte[] original = Files.readAllBytes(file.toPath());
        store.deleteEntry("remove");
        String[] answers = {"wrong", "also-wrong", new String(password)};
        int[] prompts = {0};
        boolean headless = JNLPRuntime.isHeadless();
        JNLPRuntime.setHeadless(true);
        OutputController.getLogger().setInOutErrController(new StdInOutErrController(
                new ByteArrayOutputStream(), new ByteArrayOutputStream()) {
            @Override
            public synchronized String readLine() throws IOException {
                assertArrayEquals(original, Files.readAllBytes(file.toPath()));
                return answers[prompts[0]++];
            }
        });
        try {
            SecurityUtil.storeKeyStore(store, file);
        } finally {
            OutputController.getLogger().setInOutErrController(StdInOutErrController.getInstance());
            JNLPRuntime.setHeadless(headless);
        }
        assertEquals(3, prompts[0]);
        KeyStore reopened = KeyStore.getInstance("JKS");
        try (FileInputStream input = new FileInputStream(file)) {
            reopened.load(input, password);
        }
        assertFalse(reopened.containsAlias("remove"));
        assertEquals(retained, reopened.getCertificate("retain"));
        assertEquals(1, reopened.size());
    }

    @Test
    public void createsAndUpdatesDefaultKeystore() throws Exception {
        File file = new File(folder.getRoot(), "trusted.certs");
        KeyStore store = KeyStore.getInstance("JKS");
        SecurityUtil.loadKeyStore(store, null);
        SecurityUtil.storeKeyStore(store, file);
        SecurityUtil.storeKeyStore(store, file);

        try (FileInputStream input = new FileInputStream(file)) {
            store.load(input, "changeit".toCharArray());
        }
        assertEquals(0, store.size());
    }

    @Test
    public void replacesEmptyKeystoreFileWithDefaultKeystore() throws Exception {
        File file = new File(folder.getRoot(), "trusted.certs");
        assertTrue(file.createNewFile());
        assertEquals(0, file.length());

        KeyStore store = KeyStore.getInstance("JKS");
        SecurityUtil.loadKeyStore(store, null);
        SecurityUtil.storeKeyStore(store, file);
        SecurityUtil.storeKeyStore(store, file);

        KeyStore reopened = KeyStore.getInstance("JKS");
        try (FileInputStream input = new FileInputStream(file)) {
            reopened.load(input, "changeit".toCharArray());
        }
        assertEquals(0, reopened.size());
    }

    @Test
    public void loadsEmptyKeystoreFileWithoutPromptingWhenIntegrityCheckIsEnabled() throws Exception {
        loadsEmptyKeystoreFileWithoutPrompting("true");
    }

    @Test
    public void loadsEmptyKeystoreFileWithoutPromptingWhenIntegrityCheckIsDisabled() throws Exception {
        loadsEmptyKeystoreFileWithoutPrompting("false");
    }

    private void loadsEmptyKeystoreFileWithoutPrompting(String checkIntegrity) throws Exception {
        File file = new File(folder.getRoot(), "trusted.certs");
        assertTrue(file.createNewFile());

        DeploymentConfiguration configuration = JNLPRuntime.getConfiguration();
        String previousIntegrity = configuration.getProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
        boolean previousIntegrityLocked = configuration.isLocked(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
        int[] prompts = {0};
        KeyStore loaded = KeyStore.getInstance("JKS");
        try {
            configuration.unlock(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
            configuration.setProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD, checkIntegrity);
            runHeadless(() -> {
                prompts[0]++;
                return null;
            }, () -> {
                SecurityUtil.loadKeyStore(loaded, file);
                assertEquals(0, file.length());
                SecurityUtil.storeKeyStore(loaded, file);
            });
        } finally {
            configuration.setProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD, previousIntegrity);
            if (previousIntegrityLocked) {
                configuration.lock(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
            }
        }

        assertEquals(0, prompts[0]);
        assertEquals(0, loaded.size());
        KeyStore reopened = KeyStore.getInstance("JKS");
        try (FileInputStream input = new FileInputStream(file)) {
            reopened.load(input, "changeit".toCharArray());
        }
        assertEquals(0, reopened.size());
    }

    @Test
    public void leavesNoFileBehindWhenCreatingKeystoreFails() throws Exception {
        File file = new File(folder.getRoot(), "trusted.certs");
        KeyStore uninitialized = KeyStore.getInstance("JKS");
        try {
            SecurityUtil.storeKeyStore(uninitialized, file);
            fail("storing an uninitialized keystore must fail");
        } catch (KeyStoreException expected) {
            // expected
        }
        assertFalse(file.exists());
        String[] leftovers = folder.getRoot().list();
        assertEquals(0, leftovers == null ? 0 : leftovers.length);
    }

    @Test
    public void checksKeystoreIntegrityByDefault() {
        assertEquals("true", Defaults.getDefaults().get(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD).getValue());
    }

    @Test
    public void loadsCustomPasswordKeystoreWithoutPromptingWhenIntegrityCheckIsDisabled() throws Exception {
        File file = folder.newFile();
        KeyStore store = KeyStore.getInstance("JKS");
        store.load(null, null);
        try (FileOutputStream output = new FileOutputStream(file)) {
            store.store(output, "custom-password".toCharArray());
        }

        KeyStore loaded = KeyStore.getInstance("JKS");
        DeploymentConfiguration configuration = JNLPRuntime.getConfiguration();
        String previous = configuration.getProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
        boolean previousIntegrityLocked = configuration.isLocked(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
        configuration.unlock(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
        configuration.setProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD, "false");
        try {
            SecurityUtil.loadKeyStore(loaded, file);
        } finally {
            configuration.setProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD, previous);
            if (previousIntegrityLocked) {
                configuration.lock(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
            }
        }
        assertEquals(0, loaded.size());
    }

    @Test
    public void remembersCustomPasswordForLoadsAndStores() throws Exception {
        File file = folder.newFile();
        char[] password = "custom-password".toCharArray();
        createKeystore(file, password);

        DeploymentConfiguration configuration = JNLPRuntime.getConfiguration();
        String previousIntegrity = configuration.getProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
        boolean previousIntegrityLocked = configuration.isLocked(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
        boolean previousHeadless = JNLPRuntime.isHeadless();
        int[] prompts = {0};
        JNLPRuntime.setHeadless(true);
        OutputController.getLogger().setInOutErrController(new StdInOutErrController(
                new ByteArrayOutputStream(), new ByteArrayOutputStream()) {
            @Override
            public synchronized String readLine() {
                prompts[0]++;
                return new String(password);
            }
        });
        try {
            configuration.unlock(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
            configuration.setProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD, "true");
            KeyStore loaded = KeyStore.getInstance("JKS");
            SecurityUtil.loadKeyStore(loaded, file);
            SecurityUtil.loadKeyStore(KeyStore.getInstance("JKS"), file);
            SecurityUtil.storeKeyStore(loaded, file);
            SecurityUtil.storeKeyStore(loaded, file);
        } finally {
            configuration.setProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD, previousIntegrity);
            if (previousIntegrityLocked) {
                configuration.lock(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
            }
            OutputController.getLogger().setInOutErrController(StdInOutErrController.getInstance());
            JNLPRuntime.setHeadless(previousHeadless);
        }

        assertEquals(1, prompts[0]);
        KeyStore reopened = KeyStore.getInstance("JKS");
        try (FileInputStream input = new FileInputStream(file)) {
            reopened.load(input, password);
        }
    }

    @Test
    public void remembersCustomPasswordForStoresWhenIntegrityCheckIsDisabled() throws Exception {
        File file = folder.newFile();
        char[] password = "custom-password".toCharArray();
        createKeystore(file, password);

        DeploymentConfiguration configuration = JNLPRuntime.getConfiguration();
        String previousIntegrity = configuration.getProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
        boolean previousIntegrityLocked = configuration.isLocked(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
        boolean previousHeadless = JNLPRuntime.isHeadless();
        int[] prompts = {0};
        JNLPRuntime.setHeadless(true);
        OutputController.getLogger().setInOutErrController(new StdInOutErrController(
                new ByteArrayOutputStream(), new ByteArrayOutputStream()) {
            @Override
            public synchronized String readLine() {
                prompts[0]++;
                return new String(password);
            }
        });
        try {
            configuration.unlock(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
            configuration.setProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD, "false");
            assertEquals("false", configuration.getProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD));
            KeyStore loaded = KeyStore.getInstance("JKS");
            SecurityUtil.loadKeyStore(loaded, file);
            SecurityUtil.loadKeyStore(KeyStore.getInstance("JKS"), file);
            assertEquals(0, prompts[0]);
            SecurityUtil.storeKeyStore(loaded, file);
            SecurityUtil.storeKeyStore(loaded, file);
        } finally {
            configuration.setProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD, previousIntegrity);
            if (previousIntegrityLocked) {
                configuration.lock(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
            }
            OutputController.getLogger().setInOutErrController(StdInOutErrController.getInstance());
            JNLPRuntime.setHeadless(previousHeadless);
        }

        assertEquals(1, prompts[0]);
        KeyStore reopened = KeyStore.getInstance("JKS");
        try (FileInputStream input = new FileInputStream(file)) {
            reopened.load(input, password);
        }
    }

    @Test
    public void keepsEntriesHiddenByPasswordlessLoadWhenStoring() throws Exception {
        KeyStore roots = KeyStore.getInstance("JKS");
        try (FileInputStream input = new FileInputStream(new File(System.getProperty("java.home"), "lib/security/cacerts"))) {
            roots.load(input, null);
        }
        Enumeration<String> aliases = roots.aliases();
        Certificate first = roots.getCertificate(aliases.nextElement());
        Certificate second = roots.getCertificate(aliases.nextElement());
        Certificate added = roots.getCertificate(aliases.nextElement());

        File file = folder.newFile();
        char[] password = "secret".toCharArray();
        KeyStore pkcs12 = KeyStore.getInstance("PKCS12");
        pkcs12.load(null, null);
        pkcs12.setCertificateEntry("first", first);
        pkcs12.setCertificateEntry("second", second);
        try (FileOutputStream output = new FileOutputStream(file)) {
            pkcs12.store(output, password);
        }

        DeploymentConfiguration configuration = JNLPRuntime.getConfiguration();
        String previousIntegrity = configuration.getProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
        boolean previousIntegrityLocked = configuration.isLocked(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
        boolean previousHeadless = JNLPRuntime.isHeadless();
        JNLPRuntime.setHeadless(true);
        OutputController.getLogger().setInOutErrController(new StdInOutErrController(
                new ByteArrayOutputStream(), new ByteArrayOutputStream()) {
            @Override
            public synchronized String readLine() {
                return new String(password);
            }
        });
        try {
            configuration.unlock(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
            configuration.setProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD, "false");
            KeyStore loaded = KeyStore.getInstance("JKS");
            SecurityUtil.loadKeyStore(loaded, file);
            //precondition: certificates of a PKCS12 file are encrypted and not readable without password
            assertEquals(0, loaded.size());

            loaded.setCertificateEntry("added", added);
            SecurityUtil.storeKeyStore(loaded, file);
        } finally {
            configuration.setProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD, previousIntegrity);
            if (previousIntegrityLocked) {
                configuration.lock(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
            }
            OutputController.getLogger().setInOutErrController(StdInOutErrController.getInstance());
            JNLPRuntime.setHeadless(previousHeadless);
        }

        KeyStore reopened = KeyStore.getInstance("PKCS12");
        try (FileInputStream input = new FileInputStream(file)) {
            reopened.load(input, password);
        }
        assertEquals(3, reopened.size());
        assertEquals(first, reopened.getCertificate("first"));
        assertEquals(second, reopened.getCertificate("second"));
        assertEquals(added, reopened.getCertificate("added"));
    }

    @Test
    public void triesPasswordEnteredForOtherKeystore() throws Exception {
        char[] password = "shared-password".toCharArray();
        File first = folder.newFile();
        File second = folder.newFile();
        createKeystore(first, password);
        createKeystore(second, password);

        int[] prompts = {0};
        runHeadless(() -> {
            prompts[0]++;
            return new String(password);
        }, () -> {
            SecurityUtil.loadKeyStore(KeyStore.getInstance("JKS"), first);
            KeyStore loaded = KeyStore.getInstance("JKS");
            SecurityUtil.loadKeyStore(loaded, second);
            SecurityUtil.storeKeyStore(loaded, second);
        });

        assertEquals(1, prompts[0]);
    }

    private interface KeystoreAction {
        void run() throws Exception;
    }

    private interface PromptAnswer {
        String next();
    }

    private static void runHeadless(PromptAnswer answer, KeystoreAction action) throws Exception {
        boolean previousHeadless = JNLPRuntime.isHeadless();
        JNLPRuntime.setHeadless(true);
        OutputController.getLogger().setInOutErrController(new StdInOutErrController(
                new ByteArrayOutputStream(), new ByteArrayOutputStream()) {
            @Override
            public synchronized String readLine() {
                return answer.next();
            }
        });
        try {
            action.run();
        } finally {
            OutputController.getLogger().setInOutErrController(StdInOutErrController.getInstance());
            JNLPRuntime.setHeadless(previousHeadless);
        }
    }

    @Test
    public void asksAgainWhenRememberedPasswordDoesNotMatchCurrentKeystore() throws Exception {
        File file = folder.newFile();
        char[] originalPassword = "original-password".toCharArray();
        char[] currentPassword = "current-password".toCharArray();
        createKeystore(file, originalPassword);

        DeploymentConfiguration configuration = JNLPRuntime.getConfiguration();
        String previousIntegrity = configuration.getProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
        boolean previousIntegrityLocked = configuration.isLocked(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
        boolean previousHeadless = JNLPRuntime.isHeadless();
        int[] prompts = {0};
        String[] answers = {new String(originalPassword), "wrong-password", new String(currentPassword)};
        byte[][] originalBytes = {Files.readAllBytes(file.toPath())};
        JNLPRuntime.setHeadless(true);
        OutputController.getLogger().setInOutErrController(new StdInOutErrController(
                new ByteArrayOutputStream(), new ByteArrayOutputStream()) {
            @Override
            public synchronized String readLine() throws IOException {
                prompts[0]++;
                if (prompts[0] > 1) {
                    assertArrayEquals(originalBytes[0], Files.readAllBytes(file.toPath()));
                }
                return answers[prompts[0] - 1];
            }
        });
        try {
            configuration.unlock(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
            configuration.setProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD, "true");
            KeyStore loaded = KeyStore.getInstance("JKS");
            SecurityUtil.loadKeyStore(loaded, file);
            KeyStore replacement = KeyStore.getInstance("JKS");
            replacement.load(null, null);
            try (FileOutputStream output = new FileOutputStream(file)) {
                replacement.store(output, currentPassword);
            }
            originalBytes[0] = Files.readAllBytes(file.toPath());

            SecurityUtil.storeKeyStore(loaded, file);
        } finally {
            configuration.setProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD, previousIntegrity);
            if (previousIntegrityLocked) {
                configuration.lock(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
            }
            OutputController.getLogger().setInOutErrController(StdInOutErrController.getInstance());
            JNLPRuntime.setHeadless(previousHeadless);
        }

        assertEquals(3, prompts[0]);
        KeyStore reopened = KeyStore.getInstance("JKS");
        try (FileInputStream input = new FileInputStream(file)) {
            reopened.load(input, currentPassword);
        }
    }

    private static void createKeystore(File file, char[] password) throws Exception {
        KeyStore store = KeyStore.getInstance("JKS");
        store.load(null, null);
        try (FileOutputStream output = new FileOutputStream(file)) {
            store.store(output, password);
        }
    }
}
