package net.adoptopenjdk.icedteaweb.client.parts.dialogs.security;

import net.sourceforge.jnlp.config.DeploymentConfiguration;
import net.sourceforge.jnlp.config.PathsAndFiles;
import net.sourceforge.jnlp.config.Setting;
import net.sourceforge.jnlp.runtime.JNLPRuntime;
import net.sourceforge.jnlp.security.AccessType;
import net.sourceforge.jnlp.security.CertVerifier;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.AbstractButton;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Proxy;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.function.Predicate;

import static net.adoptopenjdk.icedteaweb.i18n.Translator.R;
import static net.sourceforge.jnlp.config.ConfigurationConstants.KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD;
import static net.sourceforge.jnlp.config.ConfigurationConstants.KEY_USER_TRUSTED_CERTS;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;
import static org.junit.Assume.assumeTrue;

public class CertWarningPaneTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test(timeout = 20000)
    public void permanentTrustPersistsPublisherCertificate() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        KeyStore roots = KeyStore.getInstance("JKS");
        try (FileInputStream input = new FileInputStream(new File(System.getProperty("java.home"), "lib/security/cacerts"))) {
            roots.load(input, null);
        }
        Enumeration<String> aliases = roots.aliases();
        Certificate publisher = roots.getCertificate(aliases.nextElement());
        Certificate retained = roots.getCertificate(aliases.nextElement());
        File file = folder.newFile("trusted.certs");
        char[] password = "changeit".toCharArray();
        KeyStore store = KeyStore.getInstance("JKS");
        store.load(null, null);
        store.setCertificateEntry("retained", retained);
        try (FileOutputStream output = new FileOutputStream(file)) {
            store.store(output, password);
        }

        CertVerifier verifier = (CertVerifier) Proxy.newProxyInstance(CertVerifier.class.getClassLoader(),
                new Class<?>[]{CertVerifier.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getPublisher": return publisher;
                        case "getRootInCaCerts":
                        case "getAlreadyTrustPublisher": return false;
                        default: throw new AssertionError(method);
                    }
                });
        DeploymentConfiguration config = JNLPRuntime.getConfiguration();
        Setting trustedCerts = config.getRaw().get(KEY_USER_TRUSTED_CERTS);
        String oldPath = trustedCerts.getValue();
        String oldIntegrity = config.getProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
        boolean oldHeadless = JNLPRuntime.isHeadless();
        try {
            trustedCerts.setValue(file.getAbsolutePath());
            assertEquals(file.getCanonicalFile(), PathsAndFiles.USER_CERTS.getFile().getCanonicalFile());
            config.setProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD, "false");
            JNLPRuntime.setHeadless(false);
            SwingUtilities.invokeAndWait(() -> {
                SecurityDialog dialog = new SecurityDialog(SecurityDialogs.DialogType.CERT_WARNING,
                        AccessType.UNVERIFIED, null, verifier, null, new Object[]{null});
                try {
                    SecurityDialogPanel panel = SecurityDialog.getPanel(dialog);
                    AbstractButton trust = find(panel, AbstractButton.class,
                            button -> R("SAlwaysTrustPublisher").equals(button.getText()));
                    AbstractButton run = find(panel, AbstractButton.class,
                            button -> R("ButRun").equals(button.getText()));
                    assertNotNull(trust);
                    assertNotNull(run);
                    trust.setSelected(true);
                    run.doClick();
                } finally {
                    dialog.getViwableDialog().dispose();
                }
            });
        } finally {
            trustedCerts.setValue(oldPath);
            config.setProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD, oldIntegrity);
            JNLPRuntime.setHeadless(oldHeadless);
        }

        KeyStore reopened = KeyStore.getInstance("JKS");
        try (FileInputStream input = new FileInputStream(file)) {
            reopened.load(input, password);
        }
        assertEquals(2, reopened.size());
        assertEquals(retained, reopened.getCertificate("retained"));
        assertNotNull(reopened.getCertificateAlias(publisher));
    }

    @Test(timeout = 20000)
    public void failedPermanentTrustShowsError() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        KeyStore roots = KeyStore.getInstance("JKS");
        try (FileInputStream input = new FileInputStream(new File(System.getProperty("java.home"), "lib/security/cacerts"))) {
            roots.load(input, null);
        }
        Certificate publisher = roots.getCertificate(roots.aliases().nextElement());
        File file = folder.newFile("trusted.certs");
        KeyStore store = KeyStore.getInstance("JKS");
        store.load(null, null);
        try (FileOutputStream output = new FileOutputStream(file)) {
            store.store(output, "changeit".toCharArray());
        }
        assumeTrue(file.setReadOnly() && !file.canWrite());

        CertVerifier verifier = (CertVerifier) Proxy.newProxyInstance(CertVerifier.class.getClassLoader(),
                new Class<?>[]{CertVerifier.class}, (proxy, method, args) ->
                        "getPublisher".equals(method.getName()) ? publisher : (Object) false);
        Setting trustedCerts = JNLPRuntime.getConfiguration().getRaw().get(KEY_USER_TRUSTED_CERTS);
        String oldPath = trustedCerts.getValue();
        boolean oldHeadless = JNLPRuntime.isHeadless();
        List<Object> errors = new ArrayList<>();
        try {
            trustedCerts.setValue(file.getAbsolutePath());
            JNLPRuntime.setHeadless(false);
            SwingUtilities.invokeAndWait(() -> {
                SecurityDialog dialog = new SecurityDialog(SecurityDialogs.DialogType.CERT_WARNING,
                        AccessType.UNVERIFIED, null, verifier, null, new Object[]{null});
                Timer dialogs = new Timer(50, event -> {
                    for (Window window : Window.getWindows()) {
                        JOptionPane pane = window.isShowing() ? find(window, JOptionPane.class, p -> true) : null;
                        if (pane != null) {
                            errors.add(pane.getMessage());
                            pane.setValue(JOptionPane.OK_OPTION);
                        }
                    }
                });
                dialogs.start();
                try {
                    ((CertWarningPane) SecurityDialog.getPanel(dialog)).saveCert();
                } finally {
                    dialogs.stop();
                    dialog.getViwableDialog().dispose();
                }
            });
        } finally {
            file.setWritable(true);
            trustedCerts.setValue(oldPath);
            JNLPRuntime.setHeadless(oldHeadless);
        }
        assertEquals(1, errors.size());
        assertTrue(errors.get(0).toString().contains(file.getName()));
    }

    private static <T extends Component> T find(Component component, Class<T> type, Predicate<T> matches) {
        if (type.isInstance(component) && matches.test(type.cast(component))) {
            return type.cast(component);
        }
        if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) {
                T found = find(child, type, matches);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}