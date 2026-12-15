/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.app.rest.matcher;

import static com.jayway.jsonpath.matchers.JsonPathMatchers.hasJsonPath;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.is;

import java.util.Map;

import org.dspace.content.Item;
import org.hamcrest.Matcher;

/**
 * Utility class to construct a Matcher for ItemAuthority
 *
 * @author Mykhaylo Boychuk (4Science.it)
 */
public class ItemAuthorityMatcher {

    private ItemAuthorityMatcher() {
    }

    public static Matcher<? super Object> matchItemAuthorityProperties(String authority, String display, String value,
                                                                       String type) {
        return allOf(
            hasJsonPath("$.authority", is(authority)),
            hasJsonPath("$.display", is(display)),
            hasJsonPath("$.value", is(value)),
            hasJsonPath("$.type", is(type))
        );
    }

    public static Matcher<? super Object> matchItemAuthorityWithOtherInformations(String authority, String display,
                                                                                  String value, String type,
                                                                                  String otherInfMetadata,
                                                                                  String metadataValue) {
        return allOf(
            hasJsonPath("$.authority", is(authority)),
            hasJsonPath("$.display", is(display)),
            hasJsonPath("$.value", is(value)),
            hasJsonPath("$.type", is(type)),
            hasJsonPath("$.otherInformation", aMapWithSize(2)),
            hasJsonPath("$.otherInformation['" + otherInfMetadata + "']", is(metadataValue)),
            hasJsonPath("$.otherInformation['" + "data-" + otherInfMetadata + "']", is(metadataValue))
        );
    }

    public static Matcher<? super Object> matchItemAuthorityWithOtherInformations(String authority, String display,
                                                                                  String value, String type,
                                                                                  String otherInfMetadata,
                                                                                  String metadataValue, String source) {
        return allOf(
            hasJsonPath("$.authority", is(authority)),
            hasJsonPath("$.display", is(display)),
            hasJsonPath("$.value", is(value)),
            hasJsonPath("$.type", is(type)),
            hasJsonPath("$.source", is(source)),
            hasJsonPath("$.otherInformation", aMapWithSize(2)),
            hasJsonPath("$.otherInformation['" + otherInfMetadata + "']", is(metadataValue)),
            hasJsonPath("$.otherInformation['" + "data-" + otherInfMetadata + "']", is(metadataValue))
        );
    }

    public static Matcher<? super Object> matchItemAuthorityWithOtherInformations(
        String authority,
        String display,
        String value,
        String type,
        Map<String, String> otherInformation
    ) {
        return allOf(
            hasJsonPath("$.authority", is(authority)),
            hasJsonPath("$.display", is(display)),
            hasJsonPath("$.value", is(value)),
            hasJsonPath("$.type", is(type)),
            hasJsonPath("$.otherInformation", is(otherInformation))
        );
    }

    /**
     * Matcher for an entry of an item based lookup, whose value is always the item name.
     *
     * @param item             the item the entry points to
     * @param display          the label shown to the submitter
     * @param otherInformation the extra metadata attached to the entry
     * @return the matcher
     */
    public static Matcher<? super Object> matchItemAuthorityEntry(Item item, String display,
                                                                  Map<String, String> otherInformation) {
        return matchItemAuthorityWithOtherInformations(item.getID().toString(), display, item.getName(),
            "vocabularyEntry", otherInformation);
    }

    /**
     * The extra metadata that the author affiliation generator attaches to an entry.
     *
     * @param orgUnit the affiliation the entry refers to
     * @return the expected otherInformation map
     */
    public static Map<String, String> authorAffiliationExtras(Item orgUnit) {
        String affiliation = orgUnit.getName() + "::" + orgUnit.getID();
        return Map.of("oairecerif_author_affiliation", affiliation,
                      "data-oairecerif_author_affiliation", affiliation);
    }

    /**
     * The extra metadata that the ORCID generator attaches to an entry.
     *
     * @param orcid the ORCID of the person the entry refers to
     * @return the expected otherInformation map
     */
    public static Map<String, String> orcidExtras(String orcid) {
        return Map.of("person_identifier_orcid", orcid,
                      "data-person_identifier_orcid", orcid);
    }

    public static Matcher<? super Object> matchItemAuthorityWithOtherInformations(String authority, String display,
                                                                                  String value, String type,
                                                                                  Map<String, String> otherInformation,
                                                                                  String source) {
        return allOf(
            hasJsonPath("$.authority", is(authority)),
            hasJsonPath("$.display", is(display)),
            hasJsonPath("$.value", is(value)),
            hasJsonPath("$.type", is(type)),
            hasJsonPath("$.otherInformation", is(otherInformation)),
            hasJsonPath("$.source", is(source))
        );
    }

    public static Matcher<? super Object> matchItemAuthorityWithTwoMetadataInOtherInformations(
        String authority,
        String display,
        String value,
        String type,
        String firstOtherMetadata,
        String firstOtherValue,
        String secondOtherMetadata,
        String secondOtherValue,
        String source
    ) {
        return allOf(
            hasJsonPath("$.authority", is(authority)),
            hasJsonPath("$.display", is(display)),
            hasJsonPath("$.value", is(value)),
            hasJsonPath("$.type", is(type)),
            hasJsonPath("$.source", is(source)),
            hasJsonPath("$.otherInformation", aMapWithSize(2)),
            allOf(
                hasJsonPath("$.otherInformation." + firstOtherMetadata, is(firstOtherValue)),
                hasJsonPath("$.otherInformation." + secondOtherMetadata, is(secondOtherValue))
            )
        );
    }

    public static Matcher<? super Object> matchItemAuthorityWithTwoMetadataInOtherInformations(
        String authority,
        String display,
        String value,
        String type,
        Map<String, String> orcidAndAffiliation
    ) {

        return allOf(
            hasJsonPath("$.authority", is(authority)),
            hasJsonPath("$.display", is(display)),
            hasJsonPath("$.value", is(value)),
            hasJsonPath("$.type", is(type)),
            hasJsonPath("$.otherInformation", aMapWithSize(4)),
            allOf(
                hasJsonPath("$.otherInformation", is(orcidAndAffiliation))
            )
        );
    }
}
