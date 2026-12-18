// Copyright (C) 2026 Karakun AG
//
// This library is free software; you can redistribute it and/or
// modify it under the terms of the GNU Lesser General Public
// License as published by the Free Software Foundation; either
// version 2.1 of the License, or (at your option) any later version.
//
// This library is distributed in the hope that it will be useful,
// but WITHOUT ANY WARRANTY; without even the implied warranty of
// MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
// Lesser General Public License for more details.
//
// You should have received a copy of the GNU Lesser General Public
// License along with this library; if not, write to the Free Software
// Foundation, Inc., 59 Temple Place - Suite 330, Boston, MA  02111-1307, USA.
package net.sourceforge.jnlp.runtime;

import java.io.FileNotFoundException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.net.URLStreamHandlerFactory;
import java.security.Permission;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Handler for the {@code jar:} URLs of the JNLP class loaders, which serves the jars from the cache.
 * <p>
 * A {@link java.net.URLClassLoader} created with {@link #FACTORY} opens every jar on its class path that is not a
 * local file through this handler, i.e. {@code jar:http://host/app.jar!/} is resolved to the cached copy of
 * {@code http://host/app.jar} by {@link CachedJarFileManager}. The resource URLs the class loader returns
 * ({@code jar:http://host/app.jar!/some/resource}) are opened the same way.
 * <p>
 * This uses only public API and replaces the former {@code sun.net.www.protocol.jar.URLJarFileCallBack}, which was
 * removed from the JDK. Local jars ({@code file:} URLs) are opened by the JDK directly, without this handler.
 */
public final class CachedJarURLStreamHandler extends URLStreamHandler {

    /** Factory to pass to the {@link java.net.URLClassLoader} constructor; only provides the {@code jar} handler. */
    public static final URLStreamHandlerFactory FACTORY = protocol -> "jar".equals(protocol) ? new CachedJarURLStreamHandler() : null;

    @Override
    protected URLConnection openConnection(final URL url) throws IOException {
        return new CachedJarURLConnection(url);
    }

    /**
     * Parses {@code jar:} URLs like the JDK's own jar handler: the part up to {@code !/} is the URL of the jar and is
     * taken as it is, only the entry part after {@code !/} is resolved against the context and normalized.
     * The generic parsing of {@link URLStreamHandler} would also normalize the jar URL, e.g. turn
     * {@code jar:http://host/../app.jar!/x} into a URL without host.
     */
    @Override
    protected void parseURL(final URL url, final String spec, final int start, final int limit) {
        String file = null;
        String ref = null;
        final int refPos = spec.indexOf('#', limit);
        final boolean refOnly = refPos == start;
        if (refPos > -1) {
            ref = spec.substring(refPos + 1);
            if (refOnly) {
                file = url.getFile();
            }
        }
        final boolean absoluteSpec = spec.length() >= 4 && spec.regionMatches(true, 0, "jar:", 0, 4);
        final String path = spec.substring(start, limit);
        if (absoluteSpec) {
            file = parseAbsoluteSpec(path);
        } else if (!refOnly) {
            file = parseContextSpec(url, path);
            final int bangSlash = indexOfBangSlash(file);
            file = file.substring(0, bangSlash) + normalizeEntryPath(file.substring(bangSlash));
        }
        setURL(url, "jar", "", -1, file, ref);
    }

    private static String parseAbsoluteSpec(final String spec) {
        final int bangSlash = indexOfBangSlash(spec);
        if (bangSlash == -1) {
            throw new IllegalArgumentException("no !/ in spec: " + spec);
        }
        try {
            new URL(spec.substring(0, bangSlash - 1));
        } catch (MalformedURLException e) {
            throw new IllegalArgumentException("invalid url: " + spec + " (" + e.getMessage() + ")", e);
        }
        return spec;
    }

    private static String parseContextSpec(final URL context, final String spec) {
        String contextFile = context.getFile();
        if (spec.startsWith("/")) {
            // absolute entry name: replace the entry part of the context
            final int bangSlash = indexOfBangSlash(contextFile);
            if (bangSlash == -1) {
                throw new IllegalArgumentException("malformed context url: " + context + ": no !/");
            }
            contextFile = contextFile.substring(0, bangSlash);
        } else {
            // relative entry name: replace the last path component of the context
            final int lastSlash = contextFile.lastIndexOf('/');
            if (lastSlash == -1) {
                throw new IllegalArgumentException("malformed context url: " + context);
            }
            contextFile = contextFile.substring(0, lastSlash + 1);
        }
        return contextFile + spec;
    }

    /**
     * @return the index of the slash of the last {@code !/} in the spec, -1 if there is none
     */
    private static int indexOfBangSlash(final String spec) {
        for (int i = spec.lastIndexOf('!'); i != -1; i = spec.lastIndexOf('!', i - 1)) {
            if (i != spec.length() - 1 && spec.charAt(i + 1) == '/') {
                return i + 1;
            }
        }
        return -1;
    }

    /**
     * Resolves {@code .} and {@code ..} segments of an entry path (starting with a slash) as the JDK does.
     */
    static String normalizeEntryPath(final String entryPath) {
        String path = entryPath;
        int i;
        while ((i = path.indexOf("/../")) >= 0) {
            final int previous = path.lastIndexOf('/', i - 1);
            path = previous >= 0 ? path.substring(0, previous) + path.substring(i + 3) : path.substring(i + 3);
        }
        while ((i = path.indexOf("/./")) >= 0) {
            path = path.substring(0, i) + path.substring(i + 2);
        }
        while (path.endsWith("/..")) {
            i = path.lastIndexOf("/..");
            final int previous = path.lastIndexOf('/', i - 1);
            path = previous >= 0 ? path.substring(0, previous + 1) : path.substring(0, i);
        }
        if (path.endsWith("/.")) {
            path = path.substring(0, path.length() - 1);
        }
        return path;
    }

    /**
     * Connection to a jar (no entry name) or an entry of a jar, served from the cache.
     */
    static final class CachedJarURLConnection extends JarURLConnection {

        private JarFile jarFile;
        private JarEntry jarEntry;
        /** true if the jar file was opened for this connection only and has to be closed with its stream */
        private boolean ownsJarFile;

        CachedJarURLConnection(final URL url) throws MalformedURLException {
            super(url);
        }

        @Override
        public void connect() throws IOException {
            if (connected) {
                return;
            }
            if (getUseCaches()) {
                jarFile = CachedJarFileManager.getInstance().retrieve(getJarFileURL());
            } else {
                jarFile = CachedJarFileManager.getInstance().retrieveUncached(getJarFileURL());
                ownsJarFile = true;
            }
            final String entryName = getEntryName();
            if (entryName != null) {
                jarEntry = jarFile.getJarEntry(entryName);
                if (jarEntry == null) {
                    if (ownsJarFile) {
                        jarFile.close();
                    }
                    throw new FileNotFoundException("JAR entry " + entryName + " not found in " + getJarFileURL());
                }
            }
            connected = true;
        }

        @Override
        public JarFile getJarFile() throws IOException {
            connect();
            return jarFile;
        }

        @Override
        public JarEntry getJarEntry() throws IOException {
            connect();
            return jarEntry;
        }

        @Override
        public InputStream getInputStream() throws IOException {
            connect();
            if (jarEntry == null) {
                throw new IOException("no entry name specified: " + getURL());
            }
            final InputStream in = jarFile.getInputStream(jarEntry);
            if (!ownsJarFile) {
                return in;
            }
            return new FilterInputStream(in) {
                @Override
                public void close() throws IOException {
                    try {
                        super.close();
                    } finally {
                        jarFile.close();
                    }
                }
            };
        }

        @Override
        public long getContentLengthLong() {
            try {
                connect();
            } catch (IOException e) {
                return -1;
            }
            return jarEntry != null ? jarEntry.getSize() : -1;
        }

        @Override
        public int getContentLength() {
            final long length = getContentLengthLong();
            return length > Integer.MAX_VALUE ? -1 : (int) length;
        }

        @Override
        public String getContentType() {
            final String entryName = getEntryName();
            if (entryName == null) {
                return "x-java/jar";
            }
            final String type = guessContentTypeFromName(entryName);
            return type != null ? type : "content/unknown";
        }

        @Override
        public String getHeaderField(final String name) {
            if ("content-type".equalsIgnoreCase(name)) {
                return getContentType();
            }
            if ("content-length".equalsIgnoreCase(name)) {
                final long length = getContentLengthLong();
                return length >= 0 ? String.valueOf(length) : null;
            }
            return null;
        }

        /**
         * Same as the JDK's jar connection: the permission needed to open the jar file itself.
         */
        @Override
        public Permission getPermission() throws IOException {
            return getJarFileURL().openConnection().getPermission();
        }
    }
}
