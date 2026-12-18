/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.app.mediafilter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.Strings;
import org.apache.commons.lang3.tuple.Pair;
import org.dspace.AbstractIntegrationTestWithDatabase;
import org.dspace.app.mediafilter.factory.MediaFilterServiceFactory;
import org.dspace.app.mediafilter.service.MediaFilterService;
import org.dspace.authorize.AuthorizeException;
import org.dspace.builder.BitstreamBuilder;
import org.dspace.builder.BundleBuilder;
import org.dspace.builder.CollectionBuilder;
import org.dspace.builder.CommunityBuilder;
import org.dspace.builder.ItemBuilder;
import org.dspace.content.Bitstream;
import org.dspace.content.BitstreamMetadataUtils;
import org.dspace.content.Bundle;
import org.dspace.content.Collection;
import org.dspace.content.Community;
import org.dspace.content.DSpaceObject;
import org.dspace.content.Item;
import org.dspace.content.MetadataValue;
import org.dspace.content.factory.ContentServiceFactory;
import org.dspace.content.service.BitstreamService;
import org.dspace.content.service.ItemService;
import org.junit.Before;
import org.junit.Test;

/**
 * Tests of {@link MediaFilterScript}.
 *
 * @author Andrea Bollini <andrea.bollini at 4science.com>
 */
public class MediaFilterIT extends AbstractIntegrationTestWithDatabase {

    private ItemService itemService = ContentServiceFactory.getInstance().getItemService();
    private BitstreamService bitstreamService = ContentServiceFactory.getInstance().getBitstreamService();
    protected Community topComm1;
    protected Community topComm2;
    protected Community childComm1_1;
    protected Community childComm1_2;
    protected Collection col1_1;
    protected Collection col1_2;
    protected Collection col1_1_1;
    protected Collection col1_1_2;
    protected Collection col1_2_1;
    protected Collection col1_2_2;
    protected Collection col2_1;
    protected Item item1_1_a;
    protected Item item1_1_b;
    protected Item item1_2_a;
    protected Item item1_2_b;
    protected Item item1_1_1_a;
    protected Item item1_1_1_b;
    protected Item item1_1_2_a;
    protected Item item1_1_2_b;
    protected Item item1_2_1_a;
    protected Item item1_2_1_b;
    protected Item item1_2_2_a;
    protected Item item1_2_2_b;
    protected Item item2_1_a;
    protected Item item2_1_b;

    @Before
    public void setup() throws IOException, SQLException, AuthorizeException {
        context.turnOffAuthorisationSystem();
        topComm1 = CommunityBuilder.createCommunity(context).withName("Parent Community1").build();
        topComm2 = CommunityBuilder.createCommunity(context).withName("Parent Community2").build();
        childComm1_1 = CommunityBuilder.createCommunity(context).withName("Child Community1_1")
                .addParentCommunity(context, topComm1).build();
        childComm1_2 = CommunityBuilder.createCommunity(context).withName("Child Community1_2")
                .addParentCommunity(context, topComm1).build();
        col1_1 = CollectionBuilder.createCollection(context, topComm1).withName("Collection 1_1").build();
        col1_2 = CollectionBuilder.createCollection(context, topComm1).withName("Collection 1_2").build();
        col1_1_1 = CollectionBuilder.createCollection(context, childComm1_1).withName("Collection 1_1_1").build();
        col1_1_2 = CollectionBuilder.createCollection(context, childComm1_1).withName("Collection 1_1_2").build();
        col1_2_1 = CollectionBuilder.createCollection(context, childComm1_2).withName("Collection 1_1_1").build();
        col1_2_2 = CollectionBuilder.createCollection(context, childComm1_2).withName("Collection 1_2").build();
        col2_1 = CollectionBuilder.createCollection(context, topComm2).withName("Collection 2_1").build();

        // Create two items in each collection, one with the test.csv file and one with the test.txt file
        item1_1_a = ItemBuilder.createItem(context, col1_1).withTitle("Item 1_1_a").withIssueDate("2017-10-17").build();
        item1_1_b = ItemBuilder.createItem(context, col1_1).withTitle("Item 1_1_b").withIssueDate("2017-10-17").build();
        item1_1_1_a = ItemBuilder.createItem(context, col1_1_1).withTitle("Item 1_1_1_a").withIssueDate("2017-10-17")
                .build();
        item1_1_1_b = ItemBuilder.createItem(context, col1_1_1).withTitle("Item 1_1_1_b").withIssueDate("2017-10-17")
                .build();
        item1_1_2_a = ItemBuilder.createItem(context, col1_1_2).withTitle("Item 1_1_2_a").withIssueDate("2017-10-17")
                .build();
        item1_1_2_b = ItemBuilder.createItem(context, col1_1_2).withTitle("Item 1_1_2_b").withIssueDate("2017-10-17")
                .build();
        item1_2_a = ItemBuilder.createItem(context, col1_2).withTitle("Item 1_2_a").withIssueDate("2017-10-17").build();
        item1_2_b = ItemBuilder.createItem(context, col1_2).withTitle("Item 1_2_b").withIssueDate("2017-10-17").build();
        item1_2_1_a = ItemBuilder.createItem(context, col1_2_1).withTitle("Item 1_2_1_a").withIssueDate("2017-10-17")
                .build();
        item1_2_1_b = ItemBuilder.createItem(context, col1_2_1).withTitle("Item 1_2_1_b").withIssueDate("2017-10-17")
                .build();
        item1_2_2_a = ItemBuilder.createItem(context, col1_2_2).withTitle("Item 1_2_2_a").withIssueDate("2017-10-17")
                .build();
        item1_2_2_b = ItemBuilder.createItem(context, col1_2_2).withTitle("Item 1_2_2_b").withIssueDate("2017-10-17")
                .build();
        item2_1_a = ItemBuilder.createItem(context, col2_1).withTitle("Item 2_1_a").withIssueDate("2017-10-17").build();
        item2_1_b = ItemBuilder.createItem(context, col2_1).withTitle("Item 2_1_b").withIssueDate("2017-10-17").build();
        addBitstream(item1_1_a, "test.csv");
        addBitstream(item1_1_b, "test.txt");
        addBitstream(item1_2_a, "test.csv");
        addBitstream(item1_2_b, "test.txt");
        addBitstream(item1_1_1_a, "test.csv");
        addBitstream(item1_1_1_b, "test.txt");
        addBitstream(item1_1_2_a, "test.csv");
        addBitstream(item1_1_2_b, "test.txt");
        addBitstream(item1_2_1_a, "test.csv");
        addBitstream(item1_2_1_b, "test.txt");
        addBitstream(item1_2_2_a, "test.csv");
        addBitstream(item1_2_2_b, "test.txt");
        addBitstream(item2_1_a, "test.csv");
        addBitstream(item2_1_b, "test.txt");
        context.restoreAuthSystemState();
    }

    private void addBitstream(Item item, String filename) throws SQLException, AuthorizeException, IOException {
        BitstreamBuilder.createBitstream(context, item, getClass().getResourceAsStream(filename)).withName(filename)
                .guessFormat().build();
    }

    @Test
    public void mediaFilterScriptAllItemsTest() throws Exception {
        performMediaFilterScript(null);
        Iterator<Item> items = itemService.findAll(context);
        while (items.hasNext()) {
            Item item = items.next();
            checkItemHasBeenProcessed(item);
        }
    }

    @Test
    public void mediaFilterScriptIdentifiersTest() throws Exception {
        // process the item 1_1_a and verify that no other items has been processed using the "closer" one
        performMediaFilterScript(item1_1_a);
        checkItemHasBeenProcessed(item1_1_a);
        checkItemHasBeenNotProcessed(item1_1_b);
        // process the collection 1_1_1 and verify that items in another collection has not been processed
        performMediaFilterScript(col1_1_1);
        checkItemHasBeenProcessed(item1_1_1_a);
        checkItemHasBeenProcessed(item1_1_1_b);
        checkItemHasBeenNotProcessed(item1_1_2_a);
        checkItemHasBeenNotProcessed(item1_1_2_b);
        // process a top community with only collections
        performMediaFilterScript(topComm2);
        checkItemHasBeenProcessed(item2_1_a);
        checkItemHasBeenProcessed(item2_1_b);
        // verify that the other items have not been processed yet
        checkItemHasBeenNotProcessed(item1_1_b);
        checkItemHasBeenNotProcessed(item1_2_a);
        checkItemHasBeenNotProcessed(item1_2_b);
        checkItemHasBeenNotProcessed(item1_1_2_a);
        checkItemHasBeenNotProcessed(item1_1_2_b);
        checkItemHasBeenNotProcessed(item1_2_1_a);
        checkItemHasBeenNotProcessed(item1_2_1_b);
        checkItemHasBeenNotProcessed(item1_2_2_a);
        checkItemHasBeenNotProcessed(item1_2_2_b);
        // process a more structured community and verify that all the items at all levels are processed
        performMediaFilterScript(topComm1);
        // items that were already processed should stay processed
        checkItemHasBeenProcessed(item1_1_a);
        checkItemHasBeenProcessed(item1_1_1_a);
        checkItemHasBeenProcessed(item1_1_1_b);
        // residual items should have been processed as well now
        checkItemHasBeenProcessed(item1_1_b);
        checkItemHasBeenProcessed(item1_2_a);
        checkItemHasBeenProcessed(item1_2_b);
        checkItemHasBeenProcessed(item1_1_2_a);
        checkItemHasBeenProcessed(item1_1_2_b);
        checkItemHasBeenProcessed(item1_2_1_a);
        checkItemHasBeenProcessed(item1_2_1_b);
        checkItemHasBeenProcessed(item1_2_2_a);
        checkItemHasBeenProcessed(item1_2_2_b);
    }

    private void checkItemHasBeenNotProcessed(Item item) throws IOException, SQLException, AuthorizeException {
        List<Bundle> textBundles = item.getBundles("TEXT");
        assertTrue("The item " + item.getName() + " should NOT have the TEXT bundle", textBundles.size() == 0);
    }

    private void checkItemHasBeenProcessed(Item item) throws IOException, SQLException, AuthorizeException {
        String expectedFileName = Strings.CS.endsWith(item.getName(), "_a") ? "test.csv.txt" : "test.txt.txt";
        String expectedContent = Strings.CS.endsWith(item.getName(), "_a") ? "data3,3" : "quick brown fox";
        List<Bundle> textBundles = item.getBundles("TEXT");
        assertTrue("The item " + item.getName() + " has NOT the TEXT bundle", textBundles.size() == 1);
        List<Bitstream> bitstreams = textBundles.get(0).getBitstreams();
        assertTrue("The item " + item.getName() + " has NOT exactly 1 bitstream in the TEXT bundle",
                bitstreams.size() == 1);
        assertTrue("The text bitstream in the " + item.getName() + " is NOT named properly [" + expectedFileName + "]",
                Strings.CS.equals(bitstreams.get(0).getName(), expectedFileName));
        assertTrue("The text bitstream in the " + item.getName() + " doesn't contain the proper content ["
                + expectedContent + "]", Strings.CS.contains(getContent(bitstreams.get(0)), expectedContent));
        assertHasMasterMetadata(bitstreams.get(0), getOriginalBitstream(item), item);
    }

    @Test
    public void mediaFilterScriptForceRegeneratesMasterMetadataTest() throws Exception {
        performMediaFilterScript(item1_1_a);
        checkItemHasBeenProcessed(item1_1_a);
        UUID initialDerivativeId = getDerivativeBitstream(item1_1_a).getID();

        performMediaFilterScript(item1_1_a, true);
        checkItemHasBeenProcessed(item1_1_a);
        assertNotEquals("The derivative bitstream should have been regenerated",
                initialDerivativeId, getDerivativeBitstream(item1_1_a).getID());
    }

    @Test
    public void getDerivativeBitstreamsWithMasterMetadataAndNonStandardNameTest() throws Exception {
        Bitstream source = getOriginalBitstream(item1_1_b);
        context.turnOffAuthorisationSystem();
        Bundle textBundle = BundleBuilder.createBundle(context, item1_1_b).withName("TEXT").build();
        Bitstream nonStandardNamedDerivative = BitstreamBuilder.createBitstream(context, textBundle,
                getClass().getResourceAsStream("test.txt"))
                .withName("custom-extracted-text.dat")
                .withMetadata(BitstreamMetadataUtils.METADATA_MASTER_ARRAY[0],
                        BitstreamMetadataUtils.METADATA_MASTER_ARRAY[1],
                        BitstreamMetadataUtils.METADATA_MASTER_ARRAY[2],
                        null, source.getID().toString())
                .build();
        // A standard-named bitstream whose master metadata points to another source must not match.
        BitstreamBuilder.createBitstream(context, textBundle, getClass().getResourceAsStream("test.txt"))
                .withName("test.txt.txt")
                .withMetadata(BitstreamMetadataUtils.METADATA_MASTER_ARRAY[0],
                        BitstreamMetadataUtils.METADATA_MASTER_ARRAY[1],
                        BitstreamMetadataUtils.METADATA_MASTER_ARRAY[2],
                        null, UUID.randomUUID().toString())
                .build();
        context.restoreAuthSystemState();

        FormatFilter filter = new TikaTextExtractionFilter();
        MediaFilterService mediaFilterService = MediaFilterServiceFactory.getInstance().getMediaFilterService();
        List<Bitstream> derivatives = mediaFilterService.getDerivativeBitstreams(item1_1_b, source, filter);
        assertEquals("Only the metadata-linked derivative should be found", 1, derivatives.size());
        assertEquals("The non-standard-named metadata-linked derivative should be found",
                nonStandardNamedDerivative.getID(), derivatives.get(0).getID());

        Pair<List<Bitstream>, Bundle> derivativesAndBundle =
                mediaFilterService.getBitstreamsDerivedFromFilter(item1_1_b, source, filter);
        assertEquals(1, derivativesAndBundle.getLeft().size());
        assertEquals(nonStandardNamedDerivative.getID(), derivativesAndBundle.getLeft().get(0).getID());
        assertEquals(textBundle.getID(), derivativesAndBundle.getRight().getID());
    }

    @Test
    public void getDerivativeBitstreamsWithoutMasterMetadataFallsBackToFilenameTest() throws Exception {
        Bitstream source = getOriginalBitstream(item1_1_b);
        context.turnOffAuthorisationSystem();
        Bundle textBundle = BundleBuilder.createBundle(context, item1_1_b).withName("TEXT").build();
        Bitstream matchingDerivative = BitstreamBuilder.createBitstream(context, textBundle,
                getClass().getResourceAsStream("test.txt"))
                .withName("test.txt.txt")
                .build();
        Bitstream nonMatchingDerivative = BitstreamBuilder.createBitstream(context, textBundle,
                getClass().getResourceAsStream("test.txt"))
                .withName("different-name.txt")
                .build();
        context.restoreAuthSystemState();

        FormatFilter filter = new TikaTextExtractionFilter();
        MediaFilterService mediaFilterService = MediaFilterServiceFactory.getInstance().getMediaFilterService();
        List<Bitstream> derivatives = mediaFilterService.getDerivativeBitstreams(item1_1_b, source, filter);
        assertEquals("Only the filename-matching derivative should be found", 1, derivatives.size());
        assertEquals("The filename-matching derivative should be found",
                matchingDerivative.getID(), derivatives.get(0).getID());

        Pair<List<Bitstream>, Bundle> derivativesAndBundle =
                mediaFilterService.getBitstreamsDerivedFromFilter(item1_1_b, source, filter);
        assertEquals(1, derivativesAndBundle.getLeft().size());
        assertEquals(matchingDerivative.getID(), derivativesAndBundle.getLeft().get(0).getID());
        assertEquals(textBundle.getID(), derivativesAndBundle.getRight().getID());
        assertTrue("The non-matching derivative should not be returned",
                derivatives.stream().noneMatch(b -> b.getID().equals(nonMatchingDerivative.getID())));
    }

    private Bitstream getOriginalBitstream(Item item) throws SQLException {
        List<Bundle> originalBundles = item.getBundles("ORIGINAL");
        assertEquals("The item " + item.getName() + " should have exactly one ORIGINAL bundle",
                1, originalBundles.size());
        List<Bitstream> bitstreams = originalBundles.get(0).getBitstreams();
        assertEquals("The item " + item.getName() + " should have exactly one original bitstream",
                1, bitstreams.size());
        return bitstreams.get(0);
    }

    private Bitstream getDerivativeBitstream(Item item) throws SQLException {
        List<Bundle> textBundles = item.getBundles("TEXT");
        assertEquals("The item " + item.getName() + " should have exactly one TEXT bundle",
                1, textBundles.size());
        List<Bitstream> bitstreams = textBundles.get(0).getBitstreams();
        assertEquals("The item " + item.getName() + " should have exactly one derivative bitstream",
                1, bitstreams.size());
        return bitstreams.get(0);
    }

    private void assertHasMasterMetadata(Bitstream derivative, Bitstream original, Item item) throws SQLException {
        List<MetadataValue> masterMetadata = bitstreamService.getMetadata(derivative,
                BitstreamMetadataUtils.METADATA_MASTER_ARRAY[0],
                BitstreamMetadataUtils.METADATA_MASTER_ARRAY[1],
                BitstreamMetadataUtils.METADATA_MASTER_ARRAY[2], null);
        assertEquals("The derivative bitstream in the " + item.getName()
                + " should have exactly one bitstream.master value", 1, masterMetadata.size());
        assertEquals("The bitstream.master of the derivative bitstream in the " + item.getName()
                + " should be the original bitstream UUID",
                original.getID().toString(), masterMetadata.get(0).getValue());
    }

    private CharSequence getContent(Bitstream bitstream) throws IOException, SQLException, AuthorizeException {
        // TEXT bundles are now expected to be admin-only, and this test does not care about authZ
        context.turnOffAuthorisationSystem();
        try (InputStream input = bitstreamService.retrieve(context, bitstream)) {
            return IOUtils.toString(input, StandardCharsets.UTF_8);
        } finally {
            context.restoreAuthSystemState();
        }
    }

    private void performMediaFilterScript(DSpaceObject dso) throws Exception {
        performMediaFilterScript(dso, false);
    }

    private void performMediaFilterScript(DSpaceObject dso, boolean force) throws Exception {
        if (dso != null && force) {
            runDSpaceScript("filter-media", "-i", dso.getHandle(), "-f");
        } else if (dso != null) {
            runDSpaceScript("filter-media", "-i", dso.getHandle());
        } else if (force) {
            runDSpaceScript("filter-media", "-f");
        } else {
            runDSpaceScript("filter-media");
        }
        // reload our items to see the changes
        item1_1_a = context.reloadEntity(item1_1_a);
        item1_1_b = context.reloadEntity(item1_1_b);
        item1_2_a = context.reloadEntity(item1_2_a);
        item1_2_b = context.reloadEntity(item1_2_b);
        item1_1_1_a = context.reloadEntity(item1_1_1_a);
        item1_1_1_b = context.reloadEntity(item1_1_1_b);
        item1_1_2_a = context.reloadEntity(item1_1_2_a);
        item1_1_2_b = context.reloadEntity(item1_1_2_b);
        item1_2_1_a = context.reloadEntity(item1_2_1_a);
        item1_2_1_b = context.reloadEntity(item1_2_1_b);
        item1_2_2_a = context.reloadEntity(item1_2_2_a);
        item1_2_2_b = context.reloadEntity(item1_2_2_b);
        item2_1_a = context.reloadEntity(item2_1_a);
        item2_1_b = context.reloadEntity(item2_1_b);

    }
}
