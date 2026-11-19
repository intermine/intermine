package org.intermine.webservice.server.query.result;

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

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * The query XML that XMLValidator checks comes from web requests: a DOCTYPE must be reported as
 * an error and nothing it names may be fetched. The only URL used is a listener on 127.0.0.1
 * that the test opens.
 */
public class XMLValidatorTest
{
    private static final String QUERY = "<query model=\"genomic\" view=\"Gene.symbol\"/>";

    private ServerSocket server;
    private final AtomicInteger connections = new AtomicInteger();
    private String schemaUrl;

    @Before
    public void setUp() throws IOException {
        // user.dir is the project directory or the root of the intermine build
        File base = new File(System.getProperty("user.dir"));
        File xsd = new File(base, "src/main/webapp/webservice/query.xsd");
        if (!xsd.isFile()) {
            xsd = new File(base, "webapp/src/main/webapp/webservice/query.xsd");
        }
        schemaUrl = xsd.toURI().toString();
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

    @Test
    public void validQueryHasNoErrors() {
        XMLValidator validator = new XMLValidator();
        validator.validate(QUERY, schemaUrl);
        assertEquals(0, validator.getErrorsAndWarnings().size());
    }

    @Test
    public void doctypeIsReportedAndNothingIsFetched() {
        String port = String.valueOf(server.getLocalPort());
        String[] docs = {
            "<!DOCTYPE query SYSTEM \"http://127.0.0.1:" + port + "/v.dtd\">" + QUERY,
            "<!DOCTYPE query [<!ENTITY % p SYSTEM \"http://127.0.0.1:" + port + "/p.dtd\"> %p;]>"
                + QUERY,
        };
        for (String xml : docs) {
            XMLValidator validator = new XMLValidator();
            validator.validate(xml, schemaUrl);
            assertEquals("the validator fetched a URL named in the document", 0,
                    connections.get());
            assertFalse("a DOCTYPE should be an error", validator.getErrors().isEmpty());
            assertTrue(validator.getErrors().get(0), validator.getErrors().get(0).contains("DOCTYPE"));
        }
    }
}
