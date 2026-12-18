/* CachedJarFileManager.java
   Copyright (C) 2011 Red Hat, Inc.

This file is part of IcedTea.

IcedTea is free software; you can redistribute it and/or modify it under the
terms of the GNU General Public License as published by the Free Software
Foundation, version 2.
*/

package net.sourceforge.jnlp.runtime;

import net.adoptopenjdk.icedteaweb.http.CloseableConnection;
import net.adoptopenjdk.icedteaweb.http.ConnectionFactory;
import net.adoptopenjdk.icedteaweb.logging.Logger;
import net.adoptopenjdk.icedteaweb.logging.LoggerFactory;
import net.sourceforge.jnlp.util.UrlKey;
import net.sourceforge.jnlp.util.UrlUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.MalformedURLException;
import java.net.URISyntaxException;
import java.net.URL;
import java.security.AccessController;
import java.security.PrivilegedActionException;
import java.security.PrivilegedExceptionAction;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

/**
 * Provides the jar files of the class loaders from the cache.
 * <p>
 * The class loaders load jars by their remote location (e.g. {@code http://host/app.jar}). The JDK opens such
 * jars via {@code jar:} URLs, which {@link CachedJarURLStreamHandler} resolves through this class: the remote
 * location is mapped to the cached file (see {@link #addMapping(URL, URL)}) and the jar is opened from there.
 * Jars without a cached copy are downloaded on demand.
 * <p>
 * The {@code Class-Path} attribute of the manifests is removed, as JNLP does not support it: otherwise the JDK
 * would load the jars listed there, bypassing the cache, the signature checks and the security checks of IcedTea-Web.
 */
public final class CachedJarFileManager {

    private static final Logger LOG = LoggerFactory.getLogger(CachedJarFileManager.class);
    private static final CachedJarFileManager INSTANCE = new CachedJarFileManager();

    /**
     * Keeps the manifests whose Class-Path attribute was removed strongly reachable as long as their jar file is.
     * A {@link JarFile} only keeps its parsed manifest in a soft reference, so without this the garbage collector
     * could drop the edited manifest and the JDK would parse it again - including the Class-Path attribute.
     */
    private static final Map<JarFile, Manifest> STRIPPED_MANIFESTS = Collections.synchronizedMap(new WeakHashMap<>());

    /** remote location of a jar -> location of the cached copy */
    private final Map<UrlKey, URL> mapping = new ConcurrentHashMap<>();

    /** remote location of a jar without cached copy -> temporary file it was downloaded to */
    private final Map<UrlKey, File> downloadedJars = new HashMap<>();

    /** absolute path of a local jar file -> the jar file opened from it, shared like the JDK's own jar cache */
    private final Map<String, JarFile> openJarFiles = new HashMap<>();

    public static CachedJarFileManager getInstance() {
        return INSTANCE;
    }

    private CachedJarFileManager() {
    }

    /**
     * @param remoteUrl the location the class loader uses for the jar
     * @param localUrl  the location of the cached copy of the jar
     */
    public void addMapping(final URL remoteUrl, final URL localUrl) {
        LOG.debug("CachedJarFileManager.addMapping : {} -> {}", remoteUrl, localUrl);
        mapping.put(new UrlKey(remoteUrl), localUrl);
    }

    /**
     * Returns the jar file for the given location. The jar file is shared with other callers asking for the same
     * jar and must not be closed by the caller unless it owns all usages (as the JDK does for its own jar cache).
     *
     * @param jarUrl the (remote) location of the jar, may have a fragment such as {@code #runtime}
     * @return the opened jar file, without Class-Path attribute in its manifest
     * @throws IOException if the jar cannot be obtained or opened
     */
    public JarFile retrieve(final URL jarUrl) throws IOException {
        final File localFile = getLocalFile(jarUrl);
        final String key = localFile.getAbsolutePath();
        synchronized (openJarFiles) {
            final JarFile cached = openJarFiles.get(key);
            if (cached != null && isOpen(cached)) {
                return cached;
            }
            final JarFile opened = open(localFile);
            openJarFiles.put(key, opened);
            return opened;
        }
    }

    /**
     * Same as {@link #retrieve(URL)} but returns a new jar file instance which the caller must close.
     *
     * @param jarUrl the (remote) location of the jar, may have a fragment such as {@code #runtime}
     * @return the opened jar file, without Class-Path attribute in its manifest
     * @throws IOException if the jar cannot be obtained or opened
     */
    public JarFile retrieveUncached(final URL jarUrl) throws IOException {
        return open(getLocalFile(jarUrl));
    }

    private File getLocalFile(final URL jarUrl) throws IOException {
        final URL url = withoutFragment(jarUrl);
        final URL localUrl = mapping.get(new UrlKey(url));
        if (localUrl != null && UrlUtils.isLocalFile(localUrl)) {
            return toFile(localUrl);
        }
        if (UrlUtils.isLocalFile(url)) {
            return toFile(url);
        }
        synchronized (downloadedJars) {
            final File downloaded = downloadedJars.get(new UrlKey(url));
            if (downloaded != null && downloaded.isFile()) {
                return downloaded;
            }
            LOG.info("No cached copy of {}, downloading it to a temporary file", url);
            final File file = download(url);
            downloadedJars.put(new UrlKey(url), file);
            return file;
        }
    }

    /**
     * The JDK appends {@code #runtime} to the location of multi-release jars (Java 9+); the mapping is without it.
     */
    private static URL withoutFragment(final URL url) throws MalformedURLException {
        if (url.getRef() == null) {
            return url;
        }
        final String externalForm = url.toExternalForm();
        return new URL(externalForm.substring(0, externalForm.indexOf('#')));
    }

    private static File toFile(final URL fileUrl) {
        try {
            return new File(fileUrl.toURI());
        } catch (URISyntaxException | IllegalArgumentException e) {
            return new File(UrlUtils.decodeUrlQuietly(fileUrl).getPath());
        }
    }

    private static boolean isOpen(final JarFile jarFile) {
        try {
            jarFile.size(); // throws if the jar file was closed
            return true;
        } catch (IllegalStateException e) {
            return false;
        }
    }

    /**
     * Opens the jar file - with signature verification and, on Java 9+, for the running Java version
     * (multi-release jars) - and removes the Class-Path attribute from its manifest.
     */
    static JarFile open(final File file) throws IOException {
        try {
            return AccessController.doPrivileged((PrivilegedExceptionAction<JarFile>) () -> {
                final JarFile jarFile = new net.sourceforge.jnlp.util.JarFile(file).getNative();
                removeClassPath(jarFile);
                return jarFile;
            });
        } catch (PrivilegedActionException e) {
            throw (IOException) e.getException();
        }
    }

    private static void removeClassPath(final JarFile jarFile) throws IOException {
        final Manifest manifest = jarFile.getManifest();
        if (manifest != null && manifest.getMainAttributes().remove(Attributes.Name.CLASS_PATH) != null) {
            STRIPPED_MANIFESTS.put(jarFile, manifest);
            LOG.debug("Ignoring Class-Path attribute of {}", jarFile.getName());
        }
    }

    private static File download(final URL url) throws IOException {
        try (CloseableConnection conn = ConnectionFactory.openConnection(url)) {
            final InputStream in = conn.getInputStream();
            return AccessController.doPrivileged((PrivilegedExceptionAction<File>) () -> {
                final File tmpFile = File.createTempFile("jar_cache", null);
                tmpFile.deleteOnExit();
                try (InputStream input = in; OutputStream out = new FileOutputStream(tmpFile)) {
                    final byte[] buf = new byte[8192];
                    int read;
                    while ((read = input.read(buf)) != -1) {
                        out.write(buf, 0, read);
                    }
                } catch (IOException e) {
                    if (!tmpFile.delete()) {
                        LOG.debug("Could not delete {}", tmpFile);
                    }
                    throw e;
                }
                return tmpFile;
            });
        } catch (PrivilegedActionException e) {
            throw (IOException) e.getException();
        }
    }
}
