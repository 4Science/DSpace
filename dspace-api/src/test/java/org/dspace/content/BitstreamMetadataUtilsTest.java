/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.content;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.UUID;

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

    private Bitstream bitstreamWithMasters(String... values) throws Exception {
        MetadataField field = metadataFieldService.findByElement(context, "bitstream", "master", null);
        Bitstream bitstream = new Bitstream();
        for (String value : values) {
            MetadataValue mv = new MetadataValue();
            mv.setMetadataField(field);
            mv.setValue(value);
            bitstream.getMetadata().add(mv);
        }
        return bitstream;
    }

    @Test
    public void testGetMasterIdsTrimsAndSkipsBlank() throws Exception {
        UUID id = UUID.randomUUID();
        Bitstream bitstream = bitstreamWithMasters(" " + id + " ", "  ", "");
        assertEquals(java.util.List.of(id.toString()), BitstreamMetadataUtils.getMasterIds(bitstream));
        assertTrue(BitstreamMetadataUtils.getMasterIds(bitstreamWithMasters()).isEmpty());
    }

    @Test
    public void testIsDerivativeOfTriState() throws Exception {
        UUID id = UUID.randomUUID();
        assertTrue(BitstreamMetadataUtils.isDerivativeOf(bitstreamWithMasters(id.toString()), id));
        assertFalse(BitstreamMetadataUtils.isDerivativeOf(bitstreamWithMasters(UUID.randomUUID().toString()), id));
        assertNull(BitstreamMetadataUtils.isDerivativeOf(bitstreamWithMasters(), id));
    }
}
