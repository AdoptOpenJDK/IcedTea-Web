package net.adoptopenjdk.icedteaweb.resources;

import javax.net.ssl.SSLException;
import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.PortUnreachableException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Signals that a resource could not be obtained (neither from the cache nor from the server).
 * The {@link #getReason() reason} classifies the underlying cause, which is available via {@link #getCause()}.
 */
public class ResourceUnavailableException extends IOException {

    public enum Reason {
        /** The host name of the server could not be resolved (DNS failure or no network). */
        UNKNOWN_HOST(true),
        /** The server could not be reached (connection refused, no route to host, ...). */
        CONNECTION_FAILED(true),
        /** The connection or the read from the server timed out. */
        TIMEOUT(true),
        /** The server answered with an HTTP status 5xx. */
        HTTP_SERVER_ERROR(true),
        /** The server answered with an HTTP status 4xx (e.g. 404 not found, 403 forbidden). */
        HTTP_CLIENT_ERROR(false),
        /** The server answered with another non successful HTTP status. */
        HTTP_OTHER_ERROR(false),
        /** The SSL/TLS handshake failed (e.g. untrusted certificate). */
        SSL_ERROR(false),
        /** Any other reason. */
        OTHER(false);

        private final boolean serverNotReachable;

        Reason(final boolean serverNotReachable) {
            this.serverNotReachable = serverNotReachable;
        }

        /**
         * @return true if this reason indicates that the server is (temporarily) not reachable or not responding.
         */
        public boolean isServerNotReachable() {
            return serverNotReachable;
        }
    }

    private final URL location;
    private final Reason reason;
    private final Integer httpStatusCode;

    public ResourceUnavailableException(final URL location, final Throwable cause) {
        super(createMessage(location, cause), cause);
        this.location = location;
        final Optional<HttpStatusException> httpStatus = findInCauseChain(cause, HttpStatusException.class);
        this.httpStatusCode = httpStatus.map(HttpStatusException::getStatusCode).orElse(null);
        this.reason = classify(cause);
    }

    public URL getLocation() {
        return location;
    }

    public Reason getReason() {
        return reason;
    }

    /**
     * @return the HTTP status code returned by the server, if the failure was caused by a non successful HTTP status.
     */
    public Optional<Integer> getHttpStatusCode() {
        return Optional.ofNullable(httpStatusCode);
    }

    public boolean isServerNotReachable() {
        return reason.isServerNotReachable();
    }

    private static String createMessage(final URL location, final Throwable cause) {
        final String base = "Error fetching file from " + location;
        if (cause == null) {
            return base;
        }
        return base + " - " + cause.getClass().getSimpleName() + ": " + cause.getMessage();
    }

    private static Reason classify(final Throwable cause) {
        if (cause == null) {
            return Reason.OTHER;
        }

        final Optional<HttpStatusException> httpStatus = findInCauseChain(cause, HttpStatusException.class);
        if (httpStatus.isPresent()) {
            final HttpStatusException e = httpStatus.get();
            if (e.isServerError()) {
                return Reason.HTTP_SERVER_ERROR;
            }
            if (e.isClientError()) {
                return Reason.HTTP_CLIENT_ERROR;
            }
            return Reason.HTTP_OTHER_ERROR;
        }
        if (findInCauseChain(cause, UnknownHostException.class).isPresent()) {
            return Reason.UNKNOWN_HOST;
        }
        if (findInCauseChain(cause, SocketTimeoutException.class).isPresent()) {
            return Reason.TIMEOUT;
        }
        if (findInCauseChain(cause, ConnectException.class).isPresent()
                || findInCauseChain(cause, NoRouteToHostException.class).isPresent()
                || findInCauseChain(cause, PortUnreachableException.class).isPresent()) {
            return Reason.CONNECTION_FAILED;
        }
        if (findInCauseChain(cause, SSLException.class).isPresent()) {
            return Reason.SSL_ERROR;
        }
        return Reason.OTHER;
    }

    private static <T extends Throwable> Optional<T> findInCauseChain(final Throwable throwable, final Class<T> type) {
        final List<Throwable> visited = new ArrayList<>();
        Throwable current = throwable;
        while (current != null && !visited.contains(current)) {
            if (type.isInstance(current)) {
                return Optional.of(type.cast(current));
            }
            visited.add(current);
            current = current.getCause();
        }
        return Optional.empty();
    }
}
