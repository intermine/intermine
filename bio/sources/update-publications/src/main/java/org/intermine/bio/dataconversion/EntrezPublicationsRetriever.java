package org.intermine.bio.dataconversion;

/*
 * Copyright (C) 2002-2022 FlyMine
 *
 * This code may be freely distributed and modified under the
 * terms of the GNU Lesser General Public Licence.  This should
 * be distributed with the code.  See the LICENSE file for more
 * information or http://www.gnu.org/copyleft/lesser.html.
 *
 */

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Reader;
import java.io.StringReader;
import java.io.Writer;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Stack;

import org.apache.commons.lang.StringUtils;
import org.apache.log4j.Logger;
import org.apache.tools.ant.BuildException;
import org.intermine.metadata.ConstraintOp;
import org.intermine.metadata.StringUtil;
import org.intermine.model.bio.Publication;
import org.intermine.objectstore.ObjectStore;
import org.intermine.objectstore.ObjectStoreFactory;
import org.intermine.objectstore.query.ConstraintSet;
import org.intermine.objectstore.query.Query;
import org.intermine.objectstore.query.QueryClass;
import org.intermine.objectstore.query.QueryField;
import org.intermine.objectstore.query.SimpleConstraint;
import org.intermine.util.SAXParser;
import org.intermine.xml.full.FullRenderer;
import org.intermine.xml.full.Item;
import org.intermine.xml.full.ItemFactory;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.helpers.DefaultHandler;

import com.sleepycat.je.Database;
import com.sleepycat.je.DatabaseConfig;
import com.sleepycat.je.DatabaseEntry;
import com.sleepycat.je.DatabaseException;
import com.sleepycat.je.Environment;
import com.sleepycat.je.EnvironmentConfig;
import com.sleepycat.je.OperationStatus;
import com.sleepycat.je.Transaction;

import java.io.DataOutputStream;
import javax.net.ssl.HttpsURLConnection;

/**
 * Class to fill in all publication information from pubmed
 * @author Mark Woodbridge
 */
public class EntrezPublicationsRetriever
{
    protected static final Logger LOG = Logger.getLogger(EntrezPublicationsRetriever.class);
    protected static final String ENDL = System.getProperty("line.separator");
    // full record (new)
    // rettype=abstract or just leave it out
    protected static final String EFETCH_URL =
            "https://eutils.ncbi.nlm.nih.gov/entrez/eutils/efetch.fcgi";
    // summary
    protected static final String ESUMMARY_URL = "https://eutils.ncbi.nlm.nih.gov/entrez/"
            + "eutils/esummary.fcgi";
    // number of records to retrieve per request
    protected static final int BATCH_SIZE = 500;
    // number of times to try the same batch from the server
    private static final int MAX_TRIES = 5;
    private String osAlias = null, outputFile = null;
    private Set<Integer> seenPubMeds = new HashSet<Integer>();
    private Map<String, Item> authorMap = new HashMap<String, Item>();
    private ItemFactory itemFactory;
    private boolean loadFullRecord = false;
    private Map<String, Item> meshTerms = new HashMap<String, Item>();
    private static final int POSTGRES_INDEX_SIZE = 2712;

    /**
     * Load summary version of Publication record by default. If this boolean (loadFullRecord)
     * is true, load all data, eg. abstract, MeSH terms etc.
     *
     * @param loadFullRecord if TRUE load full record of publication.
     */
    public void setLoadFullRecord(String loadFullRecord) {
        if ("true".equalsIgnoreCase(loadFullRecord)) {
            this.loadFullRecord = true;
        }
    }

    /**
     * Set the ObjectStore alias.
     * @param osAlias The ObjectStore alias
     */
    public void setOsAlias(String osAlias) {
        this.osAlias = osAlias;
    }

    /**
     * Set the output file name
     * @param outputFile The output file name
     */
    public void setOutputFile(String outputFile) {
        this.outputFile = outputFile;
    }

    /**
     * Synchronize publications with pubmed using pmid
     * @throws Exception if an error occurs
     */
    @SuppressWarnings({ "unchecked", "rawtypes" })
    public void execute() throws Exception {
        // Needed so that STAX can find it's implementation classes
        ClassLoader cl = Thread.currentThread().getContextClassLoader();

        Thread.currentThread().setContextClassLoader(getClass().getClassLoader());

        Database db = null;
        Transaction txn = null;
        try {
            if (osAlias == null) {
                throw new BuildException("osAlias attribute is not set");
            }
            if (outputFile == null) {
                throw new BuildException("outputFile attribute is not set");
            }

            // environment is transactional
            EnvironmentConfig envConfig = new EnvironmentConfig();
            envConfig.setTransactional(true);
            envConfig.setAllowCreate(true);

            File tmpDir = new File(System.getProperty("java.io.tmpdir"));
            Environment env = new Environment(tmpDir, envConfig);

            DatabaseConfig dbConfig = new DatabaseConfig();
            dbConfig.setTransactional(true);
            dbConfig.setAllowCreate(true);
            dbConfig.setSortedDuplicates(true);

            db = env.openDatabase(null , "publications_db", dbConfig);

            txn = env.beginTransaction(null, null);

            LOG.info("Starting EntrezPublicationsRetriever");

            Writer writer = new FileWriter(outputFile); // write to cache file
            ObjectStore os = ObjectStoreFactory.getObjectStore(osAlias);

            Set<Integer> idsToFetch = new HashSet<Integer>();
            itemFactory = new ItemFactory(os.getModel(), "-1_");
            writer.write(FullRenderer.getHeader() + ENDL);

            // Get publications from objectstore by IQL
            for (Iterator<Publication> iter = getPublications(os).iterator(); iter.hasNext();) {
                String pubMedId = iter.next().getPubMedId();
                Integer pubMedIdInteger;
                try {
                    pubMedIdInteger = Integer.valueOf(pubMedId);
                } catch (NumberFormatException e) {
                    // not a pubmed id
                    continue;
                }
                if (seenPubMeds.contains(pubMedIdInteger)) {
                    continue;
                }
                DatabaseEntry key = new DatabaseEntry(pubMedId.getBytes());
                DatabaseEntry data = new DatabaseEntry();
                if (db.get(txn, key, data, null).equals(OperationStatus.SUCCESS)) {
                    try {
                        // Try to find this publication object in berkeleydb and write item xml to
                        // cache file
                        ByteArrayInputStream mapInputStream =
                                new ByteArrayInputStream(data.getData());
                        ObjectInputStream deserializer = new ObjectInputStream(mapInputStream);
                        Map<String, Object> pubMap = (Map) deserializer.readObject();
                        writeItems(writer, mapToItems(itemFactory, pubMap));
                        seenPubMeds.add(pubMedIdInteger);
                    } catch (EOFException e) {
                        // ignore and fetch it again
                        System.err .println("found in cache, but igored due to cache problem: "
                                + pubMedIdInteger);
                    }
                } else {
                    // berkeleydb cached pubs will be written to cache file, the rest will be
                    // fetched from NCBI
                    idsToFetch.add(pubMedIdInteger);
                }
            }

            Iterator<Integer> idIter = idsToFetch.iterator();
            Set<Integer> thisBatch = new HashSet<Integer>();
            while (idIter.hasNext()) {
                Integer pubMedIdInteger = idIter.next();
                thisBatch.add(pubMedIdInteger);
                if (thisBatch.size() == BATCH_SIZE || !idIter.hasNext() && thisBatch.size() > 0) {
                    try {
                        // the server may return less publications than we ask for, so keep a Map
                        Map<String, Map<String, Object>> fromServerMap = null;

                        for (int i = 0; i < MAX_TRIES; i++) {
                            BufferedReader br = new BufferedReader(getReader(thisBatch));
                            StringBuffer buf = new StringBuffer();
                            String line;
                            while ((line = br.readLine()) != null) {
                                buf.append(line + "\n");
                            }
                            fromServerMap = new HashMap<String, Map<String, Object>>();
                            Throwable throwable = null;
                            try {
                                // E-utilities responses start with a DOCTYPE; it is
                                // accepted, but the DTD and external entities are never fetched
                                if (loadFullRecord) {
                                    SAXParser.parseAllowingDoctype(new InputSource(
                                                    new StringReader(buf.toString())),
                                            new FullRecordHandler(fromServerMap));
                                } else {
                                    SAXParser.parseAllowingDoctype(new InputSource(
                                                    new StringReader(buf.toString())),
                                            new SummaryRecordHandler(fromServerMap));
                                }
                            } catch (Throwable e) {
                                LOG.error("Couldn't parse PubMed XML", e);
                                // try again or re-throw the Throwable
                                throwable = e;
                            }
                            if (i == MAX_TRIES) {
                                throw new RuntimeException("failed to parse: " + buf.toString()
                                        + " - tried " + MAX_TRIES + " times",
                                        throwable);
                            } else {
                                if (throwable != null) {
                                    // try again
                                    continue;
                                }
                            }

                            for (String id: fromServerMap.keySet()) {
                                // write fetched pubs to cache file
                                writeItems(writer, mapToItems(itemFactory, fromServerMap.get(id)));
                            }
                            // Added fetched pubs to berkeleydb
                            addToDb(txn, db, fromServerMap);
                            break;
                        }
                        thisBatch.clear();
                    } finally {
                        txn.commit();
                        // start a new transaction incase there is an exception while parsing
                        txn = env.beginTransaction(null, null);
                    }
                }
            }
            writeItems(writer, authorMap.values());
            writeItems(writer, meshTerms.values());
            writer.write(FullRenderer.getFooter() + ENDL);
            writer.flush();
            writer.close();
        } catch (Throwable e) {
            throw new RuntimeException("failed to get all publications", e);
        } finally {
            if (txn != null) {
                txn.commit();
            }
            if (db != null) {
                db.close();
            }
            Thread.currentThread().setContextClassLoader(cl);
        }
    }

    private static void writeItems(Writer writer, Collection<Item> items) throws IOException {
        for (Item item: items) {
            writer.write(FullRenderer.render(item));
        }
    }

    /**
     * Add a Map of pubication information to the Database
     */
    private static void addToDb(Transaction txn, Database db,
                                Map<String, Map<String, Object>> fromServerMap)
            throws IOException, DatabaseException {
        for (Map.Entry<String, Map<String, Object>> entry: fromServerMap.entrySet()) {
            String pubMedId = entry.getKey();
            DatabaseEntry key = new DatabaseEntry(pubMedId.getBytes());
            Map dataMap = entry.getValue();
            ByteArrayOutputStream arrayOutputStream = new ByteArrayOutputStream();
            ObjectOutputStream serializer = new ObjectOutputStream(arrayOutputStream);
            serializer.writeObject(dataMap);
            DatabaseEntry data = new DatabaseEntry(arrayOutputStream.toByteArray());

            db.put(txn, key, data);
        }
    }

    /**
     * Retrieve the publications to be updated
     * @param os The ObjectStore to read from
     * @return a List of publications
     */
    protected List<Publication> getPublications(ObjectStore os) {
        Query q = new Query();
        QueryClass qc = new QueryClass(Publication.class);
        q.addFrom(qc);
        q.addToSelect(qc);

        ConstraintSet cs = new ConstraintSet(ConstraintOp.OR);

        SimpleConstraint scTitle =
                new SimpleConstraint(new QueryField(qc, "title"), ConstraintOp.IS_NULL);
        cs.addConstraint(scTitle);

        SimpleConstraint scYear =
                new SimpleConstraint(new QueryField(qc, "year"), ConstraintOp.IS_NULL);
        cs.addConstraint(scYear);

        SimpleConstraint scFirstAuthor =
                new SimpleConstraint(new QueryField(qc, "firstAuthor"), ConstraintOp.IS_NULL);
        cs.addConstraint(scFirstAuthor);

        q.setConstraint(cs);

        List<Publication> retval = ((List) os.executeSingleton(q));
        return retval;
    }

    /**
     * Obtain the pubmed esummary information for the publications
     * @param ids the pubMedIds of the publications
     * @return a Reader for the information
     * @throws Exception if an error occurs
     */
    protected Reader getReader(Set<Integer> ids) throws Exception {
        /**
         * Fix - Use HTTP POST instead of HTTP GET method for uploading
         * Pubmed Ids
         * Author: Norbert Auer
         * e-mail: norbert.auer@boku.ac.at
         */

        String urlString = ESUMMARY_URL;
        if (loadFullRecord) {
            urlString = EFETCH_URL;
        }
        URL obj = new URL(urlString);
        HttpsURLConnection con = (HttpsURLConnection) obj.openConnection();

        // add request header to POST
        con.setRequestMethod("POST");

        // con.setRequestProperty("User-Agent", USER_AGENT);
        con.setRequestProperty("Accept-Language", "en-US,en;q=0.5");

        String urlParameters = "tool=intermine&db=pubmed&rettype=abstract&retmode=xml&id="
                + StringUtil.join(ids, ",");

        // Send post request
        con.setDoOutput(true);
        DataOutputStream wr = new DataOutputStream(con.getOutputStream());
        wr.writeBytes(urlParameters);
        wr.flush();
        wr.close();

        int responseCode = con.getResponseCode();

        return new BufferedReader(new InputStreamReader(con.getInputStream()));
    }

    private Set<Item> mapToItems(ItemFactory factory, Map map) {
        Set<Item> retSet = new HashSet<Item>();
        Item publication = factory.makeItemForClass("Publication");
        retSet.add(publication);
        publication.setAttribute("pubMedId", (String) map.get("id"));

        final String title = (String) map.get("title");
        if (!StringUtils.isEmpty(title)) {
            publication.setAttribute("title", title);
        }
        final String journal = (String) map.get("journal");
        if (!StringUtils.isEmpty(journal)) {
            publication.setAttribute("journal", journal);
        }
        final String volume = (String) map.get("volume");
        if (!StringUtils.isEmpty(volume)) {
            publication.setAttribute("volume", volume);
        }
        final String issue = (String) map.get("issue");
        if (!StringUtils.isEmpty(issue)) {
            publication.setAttribute("issue", issue);
        }
        final String pages = (String) map.get("pages");
        if (!StringUtils.isEmpty(pages)) {
            publication.setAttribute("pages", pages);
        }
        if (map.get("year") != null) {
            publication.setAttribute("year", (String) map.get("year"));
        }
        final String abstractText = (String) map.get("abstractText");
        if (!StringUtils.isEmpty(abstractText)) {
            // see https://github.com/intermine/intermine/issues/2009
            if (abstractText.length() > POSTGRES_INDEX_SIZE) {
                String ellipses = "...";
                String choppedAbtract = abstractText.substring(
                        0, POSTGRES_INDEX_SIZE - ellipses.length());
                publication.setAttribute("abstractText", choppedAbtract + ellipses);
            } else {
                publication.setAttribute("abstractText", abstractText);
            }
        }
        final String month = (String) map.get("month");
        if (!StringUtils.isEmpty(month)) {
            publication.setAttribute("month", month);
        }
        final String doi = (String) map.get("doi");
        if (!StringUtils.isEmpty(doi)) {
            publication.setAttribute("doi", doi);
        }
        final List<String> termsToStore = (List<String>) map.get("meshTerms");
        if (termsToStore != null && !termsToStore.isEmpty()) {
            processMeshTerms(publication, termsToStore);
        }
        List<String> authors = (List<String>) map.get("authors");
        if (authors != null) {
            for (String authorString : authors) {
                Item author = authorMap.get(authorString);
                if (author == null) {
                    author = factory.makeItemForClass("Author");
                    author.setAttribute("name", authorString);
                    authorMap.put(authorString, author);
                }
                publication.addToCollection("authors", author);
                if (!publication.hasAttribute("firstAuthor")) {
                    publication.setAttribute("firstAuthor", authorString);
                }
            }
        }
        return retSet;
    }

    private void processMeshTerms(Item publication, List<String> newTerms) {
        for (String name : newTerms) {
            Item item = meshTerms.get(name);
            if (item == null) {
                item = itemFactory.makeItemForClass("MeshTerm");
                item.setAttribute("name", name);
                meshTerms.put(name, item);
            }
            publication.addToCollection("meshTerms", item);
        }
    }

    /**
     * Extension of DefaultHandler to handle for a publication
     */
    class FullRecordHandler extends DefaultHandler
    {
        private Map<String, Object> pubMap;
        private StringBuffer characters;
        private boolean duplicateEntry = false;
        private Map<String, Map<String, Object>> cache;
        private Stack<String> stack = new Stack<String>();
        private String name;
        private AuthorHolder authorHolder = null; // holds first and last name

        /**
         * Constructor
         * @param fromServerMap cache of publications
         */
        FullRecordHandler(Map<String, Map<String, Object>> fromServerMap) {
            this.cache = fromServerMap;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void startElement(String uri, String localName, String qName, Attributes attrs) {
            name = null;
            if ("ArticleId".equals(qName) && "doi".equals(attrs.getValue("IdType"))) {
                name = "doi";
            } else if ("DescriptorName".equals(qName)) {
                name = "meshTerm";
            }
            stack.push(qName);
            characters = new StringBuffer();
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void characters(char[] ch, int start, int length) {
            int st = start;
            int l = length;
            // DefaultHandler may call this method more than once for a single
            // attribute content -> hold text & create attribute in endElement
            while (l > 0) {
                boolean whitespace = false;
                switch(ch[st]) {
                    case ' ':
                    case '\r':
                    case '\n':
                    case '\t':
                        whitespace = true;
                        break;
                    default:
                        break;
                }
                if (!whitespace) {
                    break;
                }
                ++st;
                --l;
            }

            if (l > 0) {
                StringBuffer s = new StringBuffer();
                s.append(ch, st, l);
                characters.append(s);
            }
        }

        /**
         * {@inheritDoc}
         */
        @SuppressWarnings("unchecked")
        @Override
        public void endElement(String uri, String localName, String qName) {
            stack.pop();
            if (duplicateEntry) {
                return;
            }
            if ("ERROR".equals(name)) {
                LOG.error("Unable to retrieve pubmed record: " + characters);
            } else if ("PMID".equals(qName) && ("MedlineCitation".equals(stack.peek())
                    || "BookDocument".equals(stack.peek()))) {
                String pubMedId = characters.toString();
                Integer pubMedIdInteger;
                try {
                    pubMedIdInteger = Integer.valueOf(pubMedId);
                    if (seenPubMeds.contains(pubMedId)) {
                        duplicateEntry = true;
                        return;
                    }
                    pubMap = new HashMap<String, Object>();
                    pubMap.put("id", pubMedId);
                    seenPubMeds.add(pubMedIdInteger);
                    cache.put(pubMedId, pubMap);

                } catch (NumberFormatException e) {
                    throw new RuntimeException("got non-integer pubmed id from NCBI: " + pubMedId);
                }
            } else if ("Year".equalsIgnoreCase(qName) && !stack.isEmpty()
                    && "PubDate".equals(stack.peek())) {
                String year = characters.toString();
                try {
                    Integer.parseInt(year);
                    pubMap.put("year", year);
                } catch (NumberFormatException e) {
                    LOG.warn("Cannot parse year from publication: " + characters.toString());
                }
            } else if ("Journal".equals(qName)) {
                pubMap.put("journal", characters.toString());
            } else if ("ArticleTitle".equals(qName)) {
                pubMap.put("title", characters.toString());
            } else if ("Volume".equals(qName)) {
                pubMap.put("volume", characters.toString());
            } else if ("Issue".equals(qName)) {
                pubMap.put("issue", characters.toString());
            } else if ("MedlinePgn".equals(qName)) {
                pubMap.put("pages", characters.toString());
            } else if ("AbstractText".equals(qName)) {
                String abstractText = (String) pubMap.get("abstractText");
                if (StringUtils.isEmpty(abstractText)) {
                    abstractText = characters.toString();
                } else {
                    abstractText += " " + characters.toString();
                }
                pubMap.put("abstractText", abstractText);
            } else if ("Month".equalsIgnoreCase(qName) && !stack.isEmpty()
                    && "PubDate".equals(stack.peek())) {
                pubMap.put("month", characters.toString());
            } else if ("doi".equals(name) && "ArticleId".equals(qName)) {
                pubMap.put("doi", characters.toString());
            } else if ("meshTerm".equals(name) && "DescriptorName".equals(qName)) {
                String termName = characters.toString();
                List<String> termList = (List<String>) pubMap.get("meshTerms");
                if (termList == null) {
                    termList = new ArrayList<String>();
                    pubMap.put("meshTerms", termList);
                }
                termList.add(termName);
            } else if (!stack.isEmpty() && "Author".equals(stack.peek())) {

                if (authorHolder == null) {
                    authorHolder = new AuthorHolder();
                }
                if ("ForeName".equals(qName)) {
                    authorHolder.firstName = characters.toString();
                } else if ("LastName".equals(qName)) {
                    authorHolder.lastName = characters.toString();
                } else if ("CollectiveName".equals(qName)) {
                    authorHolder.collectiveName = characters.toString();
                }
            }  else if ("Author".equals(qName)) {
                String authorString = authorHolder.getName();
                List<String> authorList = (List<String>) pubMap.get("authors");
                if (authorList == null) {
                    authorList = new ArrayList<String>();
                    pubMap.put("authors", authorList);
                }
                authorList.add(authorString);
                authorHolder = null;
            }
            name = null;
        }

        private class AuthorHolder
        {
            protected String firstName;
            protected String lastName;
            protected String collectiveName;
            protected String getName() {
                if (StringUtils.isNotEmpty(collectiveName)) {
                    return collectiveName;
                }
                return lastName +  " " + firstName;
            }
        }
    }

    /**
     * Extension of DefaultHandler to handle an esummary for a publication
     */
    class SummaryRecordHandler extends DefaultHandler
    {
        Map<String, Object> pubMap;
        String name;
        StringBuffer characters;
        boolean duplicateEntry = false;
        Map<String, Map<String, Object>> cache;

        /**
         * Constructor
         * @param fromServerMap cache of publications
         */
        SummaryRecordHandler(Map<String, Map<String, Object>> fromServerMap) {
            this.cache = fromServerMap;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void startElement(String uri, String localName, String qName, Attributes attrs) {
            if ("ERROR".equals(qName)) {
                name = qName;
            } else if ("Id".equals(qName)) {
                name = "Id";
            } else if ("DocSum".equals(qName)) {
                duplicateEntry = false;
            } else {
                name = attrs.getValue("Name");
            }
            characters = new StringBuffer();
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void characters(char[] ch, int start, int length) {
            characters.append(new String(ch, start, length));
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void endElement(String uri, String localName, String qName) {
            // do nothing if we have seen this pubmed id before
            if (duplicateEntry) {
                return;
            }
            if ("ERROR".equals(name)) {
                LOG.error("Unable to retrieve pubmed record: " + characters);
            } else if ("Id".equals(name)) {
                String pubMedId = characters.toString();

                Integer pubMedIdInteger;

                try {
                    pubMedIdInteger = Integer.valueOf(pubMedId);

                    if (seenPubMeds.contains(pubMedId)) {
                        duplicateEntry = true;
                        return;
                    }
                    pubMap = new HashMap<String, Object>();
                    pubMap.put("id", pubMedId);
                    seenPubMeds.add(pubMedIdInteger);
                    cache.put(pubMedId, pubMap);

                } catch (NumberFormatException e) {
                    throw new RuntimeException("got non-integer pubmed id from NCBI: " + pubMedId);
                }
            } else if ("PubDate".equals(name)) {
                String year = characters.toString().split(" ")[0];
                try {
                    Integer.parseInt(year);
                    pubMap.put("year", year);
                } catch (NumberFormatException e) {
                    LOG.warn("Cannot parse year from publication: " + year);
                }
            } else if ("Source".equals(name)) {
                pubMap.put("journal", characters.toString());
            } else if ("Title".equals(name)) {
                pubMap.put("title", characters.toString());
            } else if ("Volume".equals(name)) {
                pubMap.put("volume", characters.toString());
            } else if ("Issue".equals(name)) {
                pubMap.put("issue", characters.toString());
            } else if ("Pages".equals(name)) {
                pubMap.put("pages", characters.toString());
            } else if ("Author".equals(name)) {
                String authorString = characters.toString();
                @SuppressWarnings("unchecked")
                List<String> authorList = (List<String>) pubMap.get("authors");
                if (authorList == null) {
                    authorList = new ArrayList<String>();
                    pubMap.put("authors", authorList);
                }
                authorList.add(authorString);
            } else if ("CollectiveName".equals(name)) {
                String authorString = characters.toString();
                @SuppressWarnings("unchecked")
                List<String> authorList = (List<String>) pubMap.get("authors");
                if (authorList == null) {
                    authorList = new ArrayList<String>();
                    pubMap.put("authors", authorList);
                }
                authorList.add(authorString);
            }
            name = null;
        }
    }
}
