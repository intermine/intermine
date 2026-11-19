package org.intermine.util;

/*
 * Copyright (C) 2002-2022 FlyMine
 *
 * This code may be freely distributed and modified under the
 * terms of the GNU Lesser General Public Licence.  This should
 * be distributed with the code.  See the LICENSE file for more
 * information or http://www.gnu.org/copyleft/lesser.html.
 *
 */

import java.io.IOException;

import javax.xml.parsers.ParserConfigurationException;

import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * The SAX parser used by the objectstore, the user profile bindings and the data sources. It
 * delegates to {@link org.intermine.metadata.SAXParser}, so that there is one hardened parser
 * configuration: a document with a DOCTYPE declaration is rejected, and nothing external (DTD,
 * entity, schema) is ever loaded. See that class for the details and the reasons.
 *
 * @author Mark Woodbridge
 */
public final class SAXParser
{
    private SAXParser() {
    }

    /**
     * Parse an XML document with a hardened parser. A document with a DOCTYPE declaration is
     * rejected.
     *
     * @param is the inputsource to parse
     * @param handler the SAX event handler to use
     * @throws SAXException if an error occurs during parsing, including a document that has a
     * DOCTYPE declaration
     * @throws IOException if an error occurs reading from the InputSource
     * @throws ParserConfigurationException if the parser cannot be hardened
     */
    public static void parse(InputSource is, DefaultHandler handler)
        throws SAXException, IOException, ParserConfigurationException {
        org.intermine.metadata.SAXParser.parse(is, handler);
    }

    /**
     * Parse an XML document with a hardened parser. A document with a DOCTYPE declaration is
     * rejected. The <code>validate</code> argument is kept for compatibility and is ignored
     * (see {@link org.intermine.metadata.SAXParser#parse(InputSource, DefaultHandler, boolean)});
     * a data source that reads a file with a DOCTYPE uses
     * {@link #parseAllowingDoctype(InputSource, DefaultHandler)}.
     *
     * @param is the inputsource to parse
     * @param handler the SAX event handler to use
     * @param validate ignored
     * @throws SAXException if an error occurs during parsing, including a document that has a
     * DOCTYPE declaration
     * @throws IOException if an error occurs reading from the InputSource
     * @throws ParserConfigurationException if the parser cannot be hardened
     */
    public static void parse(InputSource is, DefaultHandler handler, boolean validate)
        throws SAXException, IOException, ParserConfigurationException {
        org.intermine.metadata.SAXParser.parse(is, handler, validate);
    }

    /**
     * Parse a trusted third-party data file that may start with a DOCTYPE declaration. The
     * declaration is accepted, but the external DTD and external entities are never loaded. Do
     * not use this for XML that arrives in a web request.
     *
     * @param is the inputsource to parse
     * @param handler the SAX event handler to use
     * @throws SAXException if an error occurs during parsing
     * @throws IOException if an error occurs reading from the InputSource
     * @throws ParserConfigurationException if the parser cannot be hardened
     */
    public static void parseAllowingDoctype(InputSource is, DefaultHandler handler)
        throws SAXException, IOException, ParserConfigurationException {
        org.intermine.metadata.SAXParser.parseAllowingDoctype(is, handler);
    }
}
