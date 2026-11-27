/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.app.rest;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.dspace.app.rest.matcher.SearchResultMatcher;
import org.dspace.app.rest.test.AbstractControllerIntegrationTest;
import org.dspace.authorize.ResourcePolicy;
import org.dspace.authorize.service.ResourcePolicyService;
import org.dspace.builder.CollectionBuilder;
import org.dspace.builder.CommunityBuilder;
import org.dspace.builder.EPersonBuilder;
import org.dspace.builder.GroupBuilder;
import org.dspace.builder.ItemBuilder;
import org.dspace.builder.ResourcePolicyBuilder;
import org.dspace.content.Collection;
import org.dspace.content.Item;
import org.dspace.content.service.CollectionService;
import org.dspace.core.Constants;
import org.dspace.eperson.EPerson;
import org.dspace.eperson.Group;
import org.junit.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Integration tests for the READ branch of the Discovery authorization filter
 * ({@code (read:(...) ) OR admin:(...) OR location:(...)}).
 *
 * <p>The other authorization ITs exercise the {@code findAdminAuthorized} /
 * {@code findEditAuthorized} / {@code findAddAuthorized} autocomplete endpoints, which always
 * add a required action. These tests hit {@code /api/discover/search/objects} without any
 * required action, so the plugin runs the default "read or admin or administrable location"
 * query.</p>
 *
 * @author Vincenzo Mecca (vins01-4science - vincenzo.mecca at 4science.com)
 */
public class DiscoveryReadAuthorizationIT extends AbstractControllerIntegrationTest {

    @Autowired
    private ResourcePolicyService resourcePolicyService;

    @Autowired
    private CollectionService collectionService;

    /**
     * Anonymous users see only items with a READ policy, ePersons see the items shared with them
     * through a nested group, and objects without READ never show up.
     */
    @Test
    public void readAnonymousAndNestedGroupTest() throws Exception {
        context.turnOffAuthorisationSystem();

        parentCommunity = CommunityBuilder.createCommunity(context)
                                          .withName("ReadCheck community")
                                          .build();
        Collection collection = CollectionBuilder.createCollection(context, parentCommunity)
                                                 .withName("ReadCheck collection")
                                                 .build();

        ItemBuilder.createItem(context, collection)
                   .withTitle("ReadCheck public")
                   .build();

        Item privateItem = ItemBuilder.createItem(context, collection)
                                      .withTitle("ReadCheck private")
                                      .build();
        resourcePolicyService.removePolicies(context, privateItem, Constants.READ);

        Item groupItem = ItemBuilder.createItem(context, collection)
                                    .withTitle("ReadCheck group")
                                    .build();
        resourcePolicyService.removePolicies(context, groupItem, Constants.READ);

        EPerson reader = EPersonBuilder.createEPerson(context)
                                       .withEmail("readcheck-reader@example.com")
                                       .withPassword(password)
                                       .build();

        // nested groups: policy -> parent group -> child group -> ePerson
        Group parentGroup = GroupBuilder.createGroup(context)
                                        .withName("ReadCheck parent group")
                                        .build();
        GroupBuilder.createGroup(context)
                    .withName("ReadCheck child group")
                    .withParent(parentGroup)
                    .addMember(reader)
                    .build();
        ResourcePolicyBuilder.createResourcePolicy(context, null, parentGroup)
                             .withDspaceObject(groupItem)
                             .withAction(Constants.READ)
                             .build();

        context.restoreAuthSystemState();

        // anonymous: only the object readable by the Anonymous group
        getClient().perform(get("/api/discover/search/objects")
                                .param("dsoType", "Item")
                                .param("query", "ReadCheck"))
                   .andExpect(status().isOk())
                   .andExpect(jsonPath("$._embedded.searchResult.page.totalElements", is(1)))
                   .andExpect(jsonPath("$._embedded.searchResult._embedded.objects",
                       containsInAnyOrder(
                           SearchResultMatcher.matchOnItemName("item", "items", "ReadCheck public"))));

        // the ePerson sees the public object and the one granted to the nested group
        String token = getAuthToken(reader.getEmail(), password);
        getClient(token).perform(get("/api/discover/search/objects")
                                     .param("dsoType", "Item")
                                     .param("query", "ReadCheck"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$._embedded.searchResult.page.totalElements", is(2)))
                        .andExpect(jsonPath("$._embedded.searchResult._embedded.objects",
                            containsInAnyOrder(
                                SearchResultMatcher.matchOnItemName("item", "items", "ReadCheck public"),
                                SearchResultMatcher.matchOnItemName("item", "items", "ReadCheck group"))));
    }

    /**
     * ADMIN grants READ even when the object has no READ policy at all: both a direct collection
     * administrator and a community administrator (inherited through the location field) must see
     * the private item, while an unrelated user must not.
     */
    @Test
    public void readAdminSeesPrivateItemTest() throws Exception {
        context.turnOffAuthorisationSystem();

        EPerson collectionAdmin = EPersonBuilder.createEPerson(context)
                                                .withEmail("readcheck-collection-admin@example.com")
                                                .withPassword(password)
                                                .build();
        EPerson communityAdmin = EPersonBuilder.createEPerson(context)
                                               .withEmail("readcheck-community-admin@example.com")
                                               .withPassword(password)
                                               .build();
        EPerson otherUser = EPersonBuilder.createEPerson(context)
                                          .withEmail("readcheck-other@example.com")
                                          .withPassword(password)
                                          .build();

        parentCommunity = CommunityBuilder.createCommunity(context)
                                          .withName("ReadCheck community")
                                          .withAdminGroup(communityAdmin)
                                          .build();
        Collection collection = CollectionBuilder.createCollection(context, parentCommunity)
                                                 .withName("ReadCheck collection")
                                                 .withAdminGroup(collectionAdmin)
                                                 .build();

        Item privateItem = ItemBuilder.createItem(context, collection)
                                      .withTitle("ReadCheck private")
                                      .build();
        resourcePolicyService.removePolicies(context, privateItem, Constants.READ);

        context.restoreAuthSystemState();

        // direct collection admin
        String collectionAdminToken = getAuthToken(collectionAdmin.getEmail(), password);
        getClient(collectionAdminToken).perform(get("/api/discover/search/objects")
                                                    .param("dsoType", "Item")
                                                    .param("query", "ReadCheck"))
                                       .andExpect(status().isOk())
                                       .andExpect(jsonPath("$._embedded.searchResult.page.totalElements", is(1)))
                                       .andExpect(jsonPath("$._embedded.searchResult._embedded.objects",
                                           containsInAnyOrder(
                                               SearchResultMatcher.matchOnItemName("item", "items",
                                                   "ReadCheck private"))));

        // community admin: ADMIN inherited through the location field
        String communityAdminToken = getAuthToken(communityAdmin.getEmail(), password);
        getClient(communityAdminToken).perform(get("/api/discover/search/objects")
                                                   .param("dsoType", "Item")
                                                   .param("query", "ReadCheck"))
                                      .andExpect(status().isOk())
                                      .andExpect(jsonPath("$._embedded.searchResult.page.totalElements", is(1)))
                                      .andExpect(jsonPath("$._embedded.searchResult._embedded.objects",
                                          containsInAnyOrder(
                                              SearchResultMatcher.matchOnItemName("item", "items",
                                                  "ReadCheck private"))));

        // unrelated user: the object has no READ policy, so it must stay invisible
        String otherToken = getAuthToken(otherUser.getEmail(), password);
        getClient(otherToken).perform(get("/api/discover/search/objects")
                                          .param("dsoType", "Item")
                                          .param("query", "ReadCheck"))
                             .andExpect(status().isOk())
                             .andExpect(jsonPath("$._embedded.searchResult.page.totalElements", is(0)));
    }

    /**
     * Revoking a READ policy through the REST API must remove the object from the user's results.
     */
    @Test
    public void readRevokedReadPolicyTest() throws Exception {
        context.turnOffAuthorisationSystem();

        parentCommunity = CommunityBuilder.createCommunity(context)
                                          .withName("ReadCheck community")
                                          .build();
        Collection collection = CollectionBuilder.createCollection(context, parentCommunity)
                                                 .withName("ReadCheck collection")
                                                 .build();

        EPerson reader = EPersonBuilder.createEPerson(context)
                                       .withEmail("readcheck-reader@example.com")
                                       .withPassword(password)
                                       .build();

        Item item = ItemBuilder.createItem(context, collection)
                               .withTitle("ReadCheck item")
                               .build();
        resourcePolicyService.removePolicies(context, item, Constants.READ);
        ResourcePolicy readPolicy = ResourcePolicyBuilder.createResourcePolicy(context, reader, null)
                                                         .withDspaceObject(item)
                                                         .withAction(Constants.READ)
                                                         .build();

        context.restoreAuthSystemState();

        String readerToken = getAuthToken(reader.getEmail(), password);
        getClient(readerToken).perform(get("/api/discover/search/objects")
                                           .param("dsoType", "Item")
                                           .param("query", "ReadCheck"))
                              .andExpect(status().isOk())
                              .andExpect(jsonPath("$._embedded.searchResult.page.totalElements", is(1)));

        String adminToken = getAuthToken(admin.getEmail(), password);
        getClient(adminToken).perform(delete("/api/authz/resourcepolicies/" + readPolicy.getID()))
                             .andExpect(status().isNoContent());

        getClient(readerToken).perform(get("/api/discover/search/objects")
                                           .param("dsoType", "Item")
                                           .param("query", "ReadCheck"))
                              .andExpect(status().isOk())
                              .andExpect(jsonPath("$._embedded.searchResult.page.totalElements", is(0)));
    }

    /**
     * Revoking an ADMIN policy removes the inherited READ: the item is mapped to a second
     * collection as well, but the user has no rights there, so it must disappear from the results.
     */
    @Test
    public void readRevokedAdminPolicyWithMultiCollectionItemTest() throws Exception {
        context.turnOffAuthorisationSystem();

        EPerson collectionAdmin = EPersonBuilder.createEPerson(context)
                                                .withEmail("readcheck-collection-admin@example.com")
                                                .withPassword(password)
                                                .build();

        parentCommunity = CommunityBuilder.createCommunity(context)
                                          .withName("ReadCheck community")
                                          .build();
        Collection col1 = CollectionBuilder.createCollection(context, parentCommunity)
                                           .withName("ReadCheck collection 1")
                                           .build();
        Collection col2 = CollectionBuilder.createCollection(context, parentCommunity)
                                           .withName("ReadCheck collection 2")
                                           .build();

        Group adminGroup = GroupBuilder.createGroup(context)
                                       .withName("ReadCheck collection admins")
                                       .addMember(collectionAdmin)
                                       .build();
        ResourcePolicy adminPolicy = ResourcePolicyBuilder.createResourcePolicy(context, null, adminGroup)
                                                          .withDspaceObject(col1)
                                                          .withAction(Constants.ADMIN)
                                                          .build();

        Item item = ItemBuilder.createItem(context, col1)
                               .withTitle("ReadCheck item")
                               .build();
        resourcePolicyService.removePolicies(context, item, Constants.READ);
        // the item is also mapped to a second collection where the user has no rights
        collectionService.addItem(context, col2, item);

        context.restoreAuthSystemState();

        String token = getAuthToken(collectionAdmin.getEmail(), password);
        getClient(token).perform(get("/api/discover/search/objects")
                                     .param("dsoType", "Item")
                                     .param("query", "ReadCheck"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$._embedded.searchResult.page.totalElements", is(1)));

        String adminToken = getAuthToken(admin.getEmail(), password);
        getClient(adminToken).perform(delete("/api/authz/resourcepolicies/" + adminPolicy.getID()))
                             .andExpect(status().isNoContent());

        getClient(token).perform(get("/api/discover/search/objects")
                                     .param("dsoType", "Item")
                                     .param("query", "ReadCheck"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$._embedded.searchResult.page.totalElements", is(0)));
    }
}
