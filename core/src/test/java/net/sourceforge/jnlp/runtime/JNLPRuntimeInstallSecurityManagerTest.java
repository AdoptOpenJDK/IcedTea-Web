package net.sourceforge.jnlp.runtime;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class JNLPRuntimeInstallSecurityManagerTest {

    @Test
    public void installerIsCalled() {
        final AtomicBoolean called = new AtomicBoolean(false);
        JNLPRuntime.installSecurityManager(() -> called.set(true));
        assertTrue(called.get());
    }

    @Test
    public void unsupportedOperationIsReportedClearlyInsteadOfRunningWithoutSecurityManager() {
        // what System.setSecurityManager does on Java 18 - 23 without -Djava.security.manager=allow
        final UnsupportedOperationException cause = new UnsupportedOperationException("The Security Manager is deprecated");
        try {
            JNLPRuntime.installSecurityManager(() -> {
                throw cause;
            });
            fail("expected IllegalStateException");
        } catch (IllegalStateException e) {
            assertSame(cause, e.getCause());
            assertTrue(e.getMessage(), e.getMessage().contains("-Djava.security.manager=allow"));
        }
    }
}
