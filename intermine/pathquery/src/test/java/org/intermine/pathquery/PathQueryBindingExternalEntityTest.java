package org.intermine.pathquery;

/*
 * Copyright (C) 2002-2026 FlyMine
 *
 * This code may be freely distributed and modified under the
 * terms of the GNU Lesser General Public Licence.  This should
 * be distributed with the code.  See the LICENSE file for more
 * information or http://www.gnu.org/copyleft/lesser.html.
 *
 */

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.io.StringReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import org.intermine.template.xml.TemplateQueryBinding;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.xml.sax.SAXException;

/**
 * Path query and template XML arrives in web requests (for example /loadQuery.do?method=xml
 * and /service/queries), so the bindings must reject a DOCTYPE and never contact a URL named in
 * one. The only URL used is a listener on 127.0.0.1 that the test opens.
 */
public class PathQueryBindingExternalEntityTest
{
    private static final String QUERY = "<query model=\"testmodel\" view=\"Employee.name\"/>";

    private ServerSocket server;
    private final AtomicInteger connections = new AtomicInteger();

    @Before
    public void setUp() throws IOException {
        server = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket s = server.accept()) {
                    connections.incrementAndGet();
                    s.getOutputStream().write(
                        "HTTP/1.0 200 OK\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.UTF_8));
                } catch (IOException e) {
                    // closed
                }
            }
        });
        t.setDaemon(true);
        t.start();
    }

    @After
    public void tearDown() throws IOException {
        server.close();
    }

    private String url(String name) {
        return "http://127.0.0.1:" + server.getLocalPort() + "/" + name;
    }

    @Test
    public void plainQueryStillParses() {
        PathQuery pq = PathQueryBinding.unmarshalPathQuery(new StringReader(QUERY),
                PathQuery.USERPROFILE_VERSION);
        assertNotNull(pq);
        assertEquals("Employee.name", pq.getView().get(0));
    }

    @Test
    public void pathQueryWithExternalDtdIsRejected() {
        RuntimeException e = unmarshal("<!DOCTYPE query SYSTEM \"" + url("q.dtd") + "\">" + QUERY);
        assertEquals("the parser fetched the external DTD", 0, connections.get());
        assertRejectedForDoctype(e);
    }

    @Test
    public void pathQueryWithExternalParameterEntityIsRejected() {
        RuntimeException e = unmarshal("<!DOCTYPE query [<!ENTITY % p SYSTEM \"" + url("p.dtd")
                + "\"> %p;]>" + QUERY);
        assertEquals("the parser fetched the parameter entity", 0, connections.get());
        assertRejectedForDoctype(e);
    }

    @Test
    public void pathQueryWithExternalGeneralEntityIsRejected() {
        RuntimeException e = unmarshal("<!DOCTYPE query [<!ENTITY e SYSTEM \"" + url("e") + "\">]>"
                + "<query model=\"testmodel\" view=\"Employee.name\"><x>&e;</x></query>");
        assertEquals("the parser fetched the external entity", 0, connections.get());
        assertRejectedForDoctype(e);
    }

    @Test
    public void templateWithExternalDtdIsRejected() {
        String xml = "<!DOCTYPE template SYSTEM \"" + url("t.dtd") + "\">"
            + "<template name=\"t\" title=\"t\">" + QUERY + "</template>";
        RuntimeException e = null;
        try {
            TemplateQueryBinding.unmarshalTemplates(new StringReader(xml),
                    PathQuery.USERPROFILE_VERSION);
        } catch (RuntimeException re) {
            e = re;
        }
        assertEquals("the parser fetched the external DTD", 0, connections.get());
        assertRejectedForDoctype(e);
    }

    /** Unmarshal, returning the exception thrown (null if the query was accepted). */
    private static RuntimeException unmarshal(String xml) {
        try {
            PathQueryBinding.unmarshalPathQuery(new StringReader(xml),
                    PathQuery.USERPROFILE_VERSION);
        } catch (RuntimeException e) {
            return e;
        }
        return null;
    }

    private static void assertRejectedForDoctype(RuntimeException e) {
        if (e == null) {
            fail("a document with a DOCTYPE declaration was accepted");
        }
        assertTrue("expected a SAXException cause, got " + e.getCause(),
                e.getCause() instanceof SAXException);
        assertTrue("the rejection should name the DOCTYPE: " + e.getMessage(),
                e.getMessage().contains("DOCTYPE"));
    }
}
