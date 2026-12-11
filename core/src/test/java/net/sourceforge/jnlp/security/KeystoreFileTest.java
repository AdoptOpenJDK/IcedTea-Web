package net.sourceforge.jnlp.security;

import net.sourceforge.jnlp.config.Defaults;
import net.sourceforge.jnlp.config.DeploymentConfiguration;
import net.sourceforge.jnlp.runtime.JNLPRuntime;
import net.sourceforge.jnlp.util.logging.OutputController;
import net.sourceforge.jnlp.util.logging.StdInOutErrController;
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
import java.security.cert.Certificate;
import java.util.Enumeration;

import static net.sourceforge.jnlp.config.ConfigurationConstants.KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class KeystoreFileTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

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
        char[] password = "   ".toCharArray();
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
        configuration.setProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD, "false");
        try {
            SecurityUtil.loadKeyStore(loaded, file);
        } finally {
            configuration.setProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD, previous);
        }
        assertEquals(0, loaded.size());
    }
}