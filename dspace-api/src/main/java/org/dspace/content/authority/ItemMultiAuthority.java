/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.content.authority;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.apache.solr.common.SolrDocumentList;
import org.dspace.content.authority.service.ItemAuthorityService;
import org.dspace.util.ItemAuthorityUtils;

/**
 * Authority that proposes the same item once for each value of a configured metadata, so that every
 * entry carries a different value as extra information and selecting one fills in that value too.
 * Which metadata is expanded comes from the {@code ItemAuthorityExtraMetadataGenerator} beans
 * configured for this authority name.
 *
 * @author Mykhaylo Boychuk (mykhaylo.boychuk@4science.com)
 */
public class ItemMultiAuthority extends ItemAuthority {

    /**
     * Builds one choice per "extra" value of the item, instead of a single choice per item:
     * this is the whole point of this authority.
     */
    @Override
    protected List<Choice> getChoiceListFromQueryResults(SolrDocumentList results,
                                                         String searchTitle,
                                                         boolean onlyExactMatches) {
        return results.stream()
                      .map(doc -> ItemAuthorityUtils.buildAggregateByExtra(getPluginInstanceName(), doc))
                      .flatMap(l -> l.stream())
                      .collect(Collectors.toList());
    }

    /**
     * Several choices may point to the same item, so the per-choice heuristic of the parent does not
     * apply here.
     */
    @Override
    protected int getConfidenceForChoices(ItemAuthorityService itemAuthorityService, Choice[] choices) {
        return Choices.CF_AMBIGUOUS;
    }

    @Override
    public Choices getBestMatch(String text, String locale) {
        return getMatches(text, 0, 2, locale);
    }

    @Override
    public Map<String, String> getExternalSource() {
        return Map.of();
    }

}
