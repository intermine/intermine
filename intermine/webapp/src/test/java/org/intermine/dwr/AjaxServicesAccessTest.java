package org.intermine.dwr;

import static org.easymock.EasyMock.createMock;
import static org.easymock.EasyMock.createNiceMock;
import static org.easymock.EasyMock.expect;
import static org.easymock.EasyMock.replay;
import static org.easymock.EasyMock.verify;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import javax.servlet.ServletConfig;
import javax.servlet.ServletContext;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

import org.directwebremoting.Container;
import org.directwebremoting.WebContext;
import org.directwebremoting.WebContextFactory;
import org.intermine.api.profile.Profile;
import org.intermine.web.logic.Constants;
import org.intermine.web.struts.TestProfiles;
import org.junit.After;
import org.junit.Test;

/**
 * DWR methods are called by the browser with the caller's own session, logged in or not, so each
 * method that acts on an account, on the server or on superuser-only data must check the
 * session's profile itself. The session mock is strict: it answers the profile only, so a method
 * that goes on to the InterMine API without a check fails the test.
 */
public class AjaxServicesAccessTest
{
    @After
    public void tearDown() {
        WebContextFactory.setWebContextBuilder(null);
    }

    private static HttpSession sessionOf(Profile profile, boolean superuser) {
        HttpSession session = createMock(HttpSession.class);
        expect(session.getAttribute(Constants.PROFILE)).andReturn(profile).anyTimes();
        expect(session.getAttribute(Constants.IS_SUPERUSER))
            .andReturn(Boolean.valueOf(superuser)).anyTimes();
        replay(session);
        return session;
    }

    private static void useContext(final HttpSession session, final ServletContext servletContext) {
        final WebContext ctx = createNiceMock(WebContext.class);
        expect(ctx.getSession()).andReturn(session).anyTimes();
        expect(ctx.getServletContext()).andReturn(servletContext).anyTimes();
        replay(ctx);
        WebContextFactory.setWebContextBuilder(new WebContextFactory.WebContextBuilder() {
            public void set(HttpServletRequest request, HttpServletResponse response,
                    ServletConfig config, ServletContext context, Container container) {
                // not used
            }
            public WebContext get() {
                return ctx;
            }
            public void unset() {
                // not used
            }
        });
    }

    @Test
    public void testAnonymousCannotGenerateAnotherUsersApiKey() throws Exception {
        HttpSession session = sessionOf(TestProfiles.anonymous(), false);
        useContext(session, null);
        assertNull(new AjaxServices().generateApiKey("superUser"));
        verify(session);
    }

    @Test
    public void testUserCannotGenerateAnotherUsersApiKey() throws Exception {
        HttpSession session = sessionOf(TestProfiles.user("alice", false), false);
        useContext(session, null);
        assertNull(new AjaxServices().generateApiKey("bob"));
        verify(session);
    }

    @Test
    public void testAnonymousCannotDeleteAnotherUsersApiKey() throws Exception {
        HttpSession session = sessionOf(TestProfiles.anonymous(), false);
        useContext(session, null);
        assertNull(new AjaxServices().deleteApiKey("superUser"));
        verify(session);
    }

    @Test
    public void testUserCannotDeleteAnotherUsersApiKey() throws Exception {
        HttpSession session = sessionOf(TestProfiles.user("alice", false), false);
        useContext(session, null);
        assertNull(new AjaxServices().deleteApiKey("bob"));
        verify(session);
    }

    @Test
    public void testAnonymousCannotPrecompute() throws Exception {
        HttpSession session = sessionOf(TestProfiles.anonymous(), false);
        useContext(session, null);
        assertNull(new AjaxServices().preCompute("any_template"));
        verify(session);
    }

    @Test
    public void testUserWhoIsNotSuperuserCannotSummarise() throws Exception {
        HttpSession session = sessionOf(TestProfiles.user("alice", false), false);
        useContext(session, null);
        assertNull(new AjaxServices().summarise("any_template"));
        verify(session);
    }

    @Test
    public void testTrackerDataNeedsSuperuser() throws Exception {
        HttpSession session = sessionOf(TestProfiles.user("alice", false), false);
        useContext(session, null);
        try {
            new TrackAjaxServices();
            fail("Expected SecurityException");
        } catch (SecurityException e) {
            // expected
        }
    }

    /**
     * The news preview is a proxy for the mine's own feed (web property project.rss), not for any
     * URL a visitor names: that would read local files (file:) and internal services.
     */
    @Test
    public void testNewsPreviewFetchesOnlyTheConfiguredFeed() throws Exception {
        File marker = File.createTempFile("im-ct0-news", ".txt");
        marker.deleteOnExit();
        OutputStream out = new FileOutputStream(marker);
        try {
            out.write("local file content".getBytes(StandardCharsets.UTF_8));
        } finally {
            out.close();
        }
        Properties webProperties = new Properties();
        webProperties.setProperty("project.rss", "https://example.org/feed.xml");
        ServletContext servletContext = createNiceMock(ServletContext.class);
        expect(servletContext.getAttribute(Constants.WEB_PROPERTIES))
            .andReturn(webProperties).anyTimes();
        replay(servletContext);
        useContext(sessionOf(TestProfiles.anonymous(), false), servletContext);

        assertEquals("", AjaxServices.getNewsPreview(marker.toURI().toURL().toString()));
    }
}
