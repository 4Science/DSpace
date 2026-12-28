/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.discovery;

import java.io.IOException;
import java.sql.SQLException;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import org.apache.solr.client.solrj.SolrServerException;
import org.apache.solr.client.solrj.response.QueryResponse;
import org.dspace.app.metrics.CrisMetrics;
import org.dspace.content.Item;
import org.dspace.core.Context;

/**
 * Interface used for indexing IndexableObject into discovery
 *
 * @author Kevin Van de Velde (kevin at atmire dot com)
 * @author Mark Diggory (markd at atmire dot com)
 * @author Ben Bosman (ben at atmire dot com)
 */
public interface IndexingService {

    void indexContent(Context context, IndexableObject dso)
        throws SQLException;

    void indexContent(Context context, IndexableObject dso,
                      boolean force) throws SQLException;

    void indexContent(Context context, IndexableObject dso,
                      boolean force, boolean commit) throws SQLException, SearchServiceException;

    /**
     * Index a given DSO
     * @param context   The DSpace Context
     * @param dso       The DSpace Object to index
     * @param force     Force update even if not stale
     * @param commit    Commit the changes
     * @param preDb     Add a "preDB" status to the index (only applicable to Items)
     */
    void indexContent(Context context, IndexableObject dso,
                      boolean force, boolean commit, boolean preDb) throws SQLException, SearchServiceException;

    /**
     * Index a batch of DSpace Objects, sending their documents to Solr in bulk.
     * The implementation may keep the previous single-object behavior as fallback.
     *
     * @param context The DSpace Context
     * @param dsos    The DSpace Objects to index
     * @param force   Force update even if not stale
     * @param preDb   Add a "preDB" status to the index (only applicable to Items)
     */
    default void indexContents(Context context, Collection<? extends IndexableObject> dsos,
                               boolean force, boolean preDb) throws SQLException, SearchServiceException {
        for (IndexableObject dso : dsos) {
            indexContent(context, dso, force, false, preDb);
        }
    }

    void unIndexContent(Context context, IndexableObject dso)
        throws SQLException, IOException;

    void unIndexContent(Context context, IndexableObject dso, boolean commit)
        throws SQLException, IOException;

    void unIndexContent(Context context, String uniqueSearchID)
        throws IOException;

    void unIndexContent(Context context, String uniqueSearchID, boolean commit)
        throws IOException;

    /**
     * Remove a batch of unique search IDs from the Solr index in bulk.
     *
     * @param context         The DSpace Context
     * @param uniqueSearchIDs The unique index IDs to remove
     * @throws IOException if IO error
     */
    default void unIndexContents(Context context, Collection<String> uniqueSearchIDs)
        throws IOException {
        for (String uniqueSearchID : uniqueSearchIDs) {
            unIndexContent(context, uniqueSearchID, false);
        }
    }

    void reIndexContent(Context context, IndexableObject dso)
        throws SQLException, IOException;

    void createIndex(Context context) throws SQLException, IOException;

    void updateIndex(Context context);

    void updateIndex(Context context, boolean force);

    void updateIndex(Context context, boolean force, String type);

    void cleanIndex() throws IOException, SQLException, SearchServiceException;

    void deleteIndex();

    void commit() throws SearchServiceException;

    /**
     * Enable or disable batch (deferred) commit mode. While enabled, calls to
     * {@link #commit()} only mark the index as dirty instead of flushing to Solr.
     * Pending changes are flushed by {@link #flushBatch()} or automatically before
     * any search query.
     *
     * @param batchMode true to defer commits, false to commit immediately
     */
    default void setBatchMode(boolean batchMode) {
    }

    /**
     * Flush any pending changes accumulated while batch mode was enabled.
     *
     * @throws SearchServiceException if the Solr commit fails
     */
    default void flushBatch() throws SearchServiceException {
    }

    /**
     * Discard pending batch changes without flushing them to Solr.
     */
    default void discardPendingCommit() {
    }

    void optimize() throws SearchServiceException;

    void buildSpellCheck() throws SearchServiceException, IOException;

    void updateMetrics(Context context, CrisMetrics metric);

    public QueryResponse retriveSolrDocByUniqueID(String uniqueID);

    void updateRelationForItem(String itemId, String relationLabel, List<String> relatedItems);

    /**
     * Atomically update the index of a single field for an object
     * @param context       The DSpace context
     * @param uniqueIndexId The unique index ID of the object to update the index for
     * @param field         The field to update
     * @param fieldModifier The modifiers for the field to update. More information on how to atomically update a solr
     *                      field using a field modifier can be found here: https://yonik.com/solr/atomic-updates/
     */
    void atomicUpdate(Context context, String uniqueIndexId, String field, Map<String,Object> fieldModifier)
            throws SolrServerException, IOException;

    void updateLastPublicationImport(Context context, Item item, String serviceName, String lastImport);
}
