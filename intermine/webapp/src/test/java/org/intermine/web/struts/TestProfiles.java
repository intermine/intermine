package org.intermine.web.struts;

import java.util.HashMap;

import org.intermine.api.profile.InterMineBag;
import org.intermine.api.profile.Profile;

/** Profiles without a database, for tests of access checks. */
public final class TestProfiles
{
    private TestProfiles() {
        // static helpers only
    }

    /** @return an anonymous visitor's profile (no user name) */
    public static Profile anonymous() {
        return new Profile(null, null, null, null, Profile.NO_QUERIES,
                new HashMap<String, InterMineBag>(), Profile.NO_TEMPLATES, null, true, false);
    }

    /**
     * @param name the user name
     * @param superuser whether the user is a superuser
     * @return a logged-in user's profile
     */
    public static Profile user(String name, boolean superuser) {
        return new Profile(null, name, null, "pass", Profile.NO_QUERIES,
                new HashMap<String, InterMineBag>(), Profile.NO_TEMPLATES, null, true, superuser);
    }
}
