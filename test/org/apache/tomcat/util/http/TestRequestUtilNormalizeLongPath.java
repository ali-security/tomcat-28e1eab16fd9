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
package org.apache.tomcat.util.http;

import org.junit.Assert;
import org.junit.Test;

/*
 * Normalization of a path with a long run of '/' or with many '.' or '..' segments must complete in time that is
 * linear in the length of the path. Previously each "//", "/./" and "/../" was removed with a separate copy of the
 * path which was O(n^2).
 */
public class TestRequestUtilNormalizeLongPath {

    private static final int COUNT = 500000;


    @Test(timeout = 10000)
    public void testLongRunOfSlashes() {
        StringBuilder path = new StringBuilder("/a");
        for (int i = 0; i < COUNT; i++) {
            path.append('/');
        }
        path.append('b');
        Assert.assertEquals("/a/b", RequestUtil.normalize(path.toString()));
    }


    @Test(timeout = 10000)
    public void testManyDotSegments() {
        StringBuilder path = new StringBuilder("/a");
        for (int i = 0; i < COUNT; i++) {
            path.append("/.");
        }
        path.append("/b");
        Assert.assertEquals("/a/b", RequestUtil.normalize(path.toString()));
    }


    @Test(timeout = 10000)
    public void testManyDotDotSegments() {
        StringBuilder path = new StringBuilder();
        for (int i = 0; i < COUNT; i++) {
            path.append("/x");
        }
        for (int i = 0; i < COUNT; i++) {
            path.append("/..");
        }
        path.append("/b");
        Assert.assertEquals("/b", RequestUtil.normalize(path.toString()));
    }


    @Test(timeout = 10000)
    public void testManyDotDotSegmentsOutsideContext() {
        StringBuilder path = new StringBuilder();
        for (int i = 0; i < COUNT; i++) {
            path.append("/x");
        }
        for (int i = 0; i <= COUNT; i++) {
            path.append("/..");
        }
        Assert.assertNull(RequestUtil.normalize(path.toString()));
    }
}
