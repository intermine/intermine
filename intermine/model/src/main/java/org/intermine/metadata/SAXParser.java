package org.intermine.metadata;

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
import java.io.StringReader;

import javax.xml.XMLConstants;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;

import org.xml.sax.EntityResolver;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXNotRecognizedException;
import org.xml.sax.SAXNotSupportedException;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;

/**
 * The SAX parser that InterMine uses for its own XML: the model, items XML, path queries,
 * templates, saved lists, tags and user profiles, some of which arrive in web requests.
 *
 * <p>Every parser made here is hardened against XML external entity (XXE) attacks and entity
 * expansion attacks:</p>
 * <ul>
 * <li>a document that contains a DOCTYPE declaration is rejected with a {@link SAXException}
 * (feature {@value #DISALLOW_DOCTYPE_DECL}). No InterMine XML format uses a DOCTYPE, and
 * without one a document cannot declare entities or point at an external DTD, so this one
 * setting closes every XXE variant (external general entities, parameter entities, external DTD
 * subsets) and the "billion laughs" entity expansion attack;</li>
 * <li>as a second line of defence, and for parsers that do not know that feature name, external
 * general entities, external parameter entities and the loading of an external DTD are switched
 * off, XInclude is off, {@link XMLConstants#FEATURE_SECURE_PROCESSING} is on (it limits entity
 * expansion and other resource use), the JAXP 1.5 properties
 * {@link XMLConstants#ACCESS_EXTERNAL_DTD} and {@link XMLConstants#ACCESS_EXTERNAL_SCHEMA} are
 * set to the empty string (no protocol allowed) where the parser supports them, and the entity
 * resolver answers every request for an external entity with an empty document, so nothing is
 * ever read from a file or fetched over the network.</li>
 * </ul>
 *
 * <p>If the parser on the class path refuses one of the required features a
 * {@link ParserConfigurationException} is thrown: there is never a silent fallback to an
 * unhardened parser.</p>
 *
 * <p>Third-party data files that do carry a DOCTYPE (NCBI E-utilities responses, the InterPro
 * XML) are read with {@link #parseAllowingDoctype(InputSource, DefaultHandler)}, which accepts the
 * declaration but still never loads the external DTD or any external entity.</p>
 *
 * @author Mark Woodbridge
 */
public final class SAXParser
{
    /** Xerces feature: reject any document that has a DOCTYPE declaration. */
    public static final String DISALLOW_DOCTYPE_DECL =
        "http://apache.org/xml/features/disallow-doctype-decl";
    /** SAX feature: whether external general entities are read. */
    public static final String EXTERNAL_GENERAL_ENTITIES =
        "http://xml.org/sax/features/external-general-entities";
    /** SAX feature: whether external parameter entities (and the external DTD) are read. */
    public static final String EXTERNAL_PARAMETER_ENTITIES =
        "http://xml.org/sax/features/external-parameter-entities";
    /** Xerces feature: whether a non-validating parser loads the external DTD. */
    public static final String LOAD_EXTERNAL_DTD =
        "http://apache.org/xml/features/nonvalidating/load-external-dtd";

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
        parse(is, handler, true);
    }

    /**
     * Parse an XML document with a hardened parser. A document with a DOCTYPE declaration is
     * rejected.
     *
     * <p>The <code>validate</code> argument is kept for compatibility and is ignored: DTD
     * validation needs a DOCTYPE, which is no longer accepted, and validation never had any
     * effect on a document without one (the handlers ignore validity errors).</p>
     *
     * @param is the inputsource to parse
     * @param handler the SAX event handler to use
     * @param validate ignored, see above
     * @throws SAXException if an error occurs during parsing, including a document that has a
     * DOCTYPE declaration
     * @throws IOException if an error occurs reading from the InputSource
     * @throws ParserConfigurationException if the parser cannot be hardened
     */
    public static void parse(InputSource is, DefaultHandler handler, boolean validate)
        throws SAXException, IOException, ParserConfigurationException {
        parse(is, handler, newSAXParser(false));
    }

    /**
     * Parse a trusted third-party data file that may start with a DOCTYPE declaration (for
     * example an NCBI E-utilities response). The declaration is accepted but the external DTD
     * and external entities are never loaded, and entity expansion is limited by secure
     * processing. Do not use this for XML that arrives in a web request.
     *
     * @param is the inputsource to parse
     * @param handler the SAX event handler to use
     * @throws SAXException if an error occurs during parsing
     * @throws IOException if an error occurs reading from the InputSource
     * @throws ParserConfigurationException if the parser cannot be hardened
     */
    public static void parseAllowingDoctype(InputSource is, DefaultHandler handler)
        throws SAXException, IOException, ParserConfigurationException {
        parse(is, handler, newSAXParser(true));
    }

    /**
     * Make a hardened, non-validating, non-namespace-aware SAX parser factory (see the class
     * comment for what is set and why).
     *
     * @param allowDoctype if false a document with a DOCTYPE declaration is rejected; if true it
     * is accepted, but nothing external is ever loaded
     * @return the factory
     * @throws ParserConfigurationException if a required hardening feature cannot be set
     */
    public static SAXParserFactory newSAXParserFactory(boolean allowDoctype)
        throws ParserConfigurationException {
        SAXParserFactory factory = SAXParserFactory.newInstance();
        try {
            factory.setValidating(false);
            factory.setXIncludeAware(false);
            // limits entity expansion and, on the JDK parser, blocks external access
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            // the main defence: no DOCTYPE, so no entity declarations and no external DTD
            factory.setFeature(DISALLOW_DOCTYPE_DECL, !allowDoctype);
            // defence in depth, and the only defence when a DOCTYPE is allowed
            factory.setFeature(EXTERNAL_GENERAL_ENTITIES, false);
            factory.setFeature(EXTERNAL_PARAMETER_ENTITIES, false);
            factory.setFeature(LOAD_EXTERNAL_DTD, false);
        } catch (SAXException | UnsupportedOperationException e) {
            ParserConfigurationException e2 = new ParserConfigurationException("The XML parser "
                    + factory.getClass().getName() + " does not support a feature needed to "
                    + "protect against XML external entity attacks: " + e.getMessage());
            e2.initCause(e);
            throw e2;
        }
        return factory;
    }

    /**
     * Make a hardened SAX parser (see the class comment for what is set and why). A caller that
     * parses with it directly should set {@link #refusingEntityResolver()} on its reader, or use
     * the <code>parse</code> methods of this class, which do so.
     *
     * @param allowDoctype if false a document with a DOCTYPE declaration is rejected; if true it
     * is accepted, but nothing external is ever loaded
     * @return the parser
     * @throws ParserConfigurationException if a required hardening feature cannot be set
     * @throws SAXException if the parser cannot be created
     */
    public static javax.xml.parsers.SAXParser newSAXParser(boolean allowDoctype)
        throws ParserConfigurationException, SAXException {
        javax.xml.parsers.SAXParser parser = newSAXParserFactory(allowDoctype).newSAXParser();
        // JAXP 1.5 (JDK 7u40 and later): no protocol may be used for external DTDs or schemas.
        // An older parser (an old xercesImpl on the class path) does not know these properties;
        // the features set on the factory already cover it, so that is not an error.
        setPropertyIfSupported(parser, XMLConstants.ACCESS_EXTERNAL_DTD, "");
        setPropertyIfSupported(parser, XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        return parser;
    }

    /**
     * An entity resolver that answers every request for an external entity or DTD with an empty
     * document, so nothing is read from a file or fetched over the network even if a parser
     * ignores the features set on it.
     *
     * @return the resolver
     */
    public static EntityResolver refusingEntityResolver() {
        return new EntityResolver() {
            @Override
            public InputSource resolveEntity(String publicId, String systemId) {
                return new InputSource(new StringReader(""));
            }
        };
    }

    private static void setPropertyIfSupported(javax.xml.parsers.SAXParser parser, String name,
            String value) throws SAXNotSupportedException {
        try {
            parser.setProperty(name, value);
        } catch (SAXNotRecognizedException e) {
            // see newSAXParser: the factory features are the defence for such a parser
        }
    }

    private static void parse(InputSource is, DefaultHandler handler,
            javax.xml.parsers.SAXParser parser) throws SAXException, IOException {
        // the same as javax.xml.parsers.SAXParser.parse(InputSource, DefaultHandler), except
        // that the handler is not used as the entity resolver
        XMLReader reader = parser.getXMLReader();
        reader.setContentHandler(handler);
        reader.setErrorHandler(handler);
        reader.setDTDHandler(handler);
        reader.setEntityResolver(refusingEntityResolver());
        reader.parse(is);
    }
}
