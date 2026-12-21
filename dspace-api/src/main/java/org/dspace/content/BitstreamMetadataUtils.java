/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.content;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Shared metadata definitions for bitstreams.
 */
public class BitstreamMetadataUtils {

    // metadata used to specify the master bitstream
    public static final String[] METADATA_MASTER_ARRAY = new String[] { "bitstream", "master", null };

    private BitstreamMetadataUtils() { }

    /**
     * Get the trimmed, non-empty {@code bitstream.master} values of a bitstream, without database access.
     *
     * @param bitstream the bitstream
     * @return the master bitstream identifiers (empty when none)
     */
    public static List<String> getMasterIds(Bitstream bitstream) {
        return bitstream.getMetadata().stream()
                .filter(value -> value.getMetadataField() != null
                        && value.getMetadataField().getMetadataSchema() != null
                        && METADATA_MASTER_ARRAY[0].equals(value.getMetadataField().getMetadataSchema().getName())
                        && METADATA_MASTER_ARRAY[1].equals(value.getMetadataField().getElement())
                        && value.getMetadataField().getQualifier() == null)
                .map(MetadataValue::getValue)
                .filter(v -> v != null && !v.isBlank())
                .map(String::trim)
                .collect(Collectors.toList());
    }

    /**
     * Check whether a candidate is a derivative of the given source according to {@code bitstream.master}.
     *
     * @param candidate the candidate derivative
     * @param sourceId  the source bitstream identifier
     * @return TRUE if the candidate's master is the source, FALSE if it has a master that is not the source,
     *         null if the candidate has no master metadata (caller applies its own legacy rule)
     */
    public static Boolean isDerivativeOf(Bitstream candidate, UUID sourceId) {
        List<String> masterIds = getMasterIds(candidate);
        if (masterIds.isEmpty()) {
            return null;
        }
        return sourceId != null && masterIds.contains(sourceId.toString());
    }
}
