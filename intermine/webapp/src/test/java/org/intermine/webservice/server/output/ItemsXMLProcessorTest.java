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
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

import junit.framework.TestCase;

import org.intermine.api.results.ResultElement;
import org.intermine.metadata.Model;
import org.intermine.model.FastPathObject;
import org.intermine.model.testmodel.Department;
import org.intermine.model.testmodel.Employee;
import org.intermine.pathquery.Path;
import org.intermine.pathquery.PathQuery;

public class ItemsXMLProcessorTest extends TestCase
{
    private static final String NAME = "Employee.name";
    private static final String DEPT_NAME = "Employee.department.name";
    private static final String COLLEAGUE_NAME = "Employee.department.employees.name";

    private final Model model = Model.getInstanceByName("testmodel");
    private Employee tim, gareth, dawn;
    private Department sales;

    @Override
    protected void setUp() throws Exception {
        tim = employee(5, "Tim Canterbury");
        gareth = employee(6, "Gareth Keenan");
        dawn = employee(7, "Dawn Tinsley");
        sales = new Department();
        sales.setId(10);
        sales.setName("Sales");
        sales.setEmployees(new HashSet<Employee>(Arrays.asList(tim, gareth)));
        tim.setDepartment(sales);
        gareth.setDepartment(sales);
    }

    private static Employee employee(int id, String name) {
        Employee e = new Employee();
        e.setId(id);
        e.setName(name);
        return e;
    }

    private ResultElement cell(FastPathObject obj, String path) throws Exception {
        return new ResultElement(obj, new Path(model, path), false);
    }

    private List<String> process(List<List<ResultElement>> rows) {
        PathQuery pq = new PathQuery(model);
        pq.addViews(NAME, DEPT_NAME, COLLEAGUE_NAME);
        MemoryOutput output = new MemoryOutput();
        new ItemsXMLProcessor(model, pq).write(rows.iterator(), output);
        List<String> items = new ArrayList<String>();
        for (List<String> row : output.getResults()) {
            assertEquals(1, row.size());
            items.add(row.get(0));
        }
        return items;
    }

    private static String itemWithId(List<String> items, String id) {
        for (String item : items) {
            if (item.startsWith("<item id=\"" + id + "\"")) {
                return item;
            }
        }
        fail("No item with id " + id + " in " + items);
        return null;
    }

    public void testObjectsOfTheSameClassInOneRowAreAllWritten() throws Exception {
        List<List<ResultElement>> rows = new ArrayList<List<ResultElement>>();
        rows.add(Arrays.asList(cell(tim, NAME), cell(sales, DEPT_NAME),
                cell(gareth, COLLEAGUE_NAME)));

        List<String> items = process(rows);

        assertEquals(3, items.size());
        assertTrue(itemWithId(items, "5").contains("Tim Canterbury"));
        assertTrue(itemWithId(items, "6").contains("Gareth Keenan"));
        assertTrue(itemWithId(items, "10").contains("Sales"));
    }

    public void testEachObjectIsWrittenOnce() throws Exception {
        List<List<ResultElement>> rows = new ArrayList<List<ResultElement>>();
        rows.add(Arrays.asList(cell(tim, NAME), cell(sales, DEPT_NAME), cell(tim, COLLEAGUE_NAME)));
        rows.add(Arrays.asList(cell(tim, NAME), cell(sales, DEPT_NAME),
                cell(gareth, COLLEAGUE_NAME)));
        rows.add(Arrays.asList(cell(gareth, NAME), cell(sales, DEPT_NAME),
                cell(tim, COLLEAGUE_NAME)));

        assertEquals(3, process(rows).size());
    }

    public void testReferencesAndCollectionsInTheViewAreWritten() throws Exception {
        List<List<ResultElement>> rows = new ArrayList<List<ResultElement>>();
        rows.add(Arrays.asList(cell(tim, NAME), cell(sales, DEPT_NAME),
                cell(gareth, COLLEAGUE_NAME)));

        List<String> items = process(rows);

        String timXml = itemWithId(items, "5");
        assertTrue(timXml, timXml.contains("name=\"department\" ref_id=\"10\""));
        String salesXml = itemWithId(items, "10");
        assertTrue(salesXml, salesXml.contains("name=\"employees\""));
        assertTrue(salesXml, salesXml.contains("ref_id=\"5\""));
        assertTrue(salesXml, salesXml.contains("ref_id=\"6\""));
        assertFalse(salesXml, salesXml.contains("company"));
    }

    public void testOuterJoinedEmptyCellsAreSkipped() throws Exception {
        List<List<ResultElement>> rows = new ArrayList<List<ResultElement>>();
        rows.add(Arrays.asList(cell(dawn, NAME), null, new ResultElement(null, null, false)));

        List<String> items = process(rows);

        assertEquals(1, items.size());
        assertTrue(itemWithId(items, "7").contains("Dawn Tinsley"));
    }
}
