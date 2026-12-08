package net.adoptopenjdk.icedteaweb.client;

import net.adoptopenjdk.icedteaweb.logging.Logger;
import net.adoptopenjdk.icedteaweb.logging.LoggerFactory;
import net.adoptopenjdk.icedteaweb.resources.cache.Cache;
import net.adoptopenjdk.icedteaweb.ui.swing.ScreenFinder;
import net.adoptopenjdk.icedteaweb.ui.swing.SwingUtils;
import net.sourceforge.jnlp.JNLPFile;
import net.sourceforge.jnlp.JnlpFileLoadException;
import net.sourceforge.jnlp.ParserSettings;
import net.sourceforge.jnlp.util.ImageResources;

import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import java.io.File;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static net.adoptopenjdk.icedteaweb.StringUtils.isBlank;
import static net.adoptopenjdk.icedteaweb.i18n.Translator.R;

/**
 * End user dialog which is shown if the JNLP file of an application could not be loaded.
 * <p>
 * In contrast to {@link BasicExceptionDialog} it only shows a plain message without technical details
 * (these are only of interest for the support and are logged anyway) and does not offer any further
 * actions (like purging the cache) to the user.
 * <p>
 * The message names the application. The name is taken from a version of the JNLP file which was cached
 * during an earlier start. If no such version exists, the location of the JNLP file is shown instead.
 */
public final class JnlpFileLoadErrorDialog {

    private static final Logger LOG = LoggerFactory.getLogger(JnlpFileLoadErrorDialog.class);

    private static final int MESSAGE_WIDTH_IN_PIXEL = 400;

    private static final AtomicInteger dialogInstances = new AtomicInteger();

    private JnlpFileLoadErrorDialog() {
        throw new RuntimeException("do not instantiate");
    }

    /**
     * Must be invoked from the Swing EDT. Blocks until the user closes the dialog.
     * {@link #willBeShown()} must have been called before (outside of the EDT).
     *
     * @param exception the exception describing why the JNLP file could not be loaded
     */
    public static void show(final JnlpFileLoadException exception) {
        Objects.requireNonNull(exception);
        try {
            final String applicationName = findApplicationName(exception).orElse(null);
            final String message = createMessage(exception.getKind(), getDisplayName(exception.getLocation(), applicationName));
            final JLabel messageLabel = new JLabel(toHtml(message));

            final JOptionPane optionPane = new JOptionPane(messageLabel, JOptionPane.ERROR_MESSAGE, JOptionPane.DEFAULT_OPTION);
            final JDialog dialog = optionPane.createDialog(getTitle());
            dialog.setName("JnlpFileLoadErrorDialog");
            dialog.setIconImages(ImageResources.INSTANCE.getApplicationImages());
            SwingUtils.info(dialog);

            dialog.pack();
            dialog.setResizable(false);
            dialog.setAlwaysOnTop(true);
            ScreenFinder.centerWindowsToCurrentScreen(dialog);
            dialog.setVisible(true);
            dialog.dispose();
        } finally {
            dialogInstances.decrementAndGet();
        }
    }

    /**
     * Must be called before the dialog is scheduled to be shown on the EDT,
     * so {@link #isShown()} returns true until the dialog is closed.
     */
    public static void willBeShown() {
        dialogInstances.incrementAndGet();
    }

    public static boolean isShown() {
        return dialogInstances.get() > 0;
    }

    /**
     * @return a generic title which does not depend on the application name or location.
     */
    static String getTitle() {
        return R("JLETitle");
    }

    /**
     * @param kind        why the JNLP file could not be loaded
     * @param displayName the name of the application (or the location of the JNLP file)
     * @return the localized message for the end user
     */
    static String createMessage(final JnlpFileLoadException.Kind kind, final String displayName) {
        return R(getMessageKey(kind), displayName);
    }

    static String getMessageKey(final JnlpFileLoadException.Kind kind) {
        switch (kind) {
            case SERVER_NOT_REACHABLE:
                return "JLEServerNotReachable";
            case NOT_AVAILABLE_ON_SERVER:
                return "JLENotAvailableOnServer";
            case SECURE_CONNECTION_FAILED:
                return "JLESecureConnectionFailed";
            case INVALID_FILE:
                return "JLEInvalidFile";
            default:
                return "JLEOther";
        }
    }

    /**
     * @return the name of the application if known, otherwise the location of the JNLP file.
     */
    static String getDisplayName(final URL location, final String applicationName) {
        return isBlank(applicationName) ? location.toExternalForm() : applicationName.trim();
    }

    /**
     * Determines the name of the application. Preferably from the JNLP file which was already parsed before loading failed
     * (e.g. if only the newer version referenced by its {@code href} could not be loaded),
     * otherwise from a version of the JNLP file which was cached during an earlier start.
     */
    static Optional<String> findApplicationName(final JnlpFileLoadException exception) {
        final Optional<String> fromParsedFile = exception.getApplicationName();
        if (fromParsedFile.isPresent()) {
            return fromParsedFile;
        }
        return findApplicationNameInCache(exception.getLocation());
    }

    /**
     * Tries to determine the application title from a version of the JNLP file which was cached during an earlier start.
     */
    static Optional<String> findApplicationNameInCache(final URL location) {
        if (location == null) {
            return Optional.empty();
        }
        try {
            if (!Cache.isCached(location, null)) {
                return Optional.empty();
            }
            final File cachedFile = Cache.getCacheFile(location, null);
            if (cachedFile == null || !cachedFile.isFile()) {
                return Optional.empty();
            }
            try (InputStream input = Files.newInputStream(cachedFile.toPath())) {
                final JNLPFile jnlpFile = new JNLPFile(input, new ParserSettings());
                final String title = jnlpFile.getTitleFromJnlp();
                return isBlank(title) ? Optional.empty() : Optional.of(title.trim());
            }
        } catch (Exception e) {
            LOG.debug("Could not determine application name from cached JNLP file of {}: {}", location, e.getMessage());
            return Optional.empty();
        }
    }

    private static String toHtml(final String text) {
        final String escaped = text
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
        return "<html><body style='width: " + MESSAGE_WIDTH_IN_PIXEL + "px'>" + escaped + "</body></html>";
    }
}
