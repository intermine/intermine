package org.intermine.web.struts;

import static org.easymock.EasyMock.anyString;
import static org.easymock.EasyMock.createMock;
import static org.easymock.EasyMock.createNiceMock;
import static org.easymock.EasyMock.eq;
import static org.easymock.EasyMock.expect;
import static org.easymock.EasyMock.replay;
import static org.easymock.EasyMock.verify;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

import org.apache.struts.action.ActionForward;
import org.apache.struts.action.ActionMapping;
import org.intermine.api.profile.Profile;
import org.intermine.web.logic.Constants;
import org.junit.Test;

/**
 * Struts actions that change other accounts, run superuser-only work or write to lists must check
 * the session's profile themselves: the request processor lets any visitor with a session through.
 * The mocks are strict: a request that goes on to the InterMine API without a check fails.
 */
public class AdminActionAccessTest
{
    private static HttpSession sessionOf(Profile profile) {
        HttpSession session = createMock(HttpSession.class);
        expect(session.getAttribute(Constants.PROFILE)).andReturn(profile).anyTimes();
        replay(session);
        return session;
    }

    private static HttpServletRequest requestWith(HttpSession session) {
        HttpServletRequest request = createNiceMock(HttpServletRequest.class);
        expect(request.getSession()).andReturn(session).anyTimes();
        replay(request);
        return request;
    }

    private static HttpServletResponse forbidden() throws Exception {
        HttpServletResponse response = createMock(HttpServletResponse.class);
        response.sendError(eq(HttpServletResponse.SC_FORBIDDEN), anyString());
        replay(response);
        return response;
    }

    private static void assertModifySuperUserForbidden(Profile profile) throws Exception {
        HttpSession session = sessionOf(profile);
        HttpServletResponse response = forbidden();
        ModifySuperUserForm form = new ModifySuperUserForm();
        form.setSuperUsers(new String[] {"someone"});
        assertNull(new ModifySuperUserAction().execute(new ActionMapping(), form,
                requestWith(session), response));
        verify(session, response);
    }

    @Test
    public void testAnonymousCannotChangeSuperusers() throws Exception {
        assertModifySuperUserForbidden(TestProfiles.anonymous());
    }

    @Test
    public void testUserWhoIsNotSuperuserCannotChangeSuperusers() throws Exception {
        assertModifySuperUserForbidden(TestProfiles.user("alice", false));
    }

    @Test
    public void testAnonymousCannotSummariseAllTemplates() throws Exception {
        HttpSession session = sessionOf(TestProfiles.anonymous());
        HttpServletResponse response = forbidden();
        assertNull(new SummariseTemplatesAction().execute(new ActionMapping(), null,
                requestWith(session), response));
        verify(session, response);
    }

    /**
     * Removing items from a list, or adding them to one, is for the visitor's own lists:
     * BagManager.getBag also returns public and shared lists. A name that is not one of the
     * visitor's own lists is refused before the InterMine API is used.
     */
    @Test
    public void testVisitorCannotRemoveItemsFromAListThatIsNotTheirs() throws Exception {
        assertListChangeRefused("removeFromBag");
    }

    @Test
    public void testVisitorCannotAddItemsToAListThatIsNotTheirs() throws Exception {
        assertListChangeRefused("addToBag");
    }

    private static void assertListChangeRefused(String button) throws Exception {
        HttpSession session = createNiceMock(HttpSession.class);
        expect(session.getAttribute(Constants.PROFILE))
            .andReturn(TestProfiles.anonymous()).anyTimes();
        expect(session.getServletContext()).andThrow(
                new AssertionError("the InterMine API was used")).anyTimes();
        replay(session);
        HttpServletRequest request = createNiceMock(HttpServletRequest.class);
        expect(request.getSession()).andReturn(session).anyTimes();
        expect(request.getParameter(button)).andReturn("go").anyTimes();
        replay(request);
        ModifyBagDetailsForm form = new ModifyBagDetailsForm();
        form.setBagName("PL_a_public_list");
        form.setExistingBagName("PL_another_public_list");
        ActionMapping mapping = new ActionMapping();
        mapping.addForwardConfig(new ActionForward("bagDetails", "/bagDetails.do", true));

        ActionForward forward = new ModifyBagDetailsAction().execute(mapping, form, request,
                createNiceMock(HttpServletResponse.class));

        assertNotNull(forward);
        assertEquals("/bagDetails.do?bagName=PL_a_public_list", forward.getPath());
    }
}
