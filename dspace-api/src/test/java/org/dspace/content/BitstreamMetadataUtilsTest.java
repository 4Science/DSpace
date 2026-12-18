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

import org.dspace.AbstractUnitTest;
import org.dspace.content.factory.ContentServiceFactory;
import org.dspace.content.service.MetadataFieldService;
import org.junit.Test;

public class BitstreamMetadataUtilsTest extends AbstractUnitTest {

    private MetadataFieldService metadataFieldService =
        ContentServiceFactory.getInstance().getMetadataFieldService();

    @Test
    public void testMasterMetadataFieldIsRegistered() throws Exception {
        assertEquals("bitstream", BitstreamMetadataUtils.METADATA_MASTER_ARRAY[0]);
        assertEquals("master", BitstreamMetadataUtils.METADATA_MASTER_ARRAY[1]);

        MetadataField masterField = metadataFieldService.findByElement(context, "bitstream", "master", null);
        assertNotNull("bitstream.master metadata field should be registered", masterField);
        assertEquals("bitstream", masterField.getMetadataSchema().getName());
        assertEquals("master", masterField.getElement());
    }
}
