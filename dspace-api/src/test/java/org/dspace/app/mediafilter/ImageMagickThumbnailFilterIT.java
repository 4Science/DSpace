/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.app.mediafilter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.UUID;

import org.dspace.AbstractIntegrationTestWithDatabase;
import org.dspace.builder.BitstreamBuilder;
import org.dspace.builder.BundleBuilder;
import org.dspace.builder.CollectionBuilder;
import org.dspace.builder.CommunityBuilder;
import org.dspace.builder.ItemBuilder;
import org.dspace.content.Bitstream;
import org.dspace.content.BitstreamMetadataUtils;
import org.dspace.content.Bundle;
import org.dspace.content.Collection;
import org.dspace.content.Item;
import org.junit.Before;
import org.junit.Test;

/**
 * Tests for {@link ImageMagickThumbnailFilter#preProcessBitstream}.
 */
public class ImageMagickThumbnailFilterIT extends AbstractIntegrationTestWithDatabase {

    private Collection collection;

    @Before
    public void setup() throws Exception {
        context.turnOffAuthorisationSystem();
        try {
            collection = CollectionBuilder.createCollection(context,
                    CommunityBuilder.createCommunity(context).withName("Top Community").build())
                    .withName("Collection").build();
        } finally {
            context.restoreAuthSystemState();
        }
    }

    @Test
    public void preProcessLegacyThumbnailsDoesNotMatchOtherSourceByPrefixTest() throws Exception {
        context.turnOffAuthorisationSystem();
        Item item;
        Bitstream docOriginal;
        Bitstream doc2Original;
        Bitstream fileOriginal;
        Bitstream fileLongOriginal;
        try {
            item = ItemBuilder.createItem(context, collection).withTitle("Legacy prefix collision").build();
            docOriginal = createOriginal(item, "doc");
            doc2Original = createOriginal(item, "doc2");
            fileOriginal = createOriginal(item, "file");
            fileLongOriginal = createOriginal(item, "file-long");

            Bundle thumbnailBundle = BundleBuilder.createBundle(context, item).withName("THUMBNAIL").build();
            createThumbnail(thumbnailBundle, "doc.jpg", ImageMagickThumbnailFilter.DEFAULT_PATTERN);
            createThumbnail(thumbnailBundle, "doc2.jpg", "Custom Thumbnail");
            createThumbnail(thumbnailBundle, "file-long.jpg", "Custom Thumbnail");
        } finally {
            context.restoreAuthSystemState();
        }

        ImageMagickImageThumbnailFilter filter = new ImageMagickImageThumbnailFilter();

        assertTrue("The replaceable legacy thumbnail of 'doc' should not be blocked by 'doc2' custom thumbnail",
                filter.preProcessBitstream(context, item, docOriginal, false));
        assertFalse("The custom thumbnail of 'doc2' should prevent regeneration of 'doc2'",
                filter.preProcessBitstream(context, item, doc2Original, false));
        assertTrue("'file' has no thumbnail and should not be blocked by the custom thumbnail of 'file-long'",
                filter.preProcessBitstream(context, item, fileOriginal, false));
        assertFalse("The custom thumbnail of 'file-long' should prevent regeneration of 'file-long'",
                filter.preProcessBitstream(context, item, fileLongOriginal, false));
    }

    @Test
    public void preProcessMatchesMetadataLinkedThumbnailsWithNonStandardNamesTest() throws Exception {
        context.turnOffAuthorisationSystem();
        Item item;
        Bitstream fileOriginal;
        Bitstream fileLongOriginal;
        try {
            item = ItemBuilder.createItem(context, collection).withTitle("Metadata linked thumbnails").build();
            fileOriginal = createOriginal(item, "file");
            fileLongOriginal = createOriginal(item, "file-long");

            Bundle thumbnailBundle = BundleBuilder.createBundle(context, item).withName("THUMBNAIL").build();
            createMetadataLinkedThumbnail(thumbnailBundle, "generated-alt-for-file.png",
                    fileOriginal.getID(), ImageMagickThumbnailFilter.DEFAULT_PATTERN);
            createMetadataLinkedThumbnail(thumbnailBundle, "custom-alt-for-file-long.png",
                    fileLongOriginal.getID(), "Custom Thumbnail");
            // A standard-named candidate linked to another source must not be considered a derivative.
            createMetadataLinkedThumbnail(thumbnailBundle, "file.jpg",
                    UUID.randomUUID(), "Custom Thumbnail");
        } finally {
            context.restoreAuthSystemState();
        }

        ImageMagickImageThumbnailFilter filter = new ImageMagickImageThumbnailFilter();

        assertTrue("The replaceable metadata-linked thumbnail of 'file' should be recognized",
                filter.preProcessBitstream(context, item, fileOriginal, false));
        assertFalse("The custom metadata-linked thumbnail of 'file-long' should prevent regeneration",
                filter.preProcessBitstream(context, item, fileLongOriginal, false));
    }

    @Test
    public void preProcessLegacyThumbnailWithNonStandardExtensionTest() throws Exception {
        context.turnOffAuthorisationSystem();
        Item item;
        Bitstream pdfOriginal;
        Bitstream pdf2Original;
        try {
            item = ItemBuilder.createItem(context, collection).withTitle("Legacy extension").build();
            pdfOriginal = createOriginal(item, "a.pdf");
            pdf2Original = createOriginal(item, "a.pdf2");
            Bundle thumbnailBundle = BundleBuilder.createBundle(context, item).withName("THUMBNAIL").build();
            createThumbnail(thumbnailBundle, "a.pdf.jpg2", "Custom Thumbnail");
        } finally {
            context.restoreAuthSystemState();
        }

        ImageMagickImageThumbnailFilter filter = new ImageMagickImageThumbnailFilter();

        assertFalse("A legacy thumbnail without master blocks regeneration for its source",
                filter.preProcessBitstream(context, item, pdfOriginal, false));
        assertTrue("A legacy thumbnail of another source must not block 'a.pdf2'",
                filter.preProcessBitstream(context, item, pdf2Original, false));
    }

    @Test
    public void preProcessIgnoresLegacyNameWhenLinkedToOtherMasterTest() throws Exception {
        context.turnOffAuthorisationSystem();
        Item item;
        Bitstream pdfOriginal;
        try {
            item = ItemBuilder.createItem(context, collection).withTitle("Other master").build();
            pdfOriginal = createOriginal(item, "a.pdf");
            Bundle thumbnailBundle = BundleBuilder.createBundle(context, item).withName("THUMBNAIL").build();
            createMetadataLinkedThumbnail(thumbnailBundle, "a.pdf.jpg2", UUID.randomUUID(), "Custom Thumbnail");
        } finally {
            context.restoreAuthSystemState();
        }

        assertTrue(new ImageMagickImageThumbnailFilter().preProcessBitstream(context, item, pdfOriginal, false));
    }

    private Bitstream createOriginal(Item item, String name) throws Exception {
        return BitstreamBuilder.createBitstream(context, item, getClass().getResourceAsStream("test.txt"))
                .withName(name)
                .guessFormat()
                .build();
    }

    private Bitstream createThumbnail(Bundle bundle, String name, String description) throws Exception {
        return BitstreamBuilder.createBitstream(context, bundle, getClass().getResourceAsStream("cat.jpg"))
                .withName(name)
                .withDescription(description)
                .build();
    }

    private Bitstream createMetadataLinkedThumbnail(Bundle bundle, String name, UUID masterId, String description)
            throws Exception {
        return BitstreamBuilder.createBitstream(context, bundle, getClass().getResourceAsStream("cat.jpg"))
                .withName(name)
                .withDescription(description)
                .withMetadata(BitstreamMetadataUtils.METADATA_MASTER_ARRAY[0],
                        BitstreamMetadataUtils.METADATA_MASTER_ARRAY[1],
                        BitstreamMetadataUtils.METADATA_MASTER_ARRAY[2],
                        null, masterId.toString())
                .build();
    }
}
