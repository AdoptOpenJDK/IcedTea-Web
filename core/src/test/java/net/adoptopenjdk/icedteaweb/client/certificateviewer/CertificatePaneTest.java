package net.adoptopenjdk.icedteaweb.client.certificateviewer;

import net.sourceforge.jnlp.config.DeploymentConfiguration;
import net.sourceforge.jnlp.runtime.JNLPRuntime;
import net.sourceforge.jnlp.security.KeystorePasswordAttempterTestSupport;
import net.sourceforge.jnlp.security.SecurityUtil;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;

import static net.adoptopenjdk.icedteaweb.i18n.Translator.R;
import static net.sourceforge.jnlp.config.ConfigurationConstants.KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD;
import static net.sourceforge.jnlp.config.ConfigurationConstants.KEY_USER_TRUSTED_CA_CERTS;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;
import static org.junit.Assume.assumeTrue;

public class CertificatePaneTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Before
    public void forgetPasswordsOfPreviousTests() {
        //passwords entered in other tests would be tried before prompting, so the expected prompts would not appear
        KeystorePasswordAttempterTestSupport.forgetPasswords();
    }

    @Test(timeout = 20000)
    public void removeButtonPersistsDeletion() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        File file = folder.newFile();
        KeyStore roots = KeyStore.getInstance("JKS");
        try (FileInputStream input = new FileInputStream(new File(System.getProperty("java.home"), "lib/security/cacerts"))) {
            roots.load(input, null);
        }
        Enumeration<String> aliases = roots.aliases();
        X509Certificate first = (X509Certificate) roots.getCertificate(aliases.nextElement());
        X509Certificate second = (X509Certificate) roots.getCertificate(aliases.nextElement());
        char[] password = "custom-password".toCharArray();
        KeyStore store = KeyStore.getInstance("JKS");
        store.load(null, null);
        store.setCertificateEntry("first", first);
        store.setCertificateEntry("second", second);
        try (FileOutputStream output = new FileOutputStream(file)) {
            store.store(output, password);
        }

        DeploymentConfiguration config = JNLPRuntime.getConfiguration();
        String oldPath = config.getProperty(KEY_USER_TRUSTED_CA_CERTS);
        String oldIntegrity = config.getProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
        boolean oldIntegrityLocked = config.isLocked(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
        boolean oldHeadless = JNLPRuntime.isHeadless();
        int[] prompts = {0};
        try {
            config.setProperty(KEY_USER_TRUSTED_CA_CERTS, file.getAbsolutePath());
            config.unlock(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
            config.setProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD, "false");
            JNLPRuntime.setHeadless(false);
            SwingUtilities.invokeAndWait(() -> {
                CertificatePane pane = new CertificatePane(null);
                JTable table = find(pane.tabbedPane.getComponentAt(0), JTable.class, null);
                assertNotNull(table);
                assertEquals(2, table.getRowCount());
                String firstSubject = SecurityUtil.getCN(first.getSubjectX500Principal().getName());
                int row = firstSubject.equals(table.getValueAt(0, 0)) ? 0 : 1;
                assertEquals(firstSubject, table.getValueAt(row, 0));
                table.setRowSelectionInterval(row, row);
                JButton remove = find(pane, JButton.class, R("CVRemove"));
                assertNotNull(remove);
                Timer dialogs = new Timer(50, event -> {
                    for (Window window : Window.getWindows()) {
                        if (!(window instanceof JDialog) || !window.isShowing()) {
                            continue;
                        }
                        JOptionPane dialog = find(window, JOptionPane.class, null);
                        if (dialog != null && R("CVRemoveConfirmTitle").equals(((JDialog) window).getTitle())) {
                            dialog.setValue(JOptionPane.YES_OPTION);
                        } else if (dialog != null && R("KSTitle").equals(((JDialog) window).getTitle())) {
                            int attempt = ++prompts[0];
                            if (attempt <= 2) {
                                dialog.setInputValue(attempt == 1 ? "wrong-password" : new String(password));
                            }
                            dialog.setValue(attempt <= 2 ? JOptionPane.OK_OPTION : JOptionPane.CANCEL_OPTION);
                        }
                    }
                });
                dialogs.start();
                try {
                    remove.doClick();
                } finally {
                    dialogs.stop();
                }
            });
        } finally {
            config.setProperty(KEY_USER_TRUSTED_CA_CERTS, oldPath);
            config.setProperty(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD, oldIntegrity);
            if (oldIntegrityLocked) {
                config.lock(KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD);
            }
            JNLPRuntime.setHeadless(oldHeadless);
        }
        assertEquals(2, prompts[0]);
        KeyStore reopened = KeyStore.getInstance("JKS");
        try (FileInputStream input = new FileInputStream(file)) {
            reopened.load(input, password);
        }
        assertEquals(1, reopened.size());
        assertFalse(reopened.containsAlias("first"));
        assertEquals(second, reopened.getCertificate("second"));
    }

    @Test(timeout = 20000)
    public void failedRemovalShowsErrorAndKeepsCertificateListed() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        File file = folder.newFile();
        KeyStore roots = KeyStore.getInstance("JKS");
        try (FileInputStream input = new FileInputStream(new File(System.getProperty("java.home"), "lib/security/cacerts"))) {
            roots.load(input, null);
        }
        KeyStore store = KeyStore.getInstance("JKS");
        store.load(null, null);
        store.setCertificateEntry("only", roots.getCertificate(roots.aliases().nextElement()));
        try (FileOutputStream output = new FileOutputStream(file)) {
            store.store(output, "changeit".toCharArray());
        }
        assumeTrue(file.setReadOnly() && !file.canWrite());

        DeploymentConfiguration config = JNLPRuntime.getConfiguration();
        String oldPath = config.getProperty(KEY_USER_TRUSTED_CA_CERTS);
        boolean oldHeadless = JNLPRuntime.isHeadless();
        List<Object> errors = new ArrayList<>();
        try {
            config.setProperty(KEY_USER_TRUSTED_CA_CERTS, file.getAbsolutePath());
            JNLPRuntime.setHeadless(false);
            SwingUtilities.invokeAndWait(() -> {
                CertificatePane pane = new CertificatePane(null);
                JTable table = find(pane.tabbedPane.getComponentAt(0), JTable.class, null);
                assertEquals(1, table.getRowCount());
                table.setRowSelectionInterval(0, 0);
                Timer dialogs = new Timer(50, event -> {
                    for (Window window : Window.getWindows()) {
                        if (!(window instanceof JDialog) || !window.isShowing()) {
                            continue;
                        }
                        JOptionPane dialog = find(window, JOptionPane.class, null);
                        if (dialog == null) {
                            continue;
                        }
                        if (dialog.getMessageType() == JOptionPane.ERROR_MESSAGE) {
                            errors.add(dialog.getMessage());
                        }
                        dialog.setValue(JOptionPane.YES_OPTION);
                    }
                });
                dialogs.start();
                try {
                    find(pane, JButton.class, R("CVRemove")).doClick();
                } finally {
                    dialogs.stop();
                }
                assertEquals(1, table.getRowCount());
            });
        } finally {
            file.setWritable(true);
            config.setProperty(KEY_USER_TRUSTED_CA_CERTS, oldPath);
            JNLPRuntime.setHeadless(oldHeadless);
        }
        assertEquals(1, errors.size());
        assertTrue(errors.get(0).toString().contains(file.getName()));
    }

    private static <T extends Component> T find(Component component, Class<T> type, String buttonText) {
        if (type.isInstance(component) && (buttonText == null || buttonText.equals(((JButton) component).getText()))) {
            return type.cast(component);
        }
        if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) {
                T found = find(child, type, buttonText);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
