/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.app.rest;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.dspace.app.rest.test.AbstractEntityIntegrationTest;
import org.dspace.authorize.service.AuthorizeService;
import org.dspace.builder.CollectionBuilder;
import org.dspace.builder.CommunityBuilder;
import org.dspace.builder.EPersonBuilder;
import org.dspace.builder.ItemBuilder;
import org.dspace.content.Collection;
import org.dspace.content.Community;
import org.dspace.content.Item;
import org.dspace.content.RelationshipType;
import org.dspace.content.service.EntityTypeService;
import org.dspace.content.service.ItemService;
import org.dspace.content.service.MetadataFieldService;
import org.dspace.content.service.MetadataSchemaService;
import org.dspace.content.service.RelationshipTypeService;
import org.dspace.core.I18nUtil;
import org.dspace.discovery.MockSolrSearchCore;
import org.dspace.eperson.EPerson;
import org.junit.Before;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Shared test setup for relationship REST integration tests.
 *
 * @author Vincenzo Mecca (vins01-4science - vincenzo.mecca at 4science.com)
 */
public abstract class AbstractRelationshipRestRepositoryIT extends AbstractEntityIntegrationTest {

    @Autowired
    protected RelationshipTypeService relationshipTypeService;

    @Autowired
    protected EntityTypeService entityTypeService;

    @Autowired
    protected AuthorizeService authorizeService;

    @Autowired
    protected ItemService itemService;

    @Autowired
    protected MetadataFieldService metadataFieldService;

    @Autowired
    protected MetadataSchemaService metadataSchemaService;

    @Autowired
    MockSolrSearchCore mockSolrSearchCore;

    @Autowired
    protected ObjectMapper mapper;

    protected Community parentCommunity;
    protected Community child1;

    protected Collection col1;
    protected Collection col2;
    protected Collection col3;

    protected Item author1;
    protected Item author2;
    protected Item author3;

    protected Item orgUnit1;
    protected Item orgUnit2;

    protected Item publication1;
    protected Item publication2;

    protected RelationshipType isAuthorOfPublicationRelationshipType;
    protected RelationshipType isOrgUnitOfPersonRelationshipType;
    protected EPerson user1;

    @Before
    public void setUp() throws Exception {
        super.setUp();

        context.turnOffAuthorisationSystem();

        parentCommunity = CommunityBuilder.createCommunity(context)
                                          .withName("Parent Community")
                                          .build();
        child1 = CommunityBuilder.createSubCommunity(context, parentCommunity)
                                 .withName("Sub Community")
                                 .build();

        col1 = CollectionBuilder.createCollection(context, child1).withName("Collection 1")
                                .withEntityType("Person").build();
        col2 = CollectionBuilder.createCollection(context, child1).withName("Collection 2")
                                .withEntityType("Publication").build();
        col3 = CollectionBuilder.createCollection(context, child1).withName("OrgUnits")
                                .withEntityType("OrgUnit").build();
        isAuthorOfPublicationRelationshipType = relationshipTypeService
            .findbyTypesAndTypeName(context, entityTypeService.findByEntityType(context, "Publication"),
                                  entityTypeService.findByEntityType(context, "Person"),
                                  "isAuthorOfPublication", "isPublicationOfAuthor");

        isOrgUnitOfPersonRelationshipType = relationshipTypeService
            .findbyTypesAndTypeName(context, entityTypeService.findByEntityType(context, "Person"),
                                  entityTypeService.findByEntityType(context, "OrgUnit"),
                                  "isOrgUnitOfPerson", "isPersonOfOrgUnit");

        user1 = EPersonBuilder.createEPerson(context)
                              .withNameInMetadata("first", "last")
                              .withEmail("testaze@gmail.com")
                              .withPassword(password)
                              .withLanguage(I18nUtil.getDefaultLocale().getLanguage())
                              .build();

        if (context.getEvents() != null) {
            context.getEvents().clear();
        }

        context.restoreAuthSystemState();
    }

    protected Item getAuthor1() {
        if (author1 == null) {
            author1 = buildLazily(this::buildAuthor1);
        }
        return author1;
    }

    private Item buildAuthor1() {
        return ItemBuilder.createItem(context, col1)
                          .withTitle("Author1")
                          .withIssueDate("2017-10-17")
                          .withAuthor("Smith, Donald")
                          .withPersonIdentifierLastName("Smith")
                          .withPersonIdentifierFirstName("Donald")
                          .withoutEvents().build();
    }

    protected Item getAuthor2() {
        if (author2 == null) {
            author2 = buildLazily(this::buildAuthor2);
        }
        return author2;
    }

    private Item buildAuthor2() {
        return ItemBuilder.createItem(context, col1)
                          .withTitle("Author2")
                          .withIssueDate("2016-02-13")
                          .withAuthor("Smith, Maria")
                          .withPersonIdentifierLastName("Smith")
                          .withPersonIdentifierFirstName("Maria")
                          .withoutEvents().build();
    }

    protected Item getAuthor3() {
        if (author3 == null) {
            author3 = buildLazily(this::buildAuthor3);
        }
        return author3;
    }

    private Item buildAuthor3() {
        return ItemBuilder.createItem(context, col1)
                          .withTitle("Author3")
                          .withIssueDate("2016-02-13")
                          .withPersonIdentifierFirstName("Maybe")
                          .withPersonIdentifierLastName("Maybe")
                          .withoutEvents().build();
    }

    protected Item getPublication1() {
        if (publication1 == null) {
            publication1 = buildLazily(this::buildPublication1);
        }
        return publication1;
    }

    private Item buildPublication1() {
        return ItemBuilder.createItem(context, col2)
                          .withTitle("Publication1")
                          .withAuthor("Testy, TEst")
                          .withIssueDate("2015-01-01")
                          .withoutEvents().build();
    }

    protected Item getPublication2() {
        if (publication2 == null) {
            publication2 = buildLazily(this::buildPublication2);
        }
        return publication2;
    }

    private Item buildPublication2() {
        return ItemBuilder.createItem(context, col2)
                          .withTitle("Publication2")
                          .withAuthor("Testy, TEst")
                          .withIssueDate("2015-01-01")
                          .withoutEvents().build();
    }

    protected Item getOrgUnit1() {
        if (orgUnit1 == null) {
            orgUnit1 = buildLazily(this::buildOrgUnit1);
        }
        return orgUnit1;
    }

    private Item buildOrgUnit1() {
        return ItemBuilder.createItem(context, col3)
                          .withTitle("OrgUnit1")
                          .withAuthor("Testy, TEst")
                          .withIssueDate("2015-01-01")
                          .withoutEvents().build();
    }

    protected Item getOrgUnit2() {
        if (orgUnit2 == null) {
            orgUnit2 = buildLazily(this::buildOrgUnit2);
        }
        return orgUnit2;
    }

    private Item buildOrgUnit2() {
        return ItemBuilder.createItem(context, col3)
                          .withTitle("OrgUnit2")
                          .withAuthor("Testy, TEst")
                          .withIssueDate("2015-01-01")
                          .withoutEvents().build();
    }
    private Item buildLazily(java.util.function.Supplier<Item> supplier) {
        boolean restore = !context.ignoreAuthorization();
        if (restore) {
            context.turnOffAuthorisationSystem();
        }
        int eventsBefore = context.getEvents() == null ? 0 : context.getEvents().size();
        Item item;
        try {
            item = supplier.get();
        } finally {
            if (restore) {
                context.restoreAuthSystemState();
            }
        }
        java.util.LinkedList<org.dspace.event.Event> events = context.getEvents();
        if (events != null) {
            while (events.size() > eventsBefore) {
                events.removeLast();
            }
        }
        try {
            context.commit();
        } catch (java.sql.SQLException e) {
            throw new RuntimeException(e);
        }
        return item;
    }

}
