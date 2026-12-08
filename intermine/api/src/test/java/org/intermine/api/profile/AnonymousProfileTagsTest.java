package org.intermine.api.profile;

/*
 * Copyright (C) 2002-2022 FlyMine
 *
 * This code may be freely distributed and modified under the
 * terms of the GNU Lesser General Public Licence.  This should
 * be distributed with the code.  See the LICENSE file for more
 * information or http://www.gnu.org/copyleft/lesser.html.
 *
 */

import org.intermine.api.InterMineAPITestCase;
import org.intermine.api.tag.TagNames;
import org.intermine.api.tag.TagTypes;

/**
 * An anonymous visitor (a Profile with no user name) can make, rename and delete lists in the
 * session, and the web services give one a temporary token. Tags belong to logged-in users only,
 * so what an anonymous profile does to its own lists must never touch the tags of other users'
 * lists of the same name.
 */
public class AnonymousProfileTagsTest extends InterMineAPITestCase
{
    private static final String NAME = "shared_name";
    private ProfileManager pm;
    private TagManager tm;
    private Profile superUser;

    public AnonymousProfileTagsTest(String arg) {
        super(arg);
    }

    @Override
    public void setUp() throws Exception {
        super.setUp();
        pm = im.getProfileManager();
        tm = im.getTagManager();
        superUser = pm.getSuperuserProfile();
        superUser.createBag(NAME, "Employee", "a public list", im.getClassKeys());
        tm.addTag(TagNames.IM_PUBLIC, NAME, TagTypes.BAG, superUser);
        testUser.createBag(NAME, "Employee", "a private list", im.getClassKeys());
        tm.addTag("myTag", NAME, TagTypes.BAG, testUser);
    }

    public void testAnonymousDeleteBagKeepsOtherUsersTags() throws Exception {
        Profile anonymous = pm.createAnonymousProfile();
        anonymous.createBag(NAME, "Employee", "", im.getClassKeys());
        anonymous.deleteBag(NAME);
        assertOtherUsersTagsKept();
    }

    public void testAnonymousRenameBagKeepsOtherUsersTags() throws Exception {
        Profile anonymous = pm.createAnonymousProfile();
        anonymous.createBag(NAME, "Employee", "", im.getClassKeys());
        anonymous.renameBag(NAME, "another_name");
        assertTrue(anonymous.getSavedBags().containsKey("another_name"));
        assertOtherUsersTagsKept();
        assertTrue(tm.getTags(null, "another_name", TagTypes.BAG, "superUser").isEmpty());
    }

    private void assertOtherUsersTagsKept() {
        assertEquals(1, tm.getTags(TagNames.IM_PUBLIC, NAME, TagTypes.BAG, "superUser").size());
        assertEquals(1, tm.getTags("myTag", NAME, TagTypes.BAG, "testUser").size());
    }
}
