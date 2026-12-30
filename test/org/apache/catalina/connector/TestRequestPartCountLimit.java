/*
 *  Licensed to the Apache Software Foundation (ASF) under one or more
 *  contributor license agreements.  See the NOTICE file distributed with
 *  this work for additional information regarding copyright ownership.
 *  The ASF licenses this file to You under the Apache License, Version 2.0
 *  (the "License"); you may not use this file except in compliance with
 *  the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */
package org.apache.catalina.connector;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.servlet.MultipartConfigElement;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import org.junit.Assert;
import org.junit.Test;

import org.apache.catalina.Context;
import org.apache.catalina.Wrapper;
import org.apache.catalina.startup.Tomcat;
import org.apache.catalina.startup.TomcatBaseTest;
import org.apache.tomcat.util.buf.ByteChunk;

/*
 * The number of parts in a multipart request is limited by the connector's
 * maxPartCount and the size of each part's headers by maxPartHeaderSize
 * (CVE-2025-48988).
 */
public class TestRequestPartCountLimit extends TomcatBaseTest {

    private static final String BOUNDARY = "----TomcatPartCountBoundary";

    @Test
    public void testDefaults() {
        Connector connector = new Connector();
        Assert.assertEquals(50, connector.getMaxPartCount());
        Assert.assertEquals(512, connector.getMaxPartHeaderSize());
    }


    @Test
    public void testDefaultPartCountAtLimit() throws Exception {
        Assert.assertEquals("OK 50", doRequest(null, null, 50, 0));
    }


    @Test
    public void testDefaultPartCountExceedsLimit() throws Exception {
        Assert.assertEquals("FAILED", doRequest(null, null, 51, 0));
    }


    @Test
    public void testPartCountAtLimit() throws Exception {
        Assert.assertEquals("OK 5", doRequest(Integer.valueOf(5), null, 5, 0));
    }


    @Test
    public void testPartCountExceedsLimit() throws Exception {
        Assert.assertEquals("FAILED", doRequest(Integer.valueOf(5), null, 6, 0));
    }


    @Test
    public void testPartCountUnlimited() throws Exception {
        Assert.assertEquals("OK 200", doRequest(Integer.valueOf(-1), null, 200, 0));
    }


    @Test
    public void testPartCountLowerThanParameterCount() throws Exception {
        // maxParameterCount defaults to 10000; maxPartCount is the lower limit
        Assert.assertEquals("FAILED", doRequest(Integer.valueOf(3), null, 4, 0));
    }


    @Test
    public void testParameterCountLowerThanPartCount() throws Exception {
        Assert.assertEquals("FAILED", doRequest(Integer.valueOf(100), Integer.valueOf(4), 5, 0));
    }


    @Test
    public void testDefaultPartHeaderSizeOk() throws Exception {
        Assert.assertEquals("OK 1", doRequest(null, null, 1, 300));
    }


    @Test
    public void testDefaultPartHeaderSizeExceeded() throws Exception {
        Assert.assertEquals("FAILED", doRequest(null, null, 1, 600));
    }


    @Test
    public void testPartHeaderSizeUnlimited() throws Exception {
        Tomcat tomcat = getTomcatInstance();
        tomcat.getConnector().setMaxPartHeaderSize(-1);
        Assert.assertEquals("OK 1", doRequest(null, null, 1, 2000));
    }


    private String doRequest(Integer maxPartCount, Integer maxParameterCount, int partCount,
            int headerPadding) throws Exception {
        Tomcat tomcat = getTomcatInstance();
        if (maxPartCount != null) {
            tomcat.getConnector().setMaxPartCount(maxPartCount.intValue());
        }
        if (maxParameterCount != null) {
            tomcat.getConnector().setMaxParameterCount(maxParameterCount.intValue());
        }

        Context ctx = tomcat.addContext("", null);
        Wrapper w = Tomcat.addServlet(ctx, "upload", new PartsServlet());
        w.setMultipartConfigElement(new MultipartConfigElement(""));
        ctx.addServletMappingDecoded("/upload", "upload");

        tomcat.start();

        StringBuilder padding = new StringBuilder();
        for (int i = 0; i < headerPadding; i++) {
            padding.append('a');
        }

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < partCount; i++) {
            sb.append("--").append(BOUNDARY).append("\r\n");
            sb.append("Content-Disposition: form-data; name=\"f").append(i);
            sb.append("\"; filename=\"file").append(i).append(".txt\"\r\n");
            sb.append("Content-Type: text/plain\r\n");
            if (headerPadding > 0) {
                sb.append("X-Padding: ").append(padding).append("\r\n");
            }
            sb.append("\r\n");
            sb.append('x');
            sb.append("\r\n");
        }
        sb.append("--").append(BOUNDARY).append("--\r\n");

        Map<String,List<String>> reqHead = new HashMap<>();
        List<String> ct = new ArrayList<>();
        ct.add("multipart/form-data; boundary=" + BOUNDARY);
        reqHead.put("Content-Type", ct);

        ByteChunk bc = new ByteChunk();
        int rc = postUrl(sb.toString().getBytes(StandardCharsets.ISO_8859_1),
                "http://localhost:" + getPort() + "/upload", bc, reqHead, null);

        Assert.assertEquals(HttpServletResponse.SC_OK, rc);
        return bc.toString().trim();
    }


    private static class PartsServlet extends HttpServlet {

        private static final long serialVersionUID = 1L;

        @Override
        protected void doPost(HttpServletRequest req, HttpServletResponse resp)
                throws ServletException, IOException {
            String result;
            try {
                result = "OK " + req.getParts().size();
            } catch (IllegalStateException | IOException e) {
                result = "FAILED";
            }
            resp.setContentType("text/plain");
            resp.getWriter().print(result);
        }
    }
}
