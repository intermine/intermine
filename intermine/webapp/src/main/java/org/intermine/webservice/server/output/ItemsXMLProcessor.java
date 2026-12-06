package org.intermine.webservice.server.output;

/*
 * Copyright (C) 2002-2022 FlyMine
 *
 * This code may be freely distributed and modified under the
 * terms of the GNU Lesser General Public Licence.  This should
 * be distributed with the code.  See the LICENSE file for more
 * information or http://www.gnu.org/copyleft/lesser.html.
 *
 */

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.intermine.api.results.ResultElement;
import org.intermine.metadata.ClassDescriptor;
import org.intermine.metadata.Model;
import org.intermine.model.FastPathObject;
import org.intermine.model.InterMineObject;
import org.intermine.pathquery.Path;
import org.intermine.pathquery.PathException;
import org.intermine.pathquery.PathQuery;
import org.intermine.webservice.server.core.ResultProcessor;
import org.intermine.webservice.server.exceptions.BadRequestException;
import org.intermine.xml.full.FullRenderer;

/**
 * A result processor that writes each object in a result set once, as an Items XML item.
 *
 * The fields written for an object are the attributes in the query view plus the
 * references and collections that the view passes through, for every class in the
 * view that the object is an instance of.
 *
 * @author See version control
 */
public class ItemsXMLProcessor extends ResultProcessor
{
    private final Model model;
    private final Map<ClassDescriptor, Set<String>> fieldsByClass;

    /**
     * Constructor
     * @param model the data model
     * @param pq the query whose results will be written
     */
    public ItemsXMLProcessor(Model model, PathQuery pq) {
        this.model = model;
        this.fieldsByClass = fieldsByClass(pq);
    }

    private static Map<ClassDescriptor, Set<String>> fieldsByClass(PathQuery pq) {
        Map<ClassDescriptor, Set<String>> fields = new LinkedHashMap<>();
        for (String view : pq.getView()) {
            Path path;
            try {
                path = pq.makePath(view);
            } catch (PathException e) {
                throw new BadRequestException(view + " is not a valid path", e);
            }
            while (!path.isRootPath()) {
                Path parent = path.getPrefix();
                ClassDescriptor owner = parent.getLastClassDescriptor();
                if (!fields.containsKey(owner)) {
                    fields.put(owner, new TreeSet<String>());
                }
                fields.get(owner).add(path.getEndFieldDescriptor().getName());
                path = parent;
            }
        }
        return fields;
    }

    private Set<String> fieldsFor(FastPathObject obj) {
        Set<String> fields = new TreeSet<>();
        for (Map.Entry<ClassDescriptor, Set<String>> entry : fieldsByClass.entrySet()) {
            if (entry.getKey().getType().isInstance(obj)) {
                fields.addAll(entry.getValue());
            }
        }
        return fields;
    }

    @Override
    public void write(Iterator<List<ResultElement>> resultIt, Output output) {
        Set<Integer> writtenIds = new HashSet<>();
        while (resultIt.hasNext()) {
            Set<FastPathObject> writtenInRow =
                Collections.newSetFromMap(new IdentityHashMap<FastPathObject, Boolean>());
            for (ResultElement element : resultIt.next()) {
                // Outer-joined cells with no object are null or hold no object.
                FastPathObject obj = (element == null) ? null : element.getObject();
                if (obj == null) {
                    continue;
                }
                boolean firstSighting = (obj instanceof InterMineObject)
                    ? writtenIds.add(((InterMineObject) obj).getId())
                    : writtenInRow.add(obj);
                if (firstSighting) {
                    List<String> xml = new ArrayList<String>();
                    xml.add(FullRenderer.render(obj, model, fieldsFor(obj)));
                    output.addResultItem(xml);
                }
            }
        }
    }
}
