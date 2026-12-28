package net.adoptopenjdk.icedteaweb.resources;

import net.sourceforge.jnlp.runtime.JvmRuntimeSupport;
import org.junit.Test;

import static net.adoptopenjdk.icedteaweb.resources.JnlpDownloadProtocolConstants.PACK_200_OR_GZIP;
import static org.junit.Assert.assertEquals;

public class JnlpDownloadProtocolConstantsTest {

    @Test
    public void pack200IsOnlyOfferedIfItCanBeUnpacked() {
        final String specVersion = System.getProperty("java.specification.version");
        final boolean pack200Expected = specVersion.startsWith("1.") || Integer.parseInt(specVersion) < 14;

        assertEquals(pack200Expected, JvmRuntimeSupport.isPack200Supported());
        assertEquals(pack200Expected ? "pack200-gzip, gzip" : "gzip", PACK_200_OR_GZIP);
    }
}
