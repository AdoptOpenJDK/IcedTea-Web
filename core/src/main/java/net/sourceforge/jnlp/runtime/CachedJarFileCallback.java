/* CachedJarFileCallback.java
   Copyright (C) 2011 Red Hat, Inc.
   Copyright (c) 1997, 2006, Oracle and/or its affiliates. All rights reserved.

This file is part of IcedTea.

IcedTea is free software; you can redistribute it and/or modify it under the
terms of the GNU General Public License as published by the Free Software
Foundation, version 2.

IcedTea is distributed in the hope that it will be useful, but WITHOUT ANY
WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
PARTICULAR PURPOSE. See the GNU General Public License for more details.

You should have received a copy of the GNU General Public License along with
IcedTea; see the file COPYING. If not, write to the
Free Software Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA
02110-1301 USA.

Linking this library statically or dynamically with other modules is making a
combined work based on this library. Thus, the terms and conditions of the GNU
General Public License cover the whole combination.

As a special exception, the copyright holders of this library give you
permission to link this library with independent modules to produce an
executable, regardless of the license terms of these independent modules, and
to copy and distribute the resulting executable under terms of your choice,
provided that you also meet, for each linked independent module, the terms and
conditions of the license of that module. An independent module is a module
which is not derived from or based on this library. If you modify this library,
you may extend this exception to your version of the library, but you are not
obligated to do so. If you do not wish to do so, delete this exception
statement from your version.
*/

package net.sourceforge.jnlp.runtime;

import net.adoptopenjdk.icedteaweb.logging.Logger;
import net.adoptopenjdk.icedteaweb.logging.LoggerFactory;
import sun.net.www.protocol.jar.URLJarFileCallBack;

import java.io.IOException;
import java.net.URL;

/**
 * Legacy JDK hook (Java &lt; 23): invoked by {@code URLJarFile} to resolve jar URLs to cached files.
 * Delegates to {@link CachedJarFileManager} so mapping logic is shared with the Java 23+ classloader path.
 */
public final class CachedJarFileCallback implements URLJarFileCallBack {

    private final static Logger LOG = LoggerFactory.getLogger(CachedJarFileCallback.class);

    private static final CachedJarFileCallback INSTANCE = new CachedJarFileCallback();

    public static synchronized CachedJarFileCallback getInstance() {
        return INSTANCE;
    }

    private CachedJarFileCallback() {
    }

    public void addMapping(URL remoteUrl, URL localUrl) {
        LOG.debug("CachedJarFileCallback.addMapping : {} -> {}", remoteUrl, localUrl);
        CachedJarFileManager.getInstance().addMapping(remoteUrl, localUrl);
    }

    @Override
    public java.util.jar.JarFile retrieve(URL url) throws IOException {
        LOG.debug("CachedJarFileCallback.retrieve : {}", url);
        return CachedJarFileManager.getInstance().retrieve(url);
    }
}
