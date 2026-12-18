package net.sourceforge.jnlp.runtime.classloader;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

import static net.sourceforge.jnlp.runtime.TestJars.copy;
import static net.sourceforge.jnlp.runtime.TestJars.createJar;
import static net.sourceforge.jnlp.runtime.TestJars.sign;
import static net.sourceforge.jnlp.runtime.classloader.JNLPClassLoader.allClassesSigned;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * On Java 24+ nested jars are only added to the classpath without sandbox if all their classes are signed,
 * as unsigned classes would have been sandboxed by the SecurityManager on older Java versions.
 */
public class JNLPClassLoaderAllClassesSignedTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void unsignedJarWithClassIsNotSigned() throws Exception {
        assertFalse(allClassesSigned(createJar(new File(tmp.getRoot(), "unsigned.jar"), "a/A.class", "a/resource.txt")));
    }

    @Test
    public void jarWithoutClassesHasNoUnsignedClasses() throws Exception {
        assertTrue(allClassesSigned(createJar(new File(tmp.getRoot(), "resources.jar"), "a/resource.txt")));
        assertTrue(allClassesSigned(createJar(new File(tmp.getRoot(), "empty.jar"))));
    }

    @Test
    public void unreadableJarIsTreatedAsUnsigned() throws Exception {
        final File notAJar = tmp.newFile("broken.jar");
        Files.write(notAJar.toPath(), "no jar".getBytes(StandardCharsets.UTF_8));
        assertFalse(allClassesSigned(notAJar));
    }

    @Test
    public void signedJarIsSigned() throws Exception {
        final File jar = createJar(new File(tmp.getRoot(), "signed.jar"), "a/A.class", "a/B.class", "a/resource.txt");
        sign(jar, new File(tmp.getRoot(), "test.jks"));
        assertTrue(allClassesSigned(jar));
    }

    @Test
    public void classAddedAfterSigningIsNotSigned() throws Exception {
        final File signed = createJar(new File(tmp.getRoot(), "signed.jar"), "a/A.class");
        sign(signed, new File(tmp.getRoot(), "test.jks"));
        final File partiallySigned = tmp.newFile("partially-signed.jar");
        try (JarFile in = new JarFile(signed);
             JarOutputStream out = new JarOutputStream(new FileOutputStream(partiallySigned))) {
            for (JarEntry entry : Collections.list(in.entries())) {
                out.putNextEntry(new JarEntry(entry.getName()));
                copy(in.getInputStream(entry), out);
                out.closeEntry();
            }
            out.putNextEntry(new JarEntry("a/Unsigned.class"));
            out.write(new byte[]{1, 2, 3});
            out.closeEntry();
        }
        assertFalse(allClassesSigned(partiallySigned));
    }
}
