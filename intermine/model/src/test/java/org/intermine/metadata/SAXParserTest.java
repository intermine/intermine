package org.intermine.metadata;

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
import java.io.InputStream;
import java.io.OutputStream;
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
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * The InterMine SAX parser must not resolve external entities, load external DTDs or expand
 * entities without limit (XML external entity injection, CWE-611, and entity expansion). Each
 * test uses a marker file in a temporary folder and a listener on 127.0.0.1 that this test opens
 * itself, so nothing outside the test is ever read or contacted.
 */
public class SAXParserTest
{
    private static final String MARKER = "IM-CT0-LOCAL-MARKER";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Listener listener;
    private String markerUri;

    @Before
    public void setUp() throws IOException {
        listener = new Listener();
        File marker = tmp.newFile("marker.txt");
        Files.write(marker.toPath(), MARKER.getBytes(StandardCharsets.UTF_8));
        markerUri = marker.toURI().toString();
    }

    @After
    public void tearDown() throws IOException {
        listener.close();
    }

    @Test
    public void externalFileEntityIsNotResolved() throws Exception {
        String xml = "<!DOCTYPE r [<!ENTITY m SYSTEM \"" + markerUri + "\">]><r>&m;</r>";
        for (boolean validate : new boolean[] {true, false}) {
            Recorder handler = new Recorder();
            Exception e = parse(xml, handler, validate);
            assertFalse("the marker file was read into the document (validate=" + validate + ")",
                    handler.text.toString().contains(MARKER));
            assertRejectedForDoctype(e);
        }
    }

    @Test
    public void externalHttpEntityIsNotFetched() throws Exception {
        String xml = "<!DOCTYPE r [<!ENTITY m SYSTEM \"" + listener.url("e") + "\">]><r>&m;</r>";
        for (boolean validate : new boolean[] {true, false}) {
            Exception e = parse(xml, new Recorder(), validate);
            assertEquals("the parser connected to the listener (validate=" + validate + ")",
                    0, listener.connections());
            assertRejectedForDoctype(e);
        }
    }

    @Test
    public void externalDtdIsNotFetched() throws Exception {
        String xml = "<!DOCTYPE r SYSTEM \"" + listener.url("x.dtd") + "\"><r/>";
        for (boolean validate : new boolean[] {true, false}) {
            Exception e = parse(xml, new Recorder(), validate);
            assertEquals("the parser fetched the external DTD (validate=" + validate + ")",
                    0, listener.connections());
            assertRejectedForDoctype(e);
        }
    }

    @Test
    public void externalParameterEntityIsNotFetched() throws Exception {
        String xml = "<!DOCTYPE r [<!ENTITY % p SYSTEM \"" + listener.url("p.dtd") + "\"> %p;]>"
            + "<r/>";
        for (boolean validate : new boolean[] {true, false}) {
            Exception e = parse(xml, new Recorder(), validate);
            assertEquals("the parser fetched the parameter entity (validate=" + validate + ")",
                    0, listener.connections());
            assertRejectedForDoctype(e);
        }
    }

    @Test
    public void entityExpansionIsRejectedBeforeAnyExpansion() throws Exception {
        Recorder handler = new Recorder();
        Exception e = parse(laughs(), handler, true);
        assertEquals("entities were expanded", 0, handler.text.length());
        assertRejectedForDoctype(e);
    }

    @Test
    public void ordinaryDocumentsStillParse() throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!-- a comment -->\n"
            + "<model name=\"x\"><class name=\"A\" is-interface=\"true\">&lt;text&amp;</class>"
            + "</model>";
        for (boolean validate : new boolean[] {true, false}) {
            Recorder handler = new Recorder();
            SAXParser.parse(new InputSource(new StringReader(xml)), handler, validate);
            assertEquals(2, handler.elements);
            assertEquals("<text&", handler.text.toString());
        }
        Recorder handler = new Recorder();
        SAXParser.parse(new InputSource(new StringReader(xml)), handler);
        assertEquals(2, handler.elements);
    }

    @Test
    public void allowingDoctypeStillLoadsNothingExternal() throws Exception {
        String[] docs = {
            "<!DOCTYPE r SYSTEM \"" + listener.url("x.dtd") + "\"><r>a</r>",
            "<!DOCTYPE r [<!ENTITY m SYSTEM \"" + markerUri + "\">]><r>a&m;</r>",
            "<!DOCTYPE r [<!ENTITY e SYSTEM \"" + listener.url("e") + "\">]><r>a&e;</r>",
            "<!DOCTYPE r [<!ENTITY % p SYSTEM \"" + listener.url("p.dtd") + "\"> %p;]><r>a</r>",
        };
        for (String xml : docs) {
            Recorder handler = new Recorder();
            SAXParser.parseAllowingDoctype(new InputSource(new StringReader(xml)), handler);
            assertEquals("a", handler.text.toString());
        }
        assertEquals("the parser connected to the listener", 0, listener.connections());
    }

    @Test
    public void allowingDoctypeReadsAnEntrezStyleDocument() throws Exception {
        String xml = "<?xml version=\"1.0\"?>\n<!DOCTYPE eSummaryResult PUBLIC "
            + "\"-//NLM//DTD eSummaryResult//EN\" \"" + listener.url("esummary.dtd") + "\">\n"
            + "<eSummaryResult><DocSum><Id>7227</Id><Item>caf&#233; &amp; co</Item></DocSum>"
            + "</eSummaryResult>";
        Recorder handler = new Recorder();
        SAXParser.parseAllowingDoctype(new InputSource(new StringReader(xml)), handler);
        assertEquals(4, handler.elements);
        assertEquals("7227café & co", handler.text.toString());
        assertEquals("the parser fetched the DTD", 0, listener.connections());
    }

    @Test
    public void allowingDoctypeStopsEntityExpansion() throws Exception {
        try {
            SAXParser.parseAllowingDoctype(new InputSource(new StringReader(laughs())),
                    new Recorder());
            fail("a billion laughs document was expanded");
        } catch (SAXException e) {
            // the secure processing limit on entity expansion
        }
    }

    @Test
    public void factoryForOtherCallersIsHardened() throws Exception {
        String xml = "<!DOCTYPE r SYSTEM \"" + listener.url("x.dtd") + "\"><r/>";
        try {
            SAXParser.newSAXParser(false).parse(new InputSource(new StringReader(xml)),
                    new Recorder());
            fail("a document with a DOCTYPE declaration was accepted");
        } catch (SAXException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("DOCTYPE"));
        }
        SAXParser.newSAXParser(true).parse(new InputSource(new StringReader(xml)), new Recorder());
        assertEquals("the parser fetched the DTD", 0, listener.connections());
    }

    /** A billion laughs document (it would expand to 10^9 copies of "lol"). */
    static String laughs() {
        StringBuilder sb = new StringBuilder("<!DOCTYPE r [<!ENTITY l0 \"lol\">");
        for (int i = 1; i < 10; i++) {
            sb.append("<!ENTITY l").append(i).append(" \"");
            for (int j = 0; j < 10; j++) {
                sb.append("&l").append(i - 1).append(';');
            }
            sb.append("\">");
        }
        return sb.append("]><r>&l9;</r>").toString();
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

    private static void assertRejectedForDoctype(Exception e) {
        if (e == null) {
            fail("a document with a DOCTYPE declaration was accepted");
        }
        assertTrue("expected a SAXException, got " + e, e instanceof SAXException);
        assertTrue("the rejection should name the DOCTYPE: " + e.getMessage(),
                e.getMessage().contains("DOCTYPE"));
    }

    /** Records element count and character data. */
    static class Recorder extends DefaultHandler
    {
        int elements = 0;
        StringBuilder text = new StringBuilder();

        @Override
        public void startElement(String uri, String localName, String qName, Attributes attrs) {
            elements++;
        }

        @Override
        public void characters(char[] ch, int start, int length) {
            text.append(ch, start, length);
        }
    }

    /**
     * A listener on 127.0.0.1 that counts connections and answers each with a small HTTP
     * response, so that a parser that fetches from it gets a document.
     */
    static class Listener implements Runnable
    {
        private final ServerSocket server;
        private final AtomicInteger count = new AtomicInteger();
        private final Thread thread;

        Listener() throws IOException {
            server = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
            thread = new Thread(this, "xxe-test-listener");
            thread.setDaemon(true);
            thread.start();
        }

        String url(String name) {
            return "http://127.0.0.1:" + server.getLocalPort() + "/" + name;
        }

        int connections() {
            return count.get();
        }

        @Override
        public void run() {
            while (!server.isClosed()) {
                try (Socket s = server.accept()) {
                    count.incrementAndGet();
                    s.setSoTimeout(2000);
                    InputStream in = s.getInputStream();
                    byte[] buf = new byte[4096];
                    in.read(buf);
                    OutputStream out = s.getOutputStream();
                    byte[] body = ("<!-- " + MARKER + " -->").getBytes(StandardCharsets.UTF_8);
                    out.write(("HTTP/1.0 200 OK\r\nContent-Type: text/plain\r\nContent-Length: "
                            + body.length + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                    out.write(body);
                    out.flush();
                } catch (IOException e) {
                    // closed, or a client that went away
                }
            }
        }

        void close() throws IOException {
            server.close();
        }
    }
}
