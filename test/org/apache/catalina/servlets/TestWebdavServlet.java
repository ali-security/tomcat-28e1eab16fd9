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
package org.apache.catalina.servlets;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Hashtable;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.servlet.http.HttpServletResponse;

import org.junit.Assert;
import org.junit.Test;

import org.apache.catalina.Context;
import org.apache.catalina.Wrapper;
import org.apache.catalina.startup.SimpleHttpClient;
import org.apache.catalina.startup.Tomcat;
import org.apache.catalina.startup.TomcatBaseTest;
import org.apache.tomcat.util.buf.ByteChunk;
import org.apache.tomcat.websocket.server.WsContextListener;

public class TestWebdavServlet extends TomcatBaseTest {

    /*
     * Test attempting to access special paths (WEB-INF/META-INF) using WebdavServlet
     */
    @Test
    public void testGetSpecials() throws Exception {
        Tomcat tomcat = getTomcatInstance();

        String contextPath = "/examples";

        File appDir = new File(getBuildDirectory(), "webapps" + contextPath);
        // app dir is relative to server home
        org.apache.catalina.Context ctx =
            tomcat.addWebapp(null, "/examples", appDir.getAbsolutePath());

        Tomcat.addServlet(ctx, "webdav", new WebdavServlet());
        ctx.addServletMappingDecoded("/*", "webdav");

        tomcat.start();

        final ByteChunk res = new ByteChunk();

        int rc =getUrl("http://localhost:" + getPort() + contextPath +
                "/WEB-INF/web.xml", res, null);
        Assert.assertEquals(HttpServletResponse.SC_NOT_FOUND, rc);

        rc =getUrl("http://localhost:" + getPort() + contextPath +
                "/WEB-INF/doesntexistanywhere", res, null);
        Assert.assertEquals(HttpServletResponse.SC_NOT_FOUND, rc);

        rc =getUrl("http://localhost:" + getPort() + contextPath +
                "/WEB-INF/", res, null);
        Assert.assertEquals(HttpServletResponse.SC_NOT_FOUND, rc);

        rc =getUrl("http://localhost:" + getPort() + contextPath +
                "/META-INF/MANIFEST.MF", res, null);
        Assert.assertEquals(HttpServletResponse.SC_NOT_FOUND, rc);

        rc =getUrl("http://localhost:" + getPort() + contextPath +
                "/META-INF/doesntexistanywhere", res, null);
        Assert.assertEquals(HttpServletResponse.SC_NOT_FOUND, rc);

    }

    /*
     * Test https://bz.apache.org/bugzilla/show_bug.cgi?id=50026
     * Verify protection of special paths with re-mount of web app resource root.
     */
    @Test
    public void testGetWithSubpathmount() throws Exception {
        Tomcat tomcat = getTomcatInstance();

        String contextPath = "/examples";

        File appDir = new File(getBuildDirectory(), "webapps" + contextPath);
        // app dir is relative to server home
        org.apache.catalina.Context ctx =
            tomcat.addWebapp(null, "/examples", appDir.getAbsolutePath());

        Tomcat.addServlet(ctx, "webdav", new WebdavServlet());
        ctx.addServletMappingDecoded("/webdav/*", "webdav");
        ctx.addApplicationListener(WsContextListener.class.getName());

        tomcat.start();

        final ByteChunk res = new ByteChunk();

        // Make sure WebdavServlet isn't exposing special directories
        // by remounting the webapp under a sub-path

        int rc =getUrl("http://localhost:" + getPort() + contextPath +
                "/webdav/WEB-INF/web.xml", res, null);

        Assert.assertEquals(HttpServletResponse.SC_NOT_FOUND, rc);
        rc =getUrl("http://localhost:" + getPort() + contextPath +
                "/webdav/WEB-INF/doesntexistanywhere", res, null);
        Assert.assertEquals(HttpServletResponse.SC_NOT_FOUND, rc);

        Assert.assertEquals(HttpServletResponse.SC_NOT_FOUND, rc);
        rc =getUrl("http://localhost:" + getPort() + contextPath +
                "/webdav/WEB-INF/", res, null);
        Assert.assertEquals(HttpServletResponse.SC_NOT_FOUND, rc);

        rc =getUrl("http://localhost:" + getPort() + contextPath +
                "/webdav/META-INF/MANIFEST.MF", res, null);
        Assert.assertEquals(HttpServletResponse.SC_NOT_FOUND, rc);

        rc =getUrl("http://localhost:" + getPort() + contextPath +
                "/webdav/META-INF/doesntexistanywhere", res, null);
        Assert.assertEquals(HttpServletResponse.SC_NOT_FOUND, rc);

        // Make sure WebdavServlet is serving resources
        // relative to the map/mount point
        final ByteChunk rootResource = new ByteChunk();
        rc =getUrl("http://localhost:" + getPort() + contextPath +
                "/index.html", rootResource, null);
        Assert.assertEquals(HttpServletResponse.SC_OK, rc);

        final ByteChunk subpathResource = new ByteChunk();
        rc =getUrl("http://localhost:" + getPort() + contextPath +
                "/webdav/index.html", subpathResource, null);
        Assert.assertEquals(HttpServletResponse.SC_OK, rc);

        Assert.assertEquals(rootResource.toString(), subpathResource.toString());

        rc =getUrl("http://localhost:" + getPort() + contextPath +
                "/webdav/static/index.html", res, null);
        Assert.assertEquals(HttpServletResponse.SC_NOT_FOUND, rc);

    }

    private static final String LOCK_BODY =
            "<?xml version=\"1.0\" encoding=\"utf-8\" ?>\n" +
            "<D:lockinfo xmlns:D='DAV:'>\n" +
            "  <D:lockscope><D:exclusive/></D:lockscope>\n" +
            "  <D:locktype><D:write/></D:locktype>\n" +
            "  <D:owner>someone</D:owner>\n" +
            "</D:lockinfo>";

    private static final String PROPFIND_PROP =
            "<?xml version=\"1.0\" encoding=\"utf-8\" ?>\n" +
            "<D:propfind xmlns:D='DAV:'>\n" +
            "  <D:prop><D:getcontentlength/></D:prop>\n" +
            "</D:propfind>";


    /*
     * Only tests LOCK bodies exceeding limit. Other tests cover valid LOCK bodies.
     */
    @Test
    public void testLockBodyLimit() throws Exception {
        doTestLimit("LOCK", LOCK_BODY, true);
    }


    /*
     * Only tests PROPFIND bodies exceeding limit. Other tests cover valid PROPFIND bodies.
     */
    @Test
    public void testPropFindBodyLimit() throws Exception {
        doTestLimit("PROPFIND", PROPFIND_PROP, true);
    }


    /*
     * MKCOL bodies are only read when a content length is provided.
     */
    @Test
    public void testMkColBodyLimit() throws Exception {
        doTestLimit("MKCOL", PROPFIND_PROP, false);
    }


    @Test
    public void testPropFindBodyWithinLimit() throws Exception {
        Client client = startLimitTest(4096);
        client.setRequest(new String[] {
                "PROPFIND / HTTP/1.1" + SimpleHttpClient.CRLF +
                    "Host: localhost:" + getPort() + SimpleHttpClient.CRLF +
                    "Depth: 0" + SimpleHttpClient.CRLF +
                    "Content-Length: " + PROPFIND_PROP.length() + SimpleHttpClient.CRLF +
                    "Connection: Close" + SimpleHttpClient.CRLF +
                    SimpleHttpClient.CRLF +
                    PROPFIND_PROP
                });
        client.connect();
        client.processRequest(true);
        Assert.assertTrue(client.getResponseLine(), client.responseLineStartsWith("HTTP/1.1 207 "));
    }


    private Client startLimitTest(int limit) throws Exception {
        Tomcat tomcat = getTomcatInstance();

        // Create a temp webapp that can be safely written to
        File tempWebapp = new File(getTemporaryDirectory(), "webdav-limit" + UUID.randomUUID());
        Assert.assertTrue(tempWebapp.mkdirs());
        addDeleteOnTearDown(tempWebapp);
        Context ctxt = tomcat.addContext("", tempWebapp.getAbsolutePath());

        Wrapper webdavServlet = Tomcat.addServlet(ctxt, "webdav", new WebdavServlet());
        webdavServlet.addInitParameter("listings", "true");
        webdavServlet.addInitParameter("secret", "foo");
        webdavServlet.addInitParameter("readonly", "false");
        webdavServlet.addInitParameter("maxRequestBodySize", Integer.toString(limit));

        ctxt.addServletMappingDecoded("/*", "webdav");
        tomcat.start();

        Client client = new Client();
        client.setPort(getPort());
        return client;
    }


    private void doTestLimit(String method, String requestBody, boolean testChunked) throws Exception {

        Client client = startLimitTest(10);

        // With content length
        client.setRequest(new String[] {
                method + " /newcol HTTP/1.1" + SimpleHttpClient.CRLF +
                    "Host: localhost:" + getPort() + SimpleHttpClient.CRLF +
                    "Content-Length: " + requestBody.length() + SimpleHttpClient.CRLF +
                    "Connection: Close" + SimpleHttpClient.CRLF +
                    SimpleHttpClient.CRLF +
                    requestBody
                });
        client.connect();
        client.processRequest(true);
        Assert.assertTrue(client.getResponseLine(), client.isResponse413());

        if (!testChunked) {
            return;
        }

        // Without content length
        client.reset();

        client.setRequest(new String[] {
                method + " / HTTP/1.1" + SimpleHttpClient.CRLF +
                    "Host: localhost:" + getPort() + SimpleHttpClient.CRLF +
                    "Transfer-Encoding: chunked" + SimpleHttpClient.CRLF +
                    "Connection: Close" + SimpleHttpClient.CRLF +
                    SimpleHttpClient.CRLF +
                    Integer.toHexString(requestBody.length()) + SimpleHttpClient.CRLF +
                    requestBody + SimpleHttpClient.CRLF +
                    "0" + SimpleHttpClient.CRLF +
                    SimpleHttpClient.CRLF
                });
        client.connect();
        client.processRequest(true);
        Assert.assertTrue(client.getResponseLine(), client.isResponse413());
    }


    /*
     * A COPY (or MOVE) of a collection that contains WEB-INF or META-INF (i.e. the web application root) must not copy
     * the special directories to a location where they are accessible unless access to the special paths has been
     * enabled. The copy of the web application root recurses into each member of the root so this tests that the
     * special directories are skipped when they are reached during that recursion.
     */
    @Test
    public void testCopySkipsSpecialPaths() throws Exception {
        File tempWebapp = doTestCopySpecialPaths(false);

        // The special directories must not have been copied
        Assert.assertFalse(new File(tempWebapp, "copy-web-inf/secret.txt").exists());
        Assert.assertFalse(new File(tempWebapp, "copy-web-inf").exists());
        Assert.assertFalse(new File(tempWebapp, "copy-meta-inf/secret.txt").exists());
        Assert.assertFalse(new File(tempWebapp, "copy-meta-inf").exists());
        // And can't be read via the copies
        ByteChunk res = new ByteChunk();
        int rc = getUrl("http://localhost:" + getPort() + "/copy-web-inf/secret.txt", res, null);
        Assert.assertEquals(HttpServletResponse.SC_NOT_FOUND, rc);
        rc = getUrl("http://localhost:" + getPort() + "/copy-meta-inf/secret.txt", res, null);
        Assert.assertEquals(HttpServletResponse.SC_NOT_FOUND, rc);

        // Other content is still copied
        Assert.assertTrue(new File(tempWebapp, "copy-public/index.txt").exists());
    }


    /*
     * Control for the test above. With access to the special paths enabled, they are copied.
     */
    @Test
    public void testCopySpecialPathsAllowed() throws Exception {
        File tempWebapp = doTestCopySpecialPaths(true);

        Assert.assertTrue(new File(tempWebapp, "copy-web-inf/secret.txt").exists());
        Assert.assertTrue(new File(tempWebapp, "copy-meta-inf/secret.txt").exists());
        Assert.assertTrue(new File(tempWebapp, "copy-public/index.txt").exists());
    }


    private File doTestCopySpecialPaths(boolean allowSpecialPaths) throws Exception {
        Tomcat tomcat = getTomcatInstance();

        // Create a temp webapp that can be safely written to
        File tempWebapp = new File(getTemporaryDirectory(), "webdav-copy" + UUID.randomUUID());
        Assert.assertTrue(new File(tempWebapp, "WEB-INF").mkdirs());
        Assert.assertTrue(new File(tempWebapp, "META-INF").mkdirs());
        Assert.assertTrue(new File(tempWebapp, "public").mkdirs());
        addDeleteOnTearDown(tempWebapp);
        byte[] secret = "secret".getBytes(StandardCharsets.ISO_8859_1);
        Files.write(new File(tempWebapp, "WEB-INF/secret.txt").toPath(), secret);
        Files.write(new File(tempWebapp, "META-INF/secret.txt").toPath(), secret);
        Files.write(new File(tempWebapp, "public/index.txt").toPath(), "public".getBytes(StandardCharsets.ISO_8859_1));

        Context ctxt = tomcat.addContext("", tempWebapp.getAbsolutePath());

        WebdavServlet servlet = new WebdavServlet();
        Wrapper webdavServlet = Tomcat.addServlet(ctxt, "webdav", servlet);
        webdavServlet.addInitParameter("readonly", "false");
        webdavServlet.addInitParameter("allowSpecialPaths", Boolean.toString(allowSpecialPaths));
        webdavServlet.setLoadOnStartup(1);

        ctxt.addServletMappingDecoded("/*", "webdav");
        tomcat.start();

        /*
         * Copying the web application root recurses into each member of the root, including WEB-INF and META-INF.
         * Copying the root to a collection within it also recurses into the copy so call the recursive copy for each
         * member of the root directly.
         */
        Method copyResource =
                WebdavServlet.class.getDeclaredMethod("copyResource", Hashtable.class, String.class, String.class);
        copyResource.setAccessible(true);
        Hashtable<String,Integer> errorList = new Hashtable<>();
        Assert.assertEquals(Boolean.TRUE, copyResource.invoke(servlet, errorList, "/WEB-INF", "/copy-web-inf"));
        Assert.assertEquals(Boolean.TRUE, copyResource.invoke(servlet, errorList, "/META-INF", "/copy-meta-inf"));
        Assert.assertEquals(Boolean.TRUE, copyResource.invoke(servlet, errorList, "/public", "/copy-public"));
        Assert.assertTrue(errorList.toString(), errorList.isEmpty());

        return tempWebapp;
    }


    private static final class Client extends SimpleHttpClient {

        @Override
        public boolean isResponseBodyOK() {
            return true;
        }
    }


    public static int getUrl(String path, ByteChunk out,
            Map<String, List<String>> resHead) throws IOException {
        out.recycle();
        return TomcatBaseTest.getUrl(path, out, resHead);
    }

}
