/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.apache.log4j.nt;

import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.security.Permission;
import java.util.ArrayList;
import java.util.List;

import junit.framework.TestCase;

import org.apache.log4j.AppenderSkeleton;


/**
 * Tests which native library NTEventLogAppender asks the JVM to link while
 * it is initialized.
 *
 * <p>System.loadLibrary searches the current directory and the PATH, so a
 * planted NTEventLogAppender DLL can be loaded in place of the genuine one
 * (DLL preloading). When the log4j.nteventlog.dll.path system property names
 * an existing absolute file, that exact file must be linked before any
 * search path lookup takes place.
 *
 * <p>Each test initializes NTEventLogAppender in its own class loader under a
 * SecurityManager that records and vetoes every NTEventLogAppender link
 * request, so no native library is ever loaded and the tests run on any
 * platform.
 */
public class NTEventLogAppenderDllPathTest extends TestCase {

  private static final String APPENDER_CLASS = "org.apache.log4j.nt.NTEventLogAppender";

  private String originalDllPath;

  public void setUp() {
    originalDllPath = System.getProperty(NTEventLogAppender.DLL_PATH_PROPERTY);
    System.getProperties().remove(NTEventLogAppender.DLL_PATH_PROPERTY);
  }

  public void tearDown() {
    if (originalDllPath != null) {
      System.setProperty(NTEventLogAppender.DLL_PATH_PROPERTY, originalDllPath);
    } else {
      System.getProperties().remove(NTEventLogAppender.DLL_PATH_PROPERTY);
    }
  }

  /**
   * A configured absolute path to an existing DLL must be linked first,
   * so a DLL planted on the search path is never consulted ahead of it.
   */
  public void testConfiguredAbsolutePathLinkedBeforeSearchPath() throws Exception {
    File dll = File.createTempFile("NTEventLogAppender", ".dll");
    dll.deleteOnExit();
    try {
      System.setProperty(NTEventLogAppender.DLL_PATH_PROPERTY, dll.getAbsolutePath());
      List links = initializeAppender();
      assertFalse("no library link was requested", links.isEmpty());
      assertEquals(dll.getAbsolutePath(), links.get(0));
    } finally {
      dll.delete();
    }
  }

  /**
   * Without the property the appender keeps resolving the DLL through the
   * library search path.
   */
  public void testSearchPathUsedWhenNotConfigured() throws Exception {
    List links = initializeAppender();
    assertFalse("no library link was requested", links.isEmpty());
    assertEquals(searchPathLibraryName(), links.get(0));
  }

  /**
   * A relative path would be resolved against the current directory, which is
   * exactly where a planted DLL lives; it must never be linked.
   */
  public void testRelativePathNeverLinked() throws Exception {
    String relativePath = "relative/path/NTEventLogAppender.dll";
    System.setProperty(NTEventLogAppender.DLL_PATH_PROPERTY, relativePath);
    List links = initializeAppender();
    assertFalse(links.contains(relativePath));
    assertFalse("no library link was requested", links.isEmpty());
    assertEquals(searchPathLibraryName(), links.get(0));
  }

  /**
   * An absolute path to a missing file is ignored and the appender falls
   * back to the library search path.
   */
  public void testMissingAbsolutePathNeverLinked() throws Exception {
    String missingPath = new File(System.getProperty("java.io.tmpdir"), "no_such_NTEventLogAppender.dll")
        .getAbsolutePath();
    System.setProperty(NTEventLogAppender.DLL_PATH_PROPERTY, missingPath);
    List links = initializeAppender();
    assertFalse(links.contains(missingPath));
    assertFalse("no library link was requested", links.isEmpty());
    assertEquals(searchPathLibraryName(), links.get(0));
  }

  private static String searchPathLibraryName() {
    return "NTEventLogAppender." + System.getProperty("os.arch");
  }

  /**
   * Runs the NTEventLogAppender static initializer in a fresh class loader
   * and returns the library names and paths it asked to link, in order.
   */
  private static List initializeAppender() throws ClassNotFoundException {
    URL log4jClasses = AppenderSkeleton.class.getProtectionDomain().getCodeSource().getLocation();
    ClassLoader loader = new URLClassLoader(new URL[] { log4jClasses }, null);
    LinkRecorder recorder = new LinkRecorder();
    System.setSecurityManager(recorder);
    try {
      Class.forName(APPENDER_CLASS, true, loader);
    } catch (ExceptionInInitializerError expected) {
      // every link request is vetoed, so initialization cannot complete
    } finally {
      System.setSecurityManager(null);
    }
    return recorder.getLinks();
  }

  /**
   * Permits everything except NTEventLogAppender link requests, which are
   * recorded and vetoed.
   */
  private static final class LinkRecorder extends SecurityManager {
    private final List links = new ArrayList();

    public void checkPermission(final Permission perm) {
    }

    public void checkPermission(final Permission perm, final Object context) {
    }

    public void checkLink(final String lib) {
      if (lib != null && lib.indexOf("NTEventLogAppender") >= 0) {
        synchronized (links) {
          links.add(lib);
        }
        throw new SecurityException("link vetoed by test: " + lib);
      }
    }

    List getLinks() {
      synchronized (links) {
        return new ArrayList(links);
      }
    }
  }
}
