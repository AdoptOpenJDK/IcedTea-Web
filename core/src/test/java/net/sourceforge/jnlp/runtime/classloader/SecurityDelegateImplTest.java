package net.sourceforge.jnlp.runtime.classloader;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SecurityDelegateImplTest {

    @Test
    public void runInSandboxIsPermittedWhenSecurityManagerIsSupported() {
        assertTrue(SecurityDelegateImpl.isRunInSandboxPermitted(true, null));
        assertTrue(SecurityDelegateImpl.isRunInSandboxPermitted(true, "false"));
        assertTrue(SecurityDelegateImpl.isRunInSandboxPermitted(true, "true"));
    }

    @Test
    public void runInSandboxWithoutSecurityManagerRequiresNoSandboxProperty() {
        assertFalse(SecurityDelegateImpl.isRunInSandboxPermitted(false, null));
        assertFalse(SecurityDelegateImpl.isRunInSandboxPermitted(false, ""));
        assertFalse(SecurityDelegateImpl.isRunInSandboxPermitted(false, "false"));
        assertTrue(SecurityDelegateImpl.isRunInSandboxPermitted(false, "true"));
        assertTrue(SecurityDelegateImpl.isRunInSandboxPermitted(false, "TRUE"));
    }
}
