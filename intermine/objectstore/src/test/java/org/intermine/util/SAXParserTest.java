package org.intermine.util;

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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * org.intermine.util.SAXParser (used by the user profile, tag and list bindings, the items XML
 * reader and the data sources) must not resolve external entities or load external DTDs. Only
 * a temporary marker file and a listener on 127.0.0.1 opened by the test are used.
 */
public class SAXParserTest
{
    private static final String MARKER = "IM-CT0-LOCAL-MARKER";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private ServerSocket server;
    private final AtomicInteger connections = new AtomicInteger();
    private String markerUri;

    @Before
    public void setUp() throws IOException {
        File marker = tmp.newFile("marker.txt");
        Files.write(marker.toPath(), MARKER.getBytes(StandardCharsets.UTF_8));
        markerUri = marker.toURI().toString();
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
    public void externalFileEntityIsNotResolved() throws Exception {
        String xml = "<!DOCTYPE r [<!ENTITY m SYSTEM \"" + markerUri + "\">]><r>&m;</r>";
        for (boolean validate : new boolean[] {true, false}) {
            StringBuilder text = new StringBuilder();
            Exception e = parse(xml, new DefaultHandler() {
                @Override
                public void characters(char[] ch, int start, int length) {
                    text.append(ch, start, length);
                }
            }, validate);
            assertFalse("the marker file was read (validate=" + validate + ")",
                    text.toString().contains(MARKER));
            assertRejected(e);
        }
    }

    @Test
    public void externalDtdAndParameterEntitiesAreNotFetched() throws Exception {
        String[] docs = {
            "<!DOCTYPE r SYSTEM \"" + url("x.dtd") + "\"><r/>",
            "<!DOCTYPE r [<!ENTITY % p SYSTEM \"" + url("p.dtd") + "\"> %p;]><r/>",
            "<!DOCTYPE r [<!ENTITY e SYSTEM \"" + url("e") + "\">]><r>&e;</r>",
        };
        for (boolean validate : new boolean[] {true, false}) {
            for (String xml : docs) {
                Exception e = parse(xml, new DefaultHandler(), validate);
                assertEquals("the parser connected to the listener (validate=" + validate
                        + ") for " + xml, 0, connections.get());
                assertRejected(e);
            }
        }
    }

    /** Parse, returning the exception thrown (null if the document was accepted). */
    private static Exception parse(String xml, DefaultHandler handler, boolean validate)
        throws Exception {
        try {
            SAXParser.parse(new InputSource(new StringReader(xml)), handler, validate);
        } catch (SAXException | IOException e) {
            return e;
        }
        return null;
    }

    private static void assertRejected(Exception e) {
        if (e == null) {
            fail("a document with a DOCTYPE declaration was accepted");
        }
        assertTrue("expected a SAXException, got " + e, e instanceof SAXException);
    }
}
