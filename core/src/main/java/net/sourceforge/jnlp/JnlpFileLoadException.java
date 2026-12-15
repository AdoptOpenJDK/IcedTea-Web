package net.sourceforge.jnlp;

import net.adoptopenjdk.icedteaweb.resources.ResourceUnavailableException;
import net.adoptopenjdk.icedteaweb.xmlparser.ParseException;

import java.net.URL;
import java.util.Optional;

import static net.adoptopenjdk.icedteaweb.util.ThrowableUtils.findInCauseChain;

/**
 * Signals that the main JNLP file of an application could not be loaded (downloaded or parsed).
 * The {@link #getCause() cause} carries the reason, e.g. a
 * {@link ResourceUnavailableException} or a {@link ParseException}.
 */
public class JnlpFileLoadException extends LaunchException {

    /**
     * Classification of why the JNLP file could not be loaded.
     */
    public enum Kind {
        /** The server is not reachable or not responding (network problem, timeout, HTTP 5xx). */
        SERVER_NOT_REACHABLE,
        /** The server answered but did not deliver the file (e.g. HTTP 4xx). */
        NOT_AVAILABLE_ON_SERVER,
        /** No secure connection to the server could be established. */
        SECURE_CONNECTION_FAILED,
        /** The file was loaded but is not a valid JNLP file. */
        INVALID_FILE,
        /** Any other reason. */
        OTHER
    }

    private static final String BUG_REPORT_HINT = "You can try to download this file manually and send it as bug report to IcedTea-Web team.";

    private final URL location;
    private final Kind kind;

    /**
     * The JNLP file could not be obtained, neither from the cache nor from the server.
     *
     * @param location   the location of the JNLP file
     * @param parsedFile a previously parsed version of the JNLP file (e.g. if a newer version referenced by
     *                   its {@code href} could not be loaded), may be {@code null}
     * @param cause      the reason why the file could not be obtained
     */
    public JnlpFileLoadException(final URL location, final JNLPFile parsedFile, final ResourceUnavailableException cause) {
        this(location, parsedFile, cause, kindOf(cause), "Download Error",
                "Could not download the JNLP file at '" + location + "' (" + describe(cause) + ").",
                cause.isServerNotReachable()
                        ? "The server is not reachable or not responding. Please try again later."
                        : "The server did not deliver the file or the connection to the server failed.");
    }

    /**
     * The JNLP file was obtained but its content could not be parsed.
     *
     * @param location   the location of the JNLP file
     * @param parsedFile a previously parsed version of the JNLP file (e.g. if a newer version referenced by
     *                   its {@code href} could not be parsed), may be {@code null}
     * @param cause      the parse error
     */
    public JnlpFileLoadException(final URL location, final JNLPFile parsedFile, final ParseException cause) {
        this(location, parsedFile, cause, Kind.INVALID_FILE, "Parse Error",
                "Could not parse the JNLP file at '" + location + "'.",
                BUG_REPORT_HINT);
    }

    /**
     * The JNLP file could not be loaded for any other reason.
     * The {@link #getKind() kind} is derived from the cause chain, so a wrapped
     * {@link ResourceUnavailableException} or {@link ParseException} is still classified correctly.
     *
     * @param location   the location of the JNLP file
     * @param parsedFile a previously parsed version of the JNLP file (e.g. if a newer version referenced by
     *                   its {@code href} could not be loaded), may be {@code null}
     * @param cause      the reason why the file could not be loaded
     */
    public JnlpFileLoadException(final URL location, final JNLPFile parsedFile, final Exception cause) {
        this(location, parsedFile, cause, kindOfAny(cause), "Read Error",
                "Could not read or parse the JNLP file at '" + location + "'.",
                BUG_REPORT_HINT);
    }

    private JnlpFileLoadException(final URL location, final JNLPFile parsedFile, final Exception cause, final Kind kind, final String category, final String summary, final String description) {
        super(parsedFile, cause, FATAL, category, summary, description);
        this.location = location;
        this.kind = kind;
    }

    /**
     * @return the location of the JNLP file which could not be loaded.
     */
    public URL getLocation() {
        return location;
    }

    /**
     * @return the title of the application taken from the previously parsed JNLP file, if there is one.
     */
    public Optional<String> getApplicationName() {
        final JNLPFile file = getFile();
        if (file == null) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(file.getTitleFromJnlp())
                    .map(String::trim)
                    .filter(title -> !title.isEmpty());
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    /**
     * @return the classification of why the JNLP file could not be loaded.
     */
    public Kind getKind() {
        return kind;
    }

    private static Kind kindOfAny(final Exception cause) {
        return findInCauseChain(cause, ResourceUnavailableException.class)
                .map(JnlpFileLoadException::kindOf)
                .orElseGet(() -> findInCauseChain(cause, ParseException.class).isPresent() ? Kind.INVALID_FILE : Kind.OTHER);
    }

    private static Kind kindOf(final ResourceUnavailableException cause) {
        if (cause.isServerNotReachable()) {
            return Kind.SERVER_NOT_REACHABLE;
        }
        switch (cause.getReason()) {
            case HTTP_CLIENT_ERROR:
            case HTTP_OTHER_ERROR:
                return Kind.NOT_AVAILABLE_ON_SERVER;
            case SSL_ERROR:
                return Kind.SECURE_CONNECTION_FAILED;
            default:
                return Kind.OTHER;
        }
    }

    private static String describe(final ResourceUnavailableException cause) {
        return cause.getHttpStatusCode()
                .map(status -> cause.getReason() + ", HTTP " + status)
                .orElseGet(() -> String.valueOf(cause.getReason()));
    }
}
