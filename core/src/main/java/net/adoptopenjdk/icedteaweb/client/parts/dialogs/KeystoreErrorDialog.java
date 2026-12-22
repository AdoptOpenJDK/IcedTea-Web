package net.adoptopenjdk.icedteaweb.client.parts.dialogs;

import net.sourceforge.jnlp.runtime.JNLPRuntime;
import net.sourceforge.jnlp.util.logging.OutputController;

import javax.swing.JOptionPane;
import java.awt.Component;

import static net.adoptopenjdk.icedteaweb.i18n.Translator.R;

/**
 * Informs the user that a change to a keystore could not be written.
 */
public final class KeystoreErrorDialog {

    private KeystoreErrorDialog() {
    }

    public static void showSaveFailed(final Component parent, final String keystorePath, final Exception cause) {
        show(parent, "KSsaveCertFailed", keystorePath, cause);
    }

    public static void showRemoveFailed(final Component parent, final String keystorePath, final Exception cause) {
        show(parent, "KSremoveCertFailed", keystorePath, cause);
    }

    private static void show(final Component parent, final String messageKey, final String keystorePath, final Exception cause) {
        final String reason = cause.getMessage() != null ? cause.getMessage() : cause.toString();
        final String message = R(messageKey, keystorePath, reason);
        if (JNLPRuntime.isHeadless()) {
            OutputController.getLogger().printOutLn(message);
        } else {
            JOptionPane.showMessageDialog(parent, message, R("KSTitle"), JOptionPane.ERROR_MESSAGE);
        }
    }
}
