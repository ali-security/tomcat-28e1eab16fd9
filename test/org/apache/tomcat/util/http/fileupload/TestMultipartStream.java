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
package org.apache.tomcat.util.http.fileupload;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.Assert;
import org.junit.Test;

import org.apache.tomcat.util.http.fileupload.MultipartStream.MalformedStreamException;
import org.apache.tomcat.util.http.fileupload.disk.DiskFileItemFactory;
import org.apache.tomcat.util.http.fileupload.impl.FileUploadIOException;
import org.apache.tomcat.util.http.fileupload.impl.SizeLimitExceededException;

/*
 * Tests for the limit on the size of the headers of a single part of a multipart request.
 */
public class TestMultipartStream {

    private static final String CONTENT_TYPE = "multipart/form-data; boundary=---1234";


    @Test
    public void testPartHeaderSizeMaxLimit() throws IOException, FileUploadException {
        final String request =
            "-----1234\r\n" +
            "Content-Disposition: form-data; name=\"file1\"; filename=\"foo1.tab\"\r\n" +
            "Content-Type: text/whatever\r\n" +
            "Content-Length: 10\r\n" +
            "\r\n" +
            "This is the content of the file\n" +
            "\r\n" +
            "-----1234\r\n" +
            "Content-Disposition: form-data; name=\"file2\"; filename=\"foo2.tab\"\r\n" +
            "Content-Type: text/whatever\r\n" +
            "\r\n" +
            "This is the content of the file\n" +
            "\r\n" +
            "-----1234--\r\n";

        final FileUpload upload = new FileUpload(new DiskFileItemFactory());
        upload.setFileSizeMax(-1);
        upload.setSizeMax(-1);
        upload.setPartHeaderSizeMax(100);

        try {
            upload.parseRequest(new TesterRequestContext(request.getBytes(StandardCharsets.US_ASCII)));
            Assert.fail("Expected exception.");
        } catch (final SizeLimitExceededException e) {
            Assert.assertEquals(100, e.getPermittedSize());
        }
    }


    @Test
    public void testMalformedUploadTruncatedHeadersOnBoundary() throws IOException {
        final StringBuilder request = new StringBuilder(
            "-----1234\r\n" +
            "Content-Disposition: form-data; name=\"file1\"; filename=\"foo1.tab\"\r\n" +
            "Content-Type: text/whatever\r\n" +
            "Content-Length: 10\r\n" +
            "X-Padding: ");
        final int paddingLength = MultipartStream.DEFAULT_BUFSIZE - request.length();
        for (int i = 0; i < paddingLength; i++) {
            request.append('x');
        }

        final FileUpload upload = new FileUpload(new DiskFileItemFactory());
        upload.setFileSizeMax(-1);
        upload.setSizeMax(-1);
        upload.setPartHeaderSizeMax(-1);

        try {
            upload.parseRequest(new TesterRequestContext(request.toString().getBytes(StandardCharsets.US_ASCII)));
            Assert.fail("Expected exception.");
        } catch (final FileUploadException e) {
            // Expected
            Assert.assertTrue(e.getCause() instanceof MalformedStreamException);
        }
    }


    /*
     * Without any configuration the default limit applies. A part with headers that fit within the default is
     * accepted. A part with headers larger than the default is rejected before the headers are buffered.
     */
    @Test
    public void testPartHeaderSizeMaxDefault() throws IOException, FileUploadException {
        final FileUpload upload = new FileUpload(new DiskFileItemFactory());
        Assert.assertEquals(FileUploadBase.DEFAULT_PART_HEADER_SIZE_MAX, upload.getPartHeaderSizeMax());
        Assert.assertEquals(512, FileUploadBase.DEFAULT_PART_HEADER_SIZE_MAX);

        List<FileItem> items = upload.parseRequest(new TesterRequestContext(createRequest(200)));
        Assert.assertEquals(1, items.size());
        Assert.assertEquals("This is the content of the file\n", items.get(0).getString());

        // Exactly at the limit
        items = upload.parseRequest(
                new TesterRequestContext(createRequest(FileUploadBase.DEFAULT_PART_HEADER_SIZE_MAX)));
        Assert.assertEquals(1, items.size());

        try {
            upload.parseRequest(new TesterRequestContext(
                    createRequest(FileUploadBase.DEFAULT_PART_HEADER_SIZE_MAX + 1)));
            Assert.fail("Expected exception.");
        } catch (final SizeLimitExceededException e) {
            Assert.assertEquals(FileUploadBase.DEFAULT_PART_HEADER_SIZE_MAX, e.getPermittedSize());
        }

        // Previously the limit was a fixed 10240 bytes
        try {
            upload.parseRequest(new TesterRequestContext(createRequest(8192)));
            Assert.fail("Expected exception.");
        } catch (final SizeLimitExceededException e) {
            Assert.assertEquals(FileUploadBase.DEFAULT_PART_HEADER_SIZE_MAX, e.getPermittedSize());
        }
    }


    @Test
    public void testPartHeaderSizeMaxConfigured() throws IOException, FileUploadException {
        final FileUpload upload = new FileUpload(new DiskFileItemFactory());
        upload.setPartHeaderSizeMax(2048);

        List<FileItem> items = upload.parseRequest(new TesterRequestContext(createRequest(1024)));
        Assert.assertEquals(1, items.size());
        Assert.assertEquals("This is the content of the file\n", items.get(0).getString());

        try {
            upload.parseRequest(new TesterRequestContext(createRequest(2049)));
            Assert.fail("Expected exception.");
        } catch (final SizeLimitExceededException e) {
            Assert.assertEquals(2048, e.getPermittedSize());
        }
    }


    @Test
    public void testPartHeaderSizeMaxDisabled() throws IOException, FileUploadException {
        final FileUpload upload = new FileUpload(new DiskFileItemFactory());
        upload.setPartHeaderSizeMax(-1);

        List<FileItem> items = upload.parseRequest(new TesterRequestContext(createRequest(16384)));
        Assert.assertEquals(1, items.size());
        Assert.assertEquals("This is the content of the file\n", items.get(0).getString());
    }


    @Test
    public void testReadHeadersLimit() throws IOException {
        final byte[] request = createRequest(200);
        final MultipartStream multipartStream = new MultipartStream(new ByteArrayInputStream(request),
                "---1234".getBytes(StandardCharsets.US_ASCII), null);
        Assert.assertEquals(FileUploadBase.DEFAULT_PART_HEADER_SIZE_MAX, multipartStream.getPartHeaderSizeMax());
        multipartStream.setPartHeaderSizeMax(100);
        Assert.assertTrue(multipartStream.skipPreamble());
        try {
            multipartStream.readHeaders();
            Assert.fail("Expected exception.");
        } catch (final FileUploadIOException e) {
            Assert.assertTrue(e.getCause() instanceof SizeLimitExceededException);
            SizeLimitExceededException slee = (SizeLimitExceededException) e.getCause();
            Assert.assertEquals(100, slee.getPermittedSize());
            Assert.assertEquals(101, slee.getActualSize());
        }
    }


    /*
     * Creates a request with a single part where the headers of the part (including the terminating blank line) are
     * exactly headerSize bytes long (the minimum is 111 bytes).
     */
    private static byte[] createRequest(int headerSize) {
        StringBuilder headers = new StringBuilder(
            "Content-Disposition: form-data; name=\"file1\"; filename=\"foo1.tab\"\r\n" +
            "Content-Type: text/whatever\r\n");
        // Allow for the "X-Padding: " prefix and the CRLF that ends the padding header and the header block
        headers.append("X-Padding: ");
        while (headers.length() + 4 < headerSize) {
            headers.append('x');
        }
        headers.append("\r\n\r\n");
        String request =
            "-----1234\r\n" +
            headers +
            "This is the content of the file\n" +
            "\r\n" +
            "-----1234--\r\n";
        return request.getBytes(StandardCharsets.US_ASCII);
    }


    private static class TesterRequestContext implements UploadContext {

        private final byte[] body;

        TesterRequestContext(byte[] body) {
            this.body = body;
        }

        @Override
        public String getCharacterEncoding() {
            return null;
        }

        @Override
        public String getContentType() {
            return CONTENT_TYPE;
        }

        @Override
        public InputStream getInputStream() throws IOException {
            return new ByteArrayInputStream(body);
        }

        @Override
        public long contentLength() {
            return body.length;
        }
    }
}
