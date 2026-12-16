package net.sourceforge.jnlp.runtime.classloader;

import org.junit.Test;

import static net.sourceforge.jnlp.runtime.classloader.JNLPClassLoader.isCertUnderestimated;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * deployment.security.itw.ignorecertissues must only take effect if security was disabled,
 * on Java 24+ (no SecurityManager) only if the user explicitly disabled it (-nosecurity / deployment.nosecurity).
 */
public class JNLPClassLoaderCertUnderestimatedTest {

    // parameter order: ignoreCertIssues, smSupported, securityEnabled, securityDisabledByUser

    @Test
    public void java24PlusIgnoreCertIssuesAloneIsNotEnough() {
        // security is always disabled on Java 24+, but the user did not choose that
        assertFalse(isCertUnderestimated(true, false, false, false));
    }

    @Test
    public void java24PlusIgnoreCertIssuesWithExplicitNoSecurity() {
        assertTrue(isCertUnderestimated(true, false, false, true));
    }

    @Test
    public void java24PlusWithoutIgnoreCertIssues() {
        assertFalse(isCertUnderestimated(false, false, false, false));
        assertFalse(isCertUnderestimated(false, false, false, true));
    }

    @Test
    public void belowJava24SecurityEnabled() {
        assertFalse(isCertUnderestimated(true, true, true, false));
        assertFalse(isCertUnderestimated(false, true, true, false));
    }

    @Test
    public void belowJava24SecurityDisabled() {
        assertTrue(isCertUnderestimated(true, true, false, true));
        assertFalse(isCertUnderestimated(false, true, false, true));
    }

    @Test
    public void belowJava24SecurityDisabledProgrammaticallyKeepsOldBehaviour() {
        // JNLPRuntime.setSecurityEnabled(false) without initialize(): only isSecurityEnabled() counts, as before
        assertTrue(isCertUnderestimated(true, true, false, false));
    }
}
