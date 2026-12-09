/* 
   Copyright (C) 2008 Red Hat, Inc.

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

package net.sourceforge.jnlp.util.docprovider.formatters.formatters;

import net.adoptopenjdk.icedteaweb.JavaSystemPropertiesConstants;
import net.sourceforge.jnlp.runtime.JvmRuntimeSupport;
import net.sourceforge.jnlp.util.docprovider.TextsProvider;

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public class PlainTextFormatter extends ReplacingTextFormatter {


    private final Map<String, Integer> LongestKeys = new TreeMap<>();
    private String currentSection = "none";
    private static final String SUFFIX = "txt";

    public static String getLineSeparator() {
        // On Java 24+ the sun.security.action package is no longer exported and
        // AccessController.doPrivileged is a no-op (JEP 486), so the legacy path
        // throws NoClassDefFoundError. Fall back to the public-API equivalent.
        // On Java < 24 keep the exact original behaviour to avoid any regression.
        if (JvmRuntimeSupport.isJava24OrGreater()) {
            return System.lineSeparator();
        }
        return LegacyLineSeparator.get();
    }

    /**
     * Holder for the pre-Java-24 implementation. Kept as a nested class so the
     * JVM does not resolve {@code sun.security.action.GetPropertyAction} on
     * runtimes where that internal class is unavailable - the nested class is
     * loaded lazily on first reference, which only happens from
     * {@link #getLineSeparator()} when running on Java &lt; 24.
     */
    private static final class LegacyLineSeparator {
        static String get() {
            return java.security.AccessController.doPrivileged(
                    new sun.security.action.GetPropertyAction(JavaSystemPropertiesConstants.LINE_SEPARATOR));
        }
    }

    private final String paragraphIndentation;
    private final int maxLineLength;
    public static final String DEFAULT_INDENT = "    ";
    

    public PlainTextFormatter(String paragraphIndentation, int maxLineLength) {
        this.paragraphIndentation = paragraphIndentation;
        this.maxLineLength = maxLineLength;
    }

    public PlainTextFormatter() {
        this.paragraphIndentation = DEFAULT_INDENT;
        this.maxLineLength = Integer.MAX_VALUE;
    }

    @Override
    public String getBoldOpening() {
        return "";
    }

    @Override
    public String getBoldClosing() {
        return "";
    }

    @Override
    public String getTitle(String s) {
        currentSection  = s;
        return localizeTitle(s) + getNewLine();
    }

    @Override
    public String getNewLine() {
        return getLineSeparator();
    }

    @Override
    public String getHeaders(String id, Charset encoding) {
        return "  ***  " + TextsProvider.ITW + " " + getVersion() + "  ***  ";
    }

    @Override
    public String getTail() {
        return "";
    }

    @Override
    public String getSeeAlso(String s) {
        return "  * " + s + getNewLine();
    }

    @Override
    public String getFileSuffix() {
        return "."+SUFFIX;
    }

    @Override
    public String wrapParagraph(String s) {
        return wrapParagraph(s, maxLineLength, paragraphIndentation);

    }

    @SuppressWarnings("unchecked")
    private static String wrapParagraph(String input, int maxWidth, String indent) {
        List<String> l = new ArrayList(Arrays.asList(input.split(getLineSeparator())));
        for (int i = 0; i < l.size(); i++) {
            String s = indent + l.get(i).trim();
            if (s.length() > maxWidth) {
                //no splitting in middle of words
                String split1 = s.substring(0, maxWidth);
                int split2 = split1.lastIndexOf(" ");
                int splitTest = split1.trim().lastIndexOf(" ");
                if (split2 < 1 || splitTest < 1) {
                    //avoid words longer then maxWidth
                    split2 = maxWidth;
                }
                l.set(i, s.substring(0, split2));
                l.add(i + 1, s.substring(split2));
            } else {
                l.set(i, s);
            }

        }
        return listToString(l);
    }

    private static String listToString(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String string : l) {
            sb.append(string).append(getLineSeparator());
        }
        return sb.toString();
    }

    @Override
    public String getBreakAndBold() {
        return getNewLine();
    }


    @Override
    public String getBoldCloseNwlineBoldOpen() {
        return getNewLine();
    }

    @Override
    public String getOption(String key, String value) {
        Integer longestKey = LongestKeys.get(currentSection);
        if (longestKey == null){
            longestKey = 0;
        }
        if (key.length() > longestKey) {
            longestKey = key.length();
            LongestKeys.put(currentSection, longestKey);
        }
        return key + getSpaces(longestKey + 3, key.length()) + process(value) + getNewLine();
    }

    private String getSpaces(int l, int k) {
        if (l - k <= 3) {
            return " - ";
        }
        String s = "";
        while (s.length() < l - k - 2) {
            s += " ";
        }
        return s + "- ";
    }

}
