package net.adoptopenjdk.icedteaweb.util;

import org.junit.Test;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.ConnectException;
import java.util.Optional;
import java.util.concurrent.ExecutionException;

import static net.adoptopenjdk.icedteaweb.util.ThrowableUtils.findInCauseChain;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;

public class ThrowableUtilsTest {

    @Test
    public void nullThrowableReturnsEmpty() {
        assertFalse(findInCauseChain(null, IOException.class).isPresent());
    }

    @Test
    public void findsThrowableItself() {
        final IOException ex = new IOException("top");
        assertSame(ex, findInCauseChain(ex, IOException.class).orElse(null));
    }

    @Test
    public void findsDirectCause() {
        final ConnectException cause = new ConnectException("refused");
        final RuntimeException ex = new RuntimeException(cause);
        assertSame(cause, findInCauseChain(ex, ConnectException.class).orElse(null));
    }

    @Test
    public void findsDeeplyNestedCause() {
        final ConnectException root = new ConnectException("refused");
        final Exception ex = new ExecutionException(new RuntimeException(new IllegalStateException(root)));
        assertSame(root, findInCauseChain(ex, ConnectException.class).orElse(null));
    }

    @Test
    public void findsSubclassOfRequestedType() {
        final FileNotFoundException cause = new FileNotFoundException("missing");
        final RuntimeException ex = new RuntimeException(cause);
        assertSame(cause, findInCauseChain(ex, IOException.class).orElse(null));
    }

    @Test
    public void doesNotFindSuperclassOfRequestedType() {
        final RuntimeException ex = new RuntimeException(new IOException("io"));
        assertFalse(findInCauseChain(ex, FileNotFoundException.class).isPresent());
    }

    @Test
    public void returnsOutermostMatch() {
        final IOException inner = new IOException("inner");
        final IOException outer = new IOException("outer", inner);
        final RuntimeException ex = new RuntimeException(outer);
        assertSame(outer, findInCauseChain(ex, IOException.class).orElse(null));
    }

    @Test
    public void returnsEmptyIfTypeIsNotInChain() {
        final Exception ex = new ExecutionException(new RuntimeException(new IllegalStateException()));
        assertFalse(findInCauseChain(ex, IOException.class).isPresent());
    }

    @Test
    public void findsErrors() {
        final OutOfMemoryError error = new OutOfMemoryError();
        final RuntimeException ex = new RuntimeException(error);
        assertSame(error, findInCauseChain(ex, Error.class).orElse(null));
    }

    @Test
    public void matchesEveryThrowableForThrowableType() {
        final RuntimeException ex = new RuntimeException(new IOException());
        assertSame(ex, findInCauseChain(ex, Throwable.class).orElse(null));
    }

    @Test(timeout = 5000)
    public void terminatesOnCyclicCauseChain() {
        final RuntimeException a = new RuntimeException("a");
        final IllegalStateException b = new IllegalStateException("b", a);
        a.initCause(b); // a -> b -> a

        assertFalse(findInCauseChain(a, IOException.class).isPresent());
    }

    @Test(timeout = 5000)
    public void findsMatchInCyclicCauseChain() {
        final RuntimeException a = new RuntimeException("a");
        final IOException c = new IOException("c");
        final IllegalStateException b = new IllegalStateException("b", c);
        c.initCause(a);
        a.initCause(b); // a -> b -> c -> a

        final Optional<IOException> found = findInCauseChain(a, IOException.class);
        assertSame(c, found.orElse(null));
    }
}
