package net.adoptopenjdk.icedteaweb.resources.downloader;

import net.sourceforge.jnlp.runtime.JvmRuntimeSupport;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeFalse;

public class PackGzipUnpackerTest {

    @Test
    public void unpackFailsWithClearMessageWithoutPack200() {
        assumeFalse("Pack200 is available before Java 14", JvmRuntimeSupport.isPack200Supported());
        try {
            new PackGzipUnpacker().unpack(new ByteArrayInputStream(new byte[0]));
            fail("must not be unpacked without Pack200");
        } catch (IOException e) {
            assertEquals("Pack200 is not available, it was removed in Java 14", e.getMessage());
        }
    }
}
