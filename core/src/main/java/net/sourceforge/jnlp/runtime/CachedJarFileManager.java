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
import net.sourceforge.jnlp.util.JarFile;
import net.sourceforge.jnlp.util.UrlKey;
import net.sourceforge.jnlp.util.UrlUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.security.AccessController;
import java.security.PrivilegedActionException;
import java.security.PrivilegedExceptionAction;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.Attributes;

/**
 * JVM-independent jar mapping and retrieval used by classloader logic and
 * optionally by legacy URLJarFile callback wiring on older JDKs.
 */
public final class CachedJarFileManager {

    private static final Logger LOG = LoggerFactory.getLogger(CachedJarFileManager.class);
    private static final CachedJarFileManager INSTANCE = new CachedJarFileManager();

    private final Map<UrlKey, URL> mapping = new ConcurrentHashMap<>();

    public static CachedJarFileManager getInstance() {
        return INSTANCE;
    }

    private CachedJarFileManager() {
    }

    public void addMapping(URL remoteUrl, URL localUrl) {
        LOG.debug("CachedJarFileManager.addMapping : {} -> {}", remoteUrl, localUrl);
        mapping.put(new UrlKey(remoteUrl), localUrl);
    }

    public java.util.jar.JarFile retrieve(URL url) throws IOException {
        URL localUrl = mapping.get(new UrlKey(url));
        if (localUrl == null && url.getRef() != null) {
            final String normalized = url.toString().substring(0, url.toString().lastIndexOf(url.getRef()) - 1);
            localUrl = mapping.get(new UrlKey(new URL(normalized)));
        }

        if (localUrl == null) {
            LOG.info("CachedJarFileManager.retrieve : no mapping for {}, falling back to download", url);
            return cacheJarFile(url);
        }

        if (UrlUtils.isLocalFile(localUrl)) {
            final java.util.jar.JarFile jar = new JarFile(UrlUtils.decodeUrlQuietly(localUrl).getPath()).getNative();
            neutralizeManifestClassPath(jar);
            LOG.info("CachedJarFileManager.retrieve : return {}", localUrl);
            return jar;
        }

        return null;
    }

    private void neutralizeManifestClassPath(java.util.jar.JarFile jarFile) {
        try {
            if (jarFile.getManifest() != null && jarFile.getManifest().getMainAttributes() != null) {
                jarFile.getManifest().getMainAttributes().putValue(Attributes.Name.CLASS_PATH.toString(), "");
                LOG.debug("Class-Path attribute cleared for Cached Jar {}", jarFile.getName());
            }
        } catch (IOException | RuntimeException ignored) {
            // best effort only
        }
    }

    private java.util.jar.JarFile cacheJarFile(final URL url) throws IOException {
        final int bufSize = 2048;
        try (CloseableConnection conn = ConnectionFactory.openConnection(url)) {
            final InputStream in = conn.getInputStream();
            return AccessController.doPrivileged(new PrivilegedExceptionAction<java.util.jar.JarFile>() {
                @Override
                public java.util.jar.JarFile run() throws IOException {
                    File tmpFile = null;
                    OutputStream out = null;
                    try {
                        tmpFile = File.createTempFile("jar_cache", null);
                        tmpFile.deleteOnExit();
                        out = new FileOutputStream(tmpFile);
                        final byte[] buf = new byte[bufSize];
                        int read;
                        while ((read = in.read(buf)) != -1) {
                            out.write(buf, 0, read);
                        }
                        out.close();
                        out = null;
                        final java.util.jar.JarFile jar = new java.util.jar.JarFile(tmpFile);
                        neutralizeManifestClassPath(jar);
                        return jar;
                    } catch (IOException ioe) {
                        if (tmpFile != null) {
                            tmpFile.delete();
                        }
                        throw ioe;
                    } finally {
                        in.close();
                        if (out != null) {
                            out.close();
                        }
                    }
                }
            });
        } catch (PrivilegedActionException pae) {
            throw (IOException) pae.getException();
        }
    }
}
