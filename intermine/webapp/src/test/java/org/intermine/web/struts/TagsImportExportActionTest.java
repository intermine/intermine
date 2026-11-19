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
import javax.servlet.http.HttpSession;

import org.apache.struts.action.ActionMapping;
import org.intermine.api.profile.Profile;
import org.intermine.web.logic.Constants;
import org.junit.Test;

/**
 * The tag import form is for the superuser (MyMine links to it only for the superuser): it
 * stores tags without the check on reserved "im:" tags, and "overwriting" deletes the importing
 * user's tags, which for an anonymous visitor (no user name) meant every user's tags. Tag export
 * lists the user's own tags, which for an anonymous visitor meant every user's tags.
 *
 * The mocks expect nothing beyond the session's profile and the 403, so any use of the
 * InterMine API (tag manager, parser) fails the test.
 */
public class TagsImportExportActionTest
{
    @Test
    public void testAnonymousImportIsForbidden() throws Exception {
        assertImportForbidden(TestProfiles.anonymous());
    }

    @Test
    public void testImportByUserWhoIsNotSuperuserIsForbidden() throws Exception {
        assertImportForbidden(TestProfiles.user("bob", false));
    }

    @Test
    public void testAnonymousExportIsForbidden() throws Exception {
        HttpServletRequest request = createMock(HttpServletRequest.class);
        HttpServletResponse response = createMock(HttpServletResponse.class);
        HttpSession session = createMock(HttpSession.class);
        expect(request.getSession()).andReturn(session).anyTimes();
        expect(session.getAttribute(Constants.PROFILE)).andReturn(TestProfiles.anonymous()).anyTimes();
        response.sendError(eq(HttpServletResponse.SC_FORBIDDEN), anyString());
        replay(request, response, session);

        assertNull(new ExportTagsAction().execute(new ActionMapping(), null, request, response));

        verify(request, response, session);
    }

    private static void assertImportForbidden(Profile profile) throws Exception {
        HttpServletRequest request = createMock(HttpServletRequest.class);
        HttpServletResponse response = createMock(HttpServletResponse.class);
        HttpSession session = createMock(HttpSession.class);
        expect(request.getSession()).andReturn(session).anyTimes();
        expect(session.getAttribute(Constants.PROFILE)).andReturn(profile).anyTimes();
        response.sendError(eq(HttpServletResponse.SC_FORBIDDEN), anyString());
        replay(request, response, session);

        ImportTagsForm form = new ImportTagsForm();
        form.setOverwriting(true);
        form.setXml("<tags></tags>");
        assertNull(new ImportTagsAction().execute(new ActionMapping(), form, request, response));

        verify(request, response, session);
    }
}
