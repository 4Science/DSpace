/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.curate;

import java.io.IOException;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.dspace.app.util.factory.UtilServiceFactory;
import org.dspace.app.util.service.DSpaceObjectUtils;
import org.dspace.authorize.AuthorizeException;
import org.dspace.content.DCDate;
import org.dspace.content.DSpaceObject;
import org.dspace.content.Item;
import org.dspace.content.MetadataValue;
import org.dspace.content.factory.ContentServiceFactory;
import org.dspace.content.service.CommunityService;
import org.dspace.content.service.ItemService;
import org.dspace.core.Constants;
import org.dspace.core.Context;
import org.dspace.discovery.DiscoverQuery;
import org.dspace.discovery.DiscoverResult;
import org.dspace.discovery.IndexableObject;
import org.dspace.discovery.SearchService;
import org.dspace.discovery.SearchServiceException;
import org.dspace.discovery.SearchUtils;
import org.dspace.discovery.indexobject.IndexableItem;
import org.dspace.handle.factory.HandleServiceFactory;
import org.dspace.handle.service.HandleService;
import org.dspace.services.ConfigurationService;
import org.dspace.services.factory.DSpaceServicesFactory;

/**
 * AbstractCurationTask encapsulates a few common patterns of task use,
 * resources, and convenience methods.
 *
 * @author richardrodgers
 */
public abstract class AbstractCurationTask implements CurationTask {
    // invoking curator
    protected Curator curator = null;
    // curator-assigned taskId
    protected String taskId = null;
    protected CommunityService communityService;
    protected ItemService itemService;
    protected HandleService handleService;
    protected ConfigurationService configurationService;
    protected DSpaceObjectUtils dspaceObjectUtils;
    private static final Logger log = LogManager.getLogger();
    protected SearchService searchService;
    protected int batchSize;

    private void addOrUpdateProcessMetadata(Context context, Item item) throws SQLException {
        List<MetadataValue> existingProcesses = itemService.getMetadata(item, "cris", "curation", "process", Item.ANY);

        // Check if processName already exists
        boolean alreadyExists = existingProcesses.stream()
                                                 .anyMatch(md -> md.getValue().equalsIgnoreCase(taskId));

        if (!alreadyExists) {
            itemService.addMetadata(context, item, "cris", "curation", "process", null, taskId);
        }
    }

    private void appendHistoryMetadata(Context context, Item item) throws SQLException {

        String now = DCDate.getCurrent().toString();

        String newEntry = "Executed " + taskId + " on " + now;

        List<MetadataValue> existing = itemService.getMetadata(item, "cris", "curation", "history", Item.ANY);

        String combinedValue;
        if (existing.isEmpty()) {
            combinedValue = newEntry;
        } else {
            // Assume only one value exists and we want to append to it
            String currentValue = existing.get(0).getValue();
            combinedValue = currentValue + "\n" + newEntry;
        }

        // Remove old metadata
        itemService.clearMetadata(context, item, "cris", "curation", "history", Item.ANY);

        // Add the new combined value
        itemService.addMetadata(context, item, "cris", "curation", "history", null, combinedValue);
    }

    protected boolean isSuccessfullyExecuted(Item dso) {
        return true;
    }

    private void setExecutionMetadata(Item item, boolean processed) throws SQLException, AuthorizeException {

        Context context = Curator.curationContext();

        // 1. Add or update cris.curation.process metadata (repetitive)
        // The marker is only written when the task really succeeded, otherwise a
        // later run would skip the item unless --force is passed
        if (processed && isSuccessfullyExecuted(item)) {
            addOrUpdateProcessMetadata(context, item);
        }

        // 2. Append to cris.curation.history metadata
        appendHistoryMetadata(context, item);

        // Commit changes
        itemService.update(context, item);
    }

    @Override
    public void init(Curator curator, String taskId) throws IOException {
        this.curator = curator;
        this.taskId = taskId;
        communityService = ContentServiceFactory.getInstance().getCommunityService();
        itemService = ContentServiceFactory.getInstance().getItemService();
        handleService = HandleServiceFactory.getInstance().getHandleService();
        configurationService = DSpaceServicesFactory.getInstance().getConfigurationService();
        dspaceObjectUtils = UtilServiceFactory.getInstance().getDSpaceObjectUtils();
        searchService = SearchUtils.getSearchService();
        batchSize = configurationService.getIntProperty("curation.task.batchsize", 100);
    }

    @Override
    public abstract int perform(DSpaceObject dso) throws IOException;

    /**
     * Distributes a task through a DSpace container - a convenience method
     * for tasks declaring the <code>@Distributive</code> property.
     * <P>
     * Only the <b>items</b> contained in the given DSO are visited: the method
     * queries the search index for the items of a Community, Collection or Site
     * and invokes <code>performItem()</code> on each of them, skipping the ones
     * already carrying the <code>cris.curation.process</code> marker for this
     * task (unless the curator runs with <code>--force</code>).
     * <P>
     * The container itself is never passed to <code>performObject()</code>, and
     * sub-communities/collections are reached only through the items they
     * contain. A task that must act on a Community or Collection has to do it in
     * its own <code>perform()</code>, before calling <code>distribute()</code>.
     * <P>
     * Items missing from the search index are not seen, so a stale index means
     * an incomplete run.
     *
     * @param dso current DSpaceObject
     * @throws IOException if IO error
     */
    protected void distribute(DSpaceObject dso) throws IOException {
        try {
            Context ctx = Curator.curationContext();
            int type = dso.getType();
            curator.logInfo(String.format("Curation task %s using batch size of %d", this.taskId, batchSize));

            UUID lastProcessedId = null;
            List<IndexableObject> indexables = findItems(ctx, dso, type, lastProcessedId);

            if (indexables.isEmpty()) {
                StringBuilder sb = new StringBuilder(
                    String.format("Curation task %s didn't found any item to process!", this.taskId)
                );
                if (!curator.isForce()) {
                    sb.append(
                        String.format(
                            "Try to re-run the %s task with --force option",
                            this.taskId)
                    );
                }
                curator.logInfo(sb.toString());
                return;
            }

            while (!indexables.isEmpty()) {

                curator.logInfo(
                    String.format(
                        "Curation task %s found %d processable items",
                        this.taskId,
                        indexables.size()
                    )
                );

                for (IndexableObject idxObj : indexables) {
                    if (idxObj instanceof IndexableItem) {
                        Item item = ((IndexableItem) idxObj).getIndexedObject();
                        if (item != null) {
                            boolean processed = false;
                            try {
                                performObject(item);
                                processed = true;
                            } catch (Exception e) {
                                String msg = "Unable to process item with handle=" + item.getHandle()
                                    + " and uuid=" + item.getID();
                                setResult(msg);
                                curator.logError(msg, e);
                            }
                            try {
                                setExecutionMetadata(item, processed);
                            } catch (Exception e) {
                                String msg = "Unable to set metadata for item with handle=" + item.getHandle()
                                    + " and uuid=" + item.getID();
                                setResult(msg);
                                curator.logError(msg, e);
                            }
                            lastProcessedId = item.getID();
                        }
                    }
                }

                // commit batched changes, but only when each object is its own transaction:
                // a CURATION scope is committed once at the end by Curator.curate(), while an
                // OPEN scope belongs to the caller and must not be committed here
                if (Curator.TxScope.OBJECT.equals(curator.getTransactionScope())) {
                    ctx.commit();
                }

                // fetch items!
                indexables = findItems(ctx, dso, type, lastProcessedId);
            }
        } catch (SQLException | SearchServiceException e) {
            throw new IOException("Error distributing task [" + taskId + "] for object " + dso.getHandle(), e);
        }
    }

    private List<IndexableObject> findItems(
        Context ctx, DSpaceObject dso, int type, UUID lastProcessedId
    ) throws SearchServiceException {
        DiscoverQuery query = new DiscoverQuery();
        query.setMaxResults(batchSize);
        query.setSortField("search.resourceid", DiscoverQuery.SORT_ORDER.asc);

        // Only query for items
        query.addFilterQueries("search.resourcetype:Item");

        // Add location filter based on object type
        switch (type) {
            case Constants.ITEM:
                query.addFilterQueries("search.resourceid:" + dso.getID());
                break;
            case Constants.COLLECTION:
                query.addFilterQueries("location.coll:" + dso.getID());
                query.addFilterQueries("-withdrawn:true AND -discoverable:false");
                break;
            case Constants.COMMUNITY:
                query.addFilterQueries("location.comm:" + dso.getID());
                query.addFilterQueries("-withdrawn:true AND -discoverable:false");
                break;
            case Constants.SITE:
                // No additional filter needed: all items
                break;
            default:
                break;
        }

        if (curator.getModifiedSinceDays() > 0) {
            query.addFilterQueries("lastModified_dt:[NOW-" + curator.getModifiedSinceDays() + "DAYS/DAY TO *]");
        }

        if (!curator.isForce()) {
            // Exclude items already processed by this curation task
            query.addFilterQueries("-cris.curation.process:" + taskId);
        }

        if (lastProcessedId != null) {
            // Simulate cursor by skipping all IDs <= lastProcessedId
            query.addFilterQueries("search.resourceid:{" + lastProcessedId + " TO *]");
        }

        DiscoverResult result = searchService.search(ctx, query);
        return result.getIndexableObjects();
    }


    /**
     * Performs task upon a single DSpaceObject. Used in conjunction with the
     * <code>distribute</code> method to run a single task across multiple DSpaceObjects.
     * <P>
     * By default, this method just wraps a call to <code>performItem</code>
     * for each Item Object.
     * <P>
     * You should override this method if you want to use
     * <code>distribute</code> to run your task across multiple DSpace Objects.
     * <P>
     * Either this method or <code>performItem</code> should be overridden if
     * <code>distribute</code> method is used.
     *
     * @param dso the DSpaceObject
     * @throws SQLException if database error
     * @throws IOException  if IO error
     */
    protected void performObject(DSpaceObject dso) throws SQLException, IOException {
        // By default this method only performs tasks on Items
        // (You should override this method if you want to perform task on all objects)
        if (dso.getType() == Constants.ITEM) {
            Item item = (Item) dso;
            performItem(item);
        }

        //no-op for all other types of DSpace Objects
    }

    /**
     * Performs task upon a single DSpace Item. Used in conjunction with the
     * <code>distribute</code> method to run a single task across multiple Items.
     * <P>
     * You should override this method if you want to use
     * <code>distribute</code> to run your task across multiple DSpace Items.
     * <P>
     * Either this method or <code>performObject</code> should be overridden if
     * <code>distribute</code> method is used.
     *
     * @param item the DSpace Item
     * @throws SQLException if database error
     * @throws IOException  if IO error
     */
    protected void performItem(Item item) throws SQLException, IOException {
        // no-op - override when using 'distribute' method
    }

    @Override
    public int perform(Context ctx, String id) throws IOException {
        DSpaceObject dso = null;
        try {
            dso = dspaceObjectUtils.findDSpaceObject(ctx, id);
        } catch (SQLException sqlE) {
            throw new IOException(sqlE.getMessage(), sqlE);
        }
        return (dso != null) ? perform(dso) : Curator.CURATE_FAIL;
    }

    /**
     * Sends message to the reporting stream
     *
     * @param message the message to stream
     */
    protected void report(String message) {
        curator.report(message);
    }

    /**
     * Assigns the result of the task performance
     *
     * @param result the result string
     */
    protected void setResult(String result) {
        String current = curator.getResult(taskId);
        if (StringUtils.isNotBlank(current)) {
            curator.setResult(taskId, current + System.lineSeparator() + result);
        } else {
            curator.setResult(taskId, result);
        }
    }


    /**
     * Returns task configuration property value for passed name, else
     * <code>null</code> if no properties defined or no value for passed key.
     * If a taskID/Name is specified, prepend it on the configuration name.
     *
     * @param name the property name
     * @return value
     * the property value, or null
     */
    protected String taskProperty(String name) {
        String parameter = curator.getRunParameter(name);
        if (null != parameter) {
            return parameter;
        } else if (StringUtils.isNotBlank(taskId)) {
            return configurationService.getProperty(taskId + "." + name);
        } else {
            return configurationService.getProperty(name);
        }
    }

    /**
     * Returns task configuration integer property value for passed name, else
     * passed default value if no properties defined or no value for passed key.
     * If a taskID/Name is specified, prepend it on the configuration name.
     *
     * @param name         the property name
     * @param defaultValue value
     *                     the default value
     * @return value
     * the property value, or default value
     */
    protected int taskIntProperty(String name, int defaultValue) {
        String parameter = curator.getRunParameter(name);
        if (null != parameter) {
            return Integer.valueOf(parameter);
        } else if (StringUtils.isNotBlank(taskId)) {
            return configurationService.getIntProperty(taskId + "." + name, defaultValue);
        } else {
            return configurationService.getIntProperty(name, defaultValue);
        }
    }

    /**
     * Returns task configuration long property value for passed name, else
     * passed default value if no properties defined or no value for passed key.
     * If a taskID/Name is specified, prepend it on the configuration name.
     *
     * @param name         the property name
     * @param defaultValue value
     *                     the default value
     * @return value
     * the property value, or default
     */
    protected long taskLongProperty(String name, long defaultValue) {
        String parameter = curator.getRunParameter(name);
        if (null != parameter) {
            return Long.valueOf(parameter);
        } else if (StringUtils.isNotBlank(taskId)) {
            return configurationService.getLongProperty(taskId + "." + name, defaultValue);
        } else {
            return configurationService.getLongProperty(name, defaultValue);
        }
    }

    /**
     * Returns task configuration boolean property value for passed name, else
     * passed default value if no properties defined or no value for passed key.
     * If a taskID/Name is specified, prepend it on the configuration name.
     *
     * @param name         the property name
     * @param defaultValue value
     *                     the default value
     * @return value
     * the property value, or default
     */
    protected boolean taskBooleanProperty(String name, boolean defaultValue) {
        String parameter = curator.getRunParameter(name);
        if (null != parameter) {
            return Boolean.valueOf(parameter);
        } else if (StringUtils.isNotBlank(taskId)) {
            return configurationService.getBooleanProperty(taskId + "." + name, defaultValue);
        } else {
            return configurationService.getBooleanProperty(name, defaultValue);
        }
    }

    /**
     * Returns task configuration Array property value for passed name, else
     * <code>null</code> if no properties defined or no value for passed key.
     * If a taskID/Name is specified, prepend it on the configuration name.
     *
     * @param name the property name
     * @return value
     * the property value, or null
     */
    protected String[] taskArrayProperty(String name) {
        String parameter = curator.getRunParameter(name);
        if (null != parameter) {
            return new String[] {parameter};
        } else if (StringUtils.isNotBlank(taskId)) {
            return configurationService.getArrayProperty(taskId + "." + name);
        } else {
            return configurationService.getArrayProperty(name);
        }
    }
}
