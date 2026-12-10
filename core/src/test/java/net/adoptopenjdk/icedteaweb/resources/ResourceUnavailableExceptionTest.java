package net.adoptopenjdk.icedteaweb.resources;

import org.junit.Test;

import javax.net.ssl.SSLHandshakeException;
import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.util.concurrent.ExecutionException;

import static net.adoptopenjdk.icedteaweb.resources.ResourceUnavailableException.Reason.CONNECTION_FAILED;
import static net.adoptopenjdk.icedteaweb.resources.ResourceUnavailableException.Reason.HTTP_CLIENT_ERROR;
import static net.adoptopenjdk.icedteaweb.resources.ResourceUnavailableException.Reason.HTTP_OTHER_ERROR;
import static net.adoptopenjdk.icedteaweb.resources.ResourceUnavailableException.Reason.HTTP_SERVER_ERROR;
import static net.adoptopenjdk.icedteaweb.resources.ResourceUnavailableException.Reason.OTHER;
import static net.adoptopenjdk.icedteaweb.resources.ResourceUnavailableException.Reason.SSL_ERROR;
import static net.adoptopenjdk.icedteaweb.resources.ResourceUnavailableException.Reason.TIMEOUT;
import static net.adoptopenjdk.icedteaweb.resources.ResourceUnavailableException.Reason.UNKNOWN_HOST;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class ResourceUnavailableExceptionTest {

    private static final URL LOCATION = url("https://example.com/app.jnlp");

    @Test
    public void classifiesNetworkProblems() {
        assertEquals(UNKNOWN_HOST, reasonOf(new UnknownHostException("example.com")));
        assertEquals(CONNECTION_FAILED, reasonOf(new ConnectException("Connection refused")));
        assertEquals(CONNECTION_FAILED, reasonOf(new NoRouteToHostException()));
        assertEquals(TIMEOUT, reasonOf(new SocketTimeoutException("connect timed out")));
    }

    @Test
    public void classifiesHttpStatus() {
        assertEquals(HTTP_CLIENT_ERROR, reasonOf(new HttpStatusException(LOCATION, 404)));
        assertEquals(HTTP_CLIENT_ERROR, reasonOf(new HttpStatusException(LOCATION, 403)));
        assertEquals(HTTP_SERVER_ERROR, reasonOf(new HttpStatusException(LOCATION, 503)));
        assertEquals(HTTP_OTHER_ERROR, reasonOf(new HttpStatusException(LOCATION, 304)));
    }

    @Test
    public void classifiesOtherProblems() {
        assertEquals(SSL_ERROR, reasonOf(new SSLHandshakeException("PKIX path building failed")));
        assertEquals(OTHER, reasonOf(new IOException("something")));
        assertEquals(OTHER, reasonOf(null));
    }

    @Test
    public void findsCauseInWrappedExceptions() {
        assertEquals(CONNECTION_FAILED, reasonOf(new ExecutionException(new RuntimeException(new ConnectException()))));
    }

    @Test
    public void serverNotReachableOnlyForNetworkProblemsAndServerErrors() {
        assertTrue(new ResourceUnavailableException(LOCATION, new ConnectException()).isServerNotReachable());
        assertTrue(new ResourceUnavailableException(LOCATION, new UnknownHostException()).isServerNotReachable());
        assertTrue(new ResourceUnavailableException(LOCATION, new SocketTimeoutException()).isServerNotReachable());
        assertTrue(new ResourceUnavailableException(LOCATION, new HttpStatusException(LOCATION, 502)).isServerNotReachable());
        assertFalse(new ResourceUnavailableException(LOCATION, new HttpStatusException(LOCATION, 404)).isServerNotReachable());
        assertFalse(new ResourceUnavailableException(LOCATION, new SSLHandshakeException("x")).isServerNotReachable());
        assertFalse(new ResourceUnavailableException(LOCATION, null).isServerNotReachable());
    }

    @Test
    public void keepsLocationCauseAndHttpStatus() {
        final HttpStatusException cause = new HttpStatusException(LOCATION, 404);
        final ResourceUnavailableException ex = new ResourceUnavailableException(LOCATION, cause);
        assertSame(cause, ex.getCause());
        assertEquals(LOCATION, ex.getLocation());
        assertEquals(Integer.valueOf(404), ex.getHttpStatusCode().orElse(null));
        assertFalse(new ResourceUnavailableException(LOCATION, new ConnectException()).getHttpStatusCode().isPresent());
    }

    private static ResourceUnavailableException.Reason reasonOf(Throwable cause) {
        return new ResourceUnavailableException(LOCATION, cause).getReason();
    }

    private static URL url(String s) {
        try {
            return new URL(s);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
