package org.intermine.web.struts;

import static org.easymock.EasyMock.anyString;
import static org.easymock.EasyMock.createMock;
import static org.easymock.EasyMock.eq;
import static org.easymock.EasyMock.expect;
import static org.easymock.EasyMock.replay;
import static org.easymock.EasyMock.verify;
import static org.junit.Assert.assertNull;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import org.apache.struts.action.ActionMapping;
import org.junit.Test;

public class LoadQueryActionTest {

    /**
     * A query that the parser refuses (here one with a DOCTYPE declaration, which is never
     * accepted because it is the way into XML external entity attacks) is a 400, answered before
     * the session is touched, not an exception that becomes an error page with a stack trace.
     */
    @Test
    public void testQueryWithDoctypeIsBadRequest() throws Exception {
        assertBadRequest("<!DOCTYPE query [<!ENTITY e \"x\">]>"
                + "<query model=\"testmodel\" view=\"Employee.name\"/>");
    }

    /** XML that is not well formed is a 400 too. */
    @Test
    public void testMalformedQueryIsBadRequest() throws Exception {
        assertBadRequest("<query model=\"testmodel\" view=\"Employee.name\">");
    }

    private static void assertBadRequest(String xml) throws Exception {
        HttpServletRequest request = createMock(HttpServletRequest.class);
        HttpServletResponse response = createMock(HttpServletResponse.class);
        expect(request.getParameter("query")).andReturn(xml);
        response.sendError(eq(HttpServletResponse.SC_BAD_REQUEST), anyString());
        replay(request);
        replay(response);

        assertNull(new LoadQueryAction().xml(new ActionMapping(), null, request, response));

        verify(request);
        verify(response);
    }
}
