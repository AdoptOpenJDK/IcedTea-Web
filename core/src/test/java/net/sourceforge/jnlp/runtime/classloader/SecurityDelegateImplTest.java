package net.sourceforge.jnlp.runtime.classloader;

import net.adoptopenjdk.icedteaweb.jnlp.element.security.SecurityDesc;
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

    @Test
    public void signedApplicationRequestingAllPermissionsDoesNotRequireSandbox() {
        assertFalse(SecurityDelegateImpl.requiresSandbox(SecurityDesc.ALL_PERMISSIONS, true));
    }

    @Test
    public void unsignedOrPartiallySignedCodeRequiresSandbox() {
        // unsigned code is sandboxed by JNLPClassLoader.getPermissions even if the JNLP file requests all-permissions
        assertTrue(SecurityDelegateImpl.requiresSandbox(SecurityDesc.ALL_PERMISSIONS, false));
        assertTrue(SecurityDelegateImpl.requiresSandbox(SecurityDesc.SANDBOX_PERMISSIONS, false));
    }

    @Test
    public void applicationNotRequestingAllPermissionsRequiresSandbox() {
        assertTrue(SecurityDelegateImpl.requiresSandbox(SecurityDesc.SANDBOX_PERMISSIONS, true));
        assertTrue(SecurityDelegateImpl.requiresSandbox(SecurityDesc.J2EE_PERMISSIONS, true));
        assertTrue(SecurityDelegateImpl.requiresSandbox((Object) null, true));
        assertTrue(SecurityDelegateImpl.requiresSandbox((SecurityDesc) null, true));
    }
}
