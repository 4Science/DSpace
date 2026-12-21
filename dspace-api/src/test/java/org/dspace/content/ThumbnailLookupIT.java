/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.content;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import org.dspace.AbstractIntegrationTestWithDatabase;
import org.dspace.builder.BitstreamBuilder;
import org.dspace.builder.CollectionBuilder;
import org.dspace.builder.CommunityBuilder;
import org.dspace.builder.ItemBuilder;
import org.dspace.content.factory.ContentServiceFactory;
import org.dspace.content.service.BitstreamService;
import org.dspace.content.service.BundleService;
import org.dspace.content.service.ItemService;
import org.junit.Before;
import org.junit.Test;

/**
 * Integration tests for thumbnail lookup through {@code bitstream.master}.
 */
public class ThumbnailLookupIT extends AbstractIntegrationTestWithDatabase {

    private final ItemService itemService = ContentServiceFactory.getInstance().getItemService();
    private final BitstreamService bitstreamService = ContentServiceFactory.getInstance().getBitstreamService();
    private final BundleService bundleService = ContentServiceFactory.getInstance().getBundleService();

    private Community community;
    private Collection collection;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        context.turnOffAuthorisationSystem();
        community = CommunityBuilder.createCommunity(context).build();
        collection = CollectionBuilder.createCollection(context, community).withEntityType("Publication").build();
        context.restoreAuthSystemState();
    }

    @Test
    public void bitstreamThumbnailResolvedFromMasterMetadataWithNonStandardName() throws Exception {
        context.turnOffAuthorisationSystem();
        Item item = createItem("Item");
        Bitstream original = createBitstream(item, "ORIGINAL", "document.pdf");
        Bitstream thumbnail = createBitstream(item, "THUMBNAIL", ".preview.jpg");
        setMasterMetadata(thumbnail, original);
        context.restoreAuthSystemState();

        Bitstream result = bitstreamService.getThumbnail(context, original);

        assertNotNull("The thumbnail should be resolved through bitstream.master metadata", result);
        assertEquals(thumbnail.getID(), result.getID());
    }

    @Test
    public void bitstreamThumbnailFallsBackToFileNameWithoutMasterMetadata() throws Exception {
        context.turnOffAuthorisationSystem();
        Item item = createItem("Item");
        Bitstream original = createBitstream(item, "ORIGINAL", "document.pdf");
        Bitstream thumbnail = createBitstream(item, "THUMBNAIL", "document.pdf.jpg");
        context.restoreAuthSystemState();

        Bitstream result = bitstreamService.getThumbnail(context, original);

        assertNotNull("The thumbnail should be resolved through the legacy file name match", result);
        assertEquals(thumbnail.getID(), result.getID());
    }

    @Test
    public void bitstreamThumbnailFirstMatchWinsWhenLegacyNameComesBeforeMasterLink() throws Exception {
        context.turnOffAuthorisationSystem();
        Item item = createItem("Item");
        Bitstream original = createBitstream(item, "ORIGINAL", "document.pdf");
        Bitstream legacyThumbnail = createBitstream(item, "THUMBNAIL", "document.pdf.jpg");
        Bitstream metadataThumbnail = createBitstream(item, "THUMBNAIL", ".preview.jpg");
        setMasterMetadata(metadataThumbnail, original);
        context.restoreAuthSystemState();

        Bitstream result = bitstreamService.getThumbnail(context, original);

        assertNotNull("A thumbnail should be resolved", result);
        assertEquals(legacyThumbnail.getID(), result.getID());
    }

    @Test
    public void bitstreamThumbnailFirstMatchWinsWhenMasterLinkComesBeforeLegacyName() throws Exception {
        context.turnOffAuthorisationSystem();
        Item item = createItem("Item");
        Bitstream original = createBitstream(item, "ORIGINAL", "document.pdf");
        Bitstream metadataThumbnail = createBitstream(item, "THUMBNAIL", ".preview.jpg");
        setMasterMetadata(metadataThumbnail, original);
        createBitstream(item, "THUMBNAIL", "document.pdf.jpg");
        context.restoreAuthSystemState();

        Bitstream result = bitstreamService.getThumbnail(context, original);

        assertNotNull("A thumbnail should be resolved", result);
        assertEquals(metadataThumbnail.getID(), result.getID());
    }

    @Test
    public void itemThumbnailFirstMatchWinsWhenLegacyNameComesBeforeMasterLink() throws Exception {
        context.turnOffAuthorisationSystem();
        Item item = createItem("Item");
        Bitstream original = createBitstream(item, "ORIGINAL", "document.pdf");
        setPrimaryBitstream(item, original);
        Bitstream legacyThumbnail = createBitstream(item, "THUMBNAIL", "document.pdf.jpg");
        Bitstream metadataThumbnail = createBitstream(item, "THUMBNAIL", ".preview.jpg");
        setMasterMetadata(metadataThumbnail, original);
        context.restoreAuthSystemState();

        Thumbnail result = itemService.getThumbnail(context, item, false);

        assertNotNull("A thumbnail should be resolved", result);
        assertEquals(legacyThumbnail.getID(), result.getThumb().getID());
    }

    @Test
    public void bitstreamThumbnailWithDifferentMasterMetadataIsNotMatchedByFileName() throws Exception {
        context.turnOffAuthorisationSystem();
        Item item = createItem("Item");
        Bitstream original = createBitstream(item, "ORIGINAL", "document.pdf");
        Bitstream otherOriginal = createBitstream(item, "ORIGINAL", "other.pdf");
        Bitstream thumbnail = createBitstream(item, "THUMBNAIL", "document.pdf.jpg");
        setMasterMetadata(thumbnail, otherOriginal);
        context.restoreAuthSystemState();

        assertNull("A thumbnail linked to another master should not match by file name",
                bitstreamService.getThumbnail(context, original));
        Bitstream otherResult = bitstreamService.getThumbnail(context, otherOriginal);
        assertNotNull("The thumbnail should match its actual master", otherResult);
        assertEquals(thumbnail.getID(), otherResult.getID());
    }

    @Test
    public void itemThumbnailResolvedFromMasterMetadataWithNonStandardName() throws Exception {
        context.turnOffAuthorisationSystem();
        Item item = createItem("Item");
        Bitstream original = createBitstream(item, "ORIGINAL", "document.pdf");
        setPrimaryBitstream(item, original);
        Bitstream thumbnail = createBitstream(item, "THUMBNAIL", ".preview.jpg");
        setMasterMetadata(thumbnail, original);
        context.restoreAuthSystemState();

        Thumbnail result = itemService.getThumbnail(context, item, false);

        assertNotNull("The item thumbnail should be resolved through bitstream.master metadata", result);
        assertEquals(thumbnail.getID(), result.getThumb().getID());
        assertEquals(original.getID(), result.getOriginal().getID());
    }

    @Test
    public void itemThumbnailFallsBackToFileNameWithoutMasterMetadata() throws Exception {
        context.turnOffAuthorisationSystem();
        Item item = createItem("Item");
        Bitstream original = createBitstream(item, "ORIGINAL", "document.pdf");
        setPrimaryBitstream(item, original);
        Bitstream thumbnail = createBitstream(item, "THUMBNAIL", "document.pdf.jpg");
        context.restoreAuthSystemState();

        Thumbnail result = itemService.getThumbnail(context, item, false);

        assertNotNull("The item thumbnail should be resolved through the legacy file name match", result);
        assertEquals(thumbnail.getID(), result.getThumb().getID());
        assertEquals(original.getID(), result.getOriginal().getID());
    }

    private Item createItem(String title) throws Exception {
        return ItemBuilder.createItem(context, collection).withTitle(title).build();
    }

    private Bitstream createBitstream(Item item, String bundleName, String name) throws Exception {
        byte[] content = (name + " content").getBytes(StandardCharsets.UTF_8);
        return BitstreamBuilder.createBitstream(context, item, new ByteArrayInputStream(content), bundleName)
                .withName(name)
                .build();
    }

    private void setPrimaryBitstream(Item item, Bitstream primaryBitstream) throws Exception {
        Bundle originalBundle = itemService.getBundles(item, "ORIGINAL").get(0);
        originalBundle.setPrimaryBitstreamID(primaryBitstream);
        bundleService.update(context, originalBundle);
    }

    private void setMasterMetadata(Bitstream thumbnail, Bitstream original) throws Exception {
        bitstreamService.setMetadataSingleValue(context, thumbnail,
                BitstreamMetadataUtils.METADATA_MASTER_ARRAY[0],
                BitstreamMetadataUtils.METADATA_MASTER_ARRAY[1],
                BitstreamMetadataUtils.METADATA_MASTER_ARRAY[2],
                null, original.getID().toString());
        bitstreamService.update(context, thumbnail);
    }
}
