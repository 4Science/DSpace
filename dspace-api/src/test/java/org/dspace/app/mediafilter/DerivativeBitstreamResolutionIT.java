/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.app.mediafilter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import org.apache.commons.io.IOUtils;
import org.dspace.AbstractIntegrationTestWithDatabase;
import org.dspace.app.mediafilter.factory.MediaFilterServiceFactory;
import org.dspace.app.mediafilter.service.MediaFilterService;
import org.dspace.authorize.ResourcePolicy;
import org.dspace.authorize.factory.AuthorizeServiceFactory;
import org.dspace.authorize.service.AuthorizeService;
import org.dspace.builder.BitstreamBuilder;
import org.dspace.builder.CollectionBuilder;
import org.dspace.builder.CommunityBuilder;
import org.dspace.builder.GroupBuilder;
import org.dspace.builder.ItemBuilder;
import org.dspace.content.Bitstream;
import org.dspace.content.BitstreamMetadataUtils;
import org.dspace.content.Bundle;
import org.dspace.content.Collection;
import org.dspace.content.Item;
import org.dspace.content.factory.ContentServiceFactory;
import org.dspace.content.service.BitstreamService;
import org.dspace.content.service.BundleService;
import org.dspace.content.service.ItemService;
import org.dspace.core.Constants;
import org.dspace.eperson.Group;
import org.dspace.eperson.factory.EPersonServiceFactory;
import org.dspace.eperson.service.GroupService;
import org.dspace.services.ConfigurationService;
import org.dspace.services.factory.DSpaceServicesFactory;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * Integration tests for resolving derivative bitstreams through {@code bitstream.master} metadata
 * during deletion (bitstream replacement) and access policy propagation.
 */
public class DerivativeBitstreamResolutionIT extends AbstractIntegrationTestWithDatabase {

    private final ItemService itemService = ContentServiceFactory.getInstance().getItemService();
    private final BitstreamService bitstreamService = ContentServiceFactory.getInstance().getBitstreamService();
    private final BundleService bundleService = ContentServiceFactory.getInstance().getBundleService();
    private final AuthorizeService authorizeService = AuthorizeServiceFactory.getInstance().getAuthorizeService();
    private final GroupService groupService = EPersonServiceFactory.getInstance().getGroupService();
    private final ConfigurationService configurationService =
        DSpaceServicesFactory.getInstance().getConfigurationService();
    private final MediaFilterService mediaFilterService =
        MediaFilterServiceFactory.getInstance().getMediaFilterService();

    private Collection collection;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        context.turnOffAuthorisationSystem();
        parentCommunity = CommunityBuilder.createCommunity(context).withName("Community").build();
        collection = CollectionBuilder.createCollection(context, parentCommunity).withName("Collection").build();
        context.restoreAuthSystemState();
    }

    @After
    public void resetMediaFilterService() {
        mediaFilterService.setForce(false);
    }

    @Test
    public void sharedBundleFiltersWithoutForceBothCreateTheirDerivativeTest() throws Exception {
        context.turnOffAuthorisationSystem();
        try {
            Item item = createItem();
            Bitstream original = createOriginalBitstream(item, "source.txt");
            StubFilterA filterA = new StubFilterA();
            StubFilterB filterB = new StubFilterB();
            mediaFilterService.setForce(false);

            assertTrue(mediaFilterService.processBitstream(context, item, original, filterA));
            assertTrue("Filter B must not be skipped because of filter A's output",
                mediaFilterService.processBitstream(context, item, original, filterB));
            assertEquals(2, itemService.getBundles(item, "TEXT").get(0).getBitstreams().size());

            assertFalse("Filter A must skip when its own output exists",
                mediaFilterService.processBitstream(context, item, original, filterA));
            assertFalse("Filter B must skip when its own output exists",
                mediaFilterService.processBitstream(context, item, original, filterB));
            assertEquals(2, itemService.getBundles(item, "TEXT").get(0).getBitstreams().size());
        } finally {
            context.restoreAuthSystemState();
        }
    }

    @Test
    public void sharedBundleFiltersWithForceReplaceOnlyTheirOwnDerivativeTest() throws Exception {
        context.turnOffAuthorisationSystem();
        try {
            Item item = createItem();
            Bitstream original = createOriginalBitstream(item, "source.txt");
            StubFilterA filterA = new StubFilterA();
            StubFilterB filterB = new StubFilterB();
            assertTrue(mediaFilterService.processBitstream(context, item, original, filterA));
            assertTrue(mediaFilterService.processBitstream(context, item, original, filterB));
            UUID oldA = mediaFilterService.getDerivativeBitstreams(item, original, filterA).get(0).getID();
            UUID oldB = mediaFilterService.getDerivativeBitstreams(item, original, filterB).get(0).getID();

            mediaFilterService.setForce(true);
            assertTrue(mediaFilterService.processBitstream(context, item, original, filterA));

            List<Bitstream> derivedA = mediaFilterService.getDerivativeBitstreams(item, original, filterA);
            List<Bitstream> derivedB = mediaFilterService.getDerivativeBitstreams(item, original, filterB);
            assertEquals(1, derivedA.size());
            assertNotEquals("Filter A's derivative should be replaced", oldA, derivedA.get(0).getID());
            assertEquals(1, derivedB.size());
            assertEquals("Filter B's derivative should be untouched", oldB, derivedB.get(0).getID());
            assertEquals(2, itemService.getBundles(item, "TEXT").get(0).getBitstreams().size());

            assertTrue(mediaFilterService.processBitstream(context, item, original, filterB));
            derivedA = mediaFilterService.getDerivativeBitstreams(item, original, filterA);
            derivedB = mediaFilterService.getDerivativeBitstreams(item, original, filterB);
            assertEquals(1, derivedA.size());
            assertEquals(1, derivedB.size());
            assertNotEquals(oldB, derivedB.get(0).getID());
            assertEquals(2, itemService.getBundles(item, "TEXT").get(0).getBitstreams().size());
        } finally {
            context.restoreAuthSystemState();
        }
    }

    @Test
    public void getDerivativeBitstreamsReturnsOnlyOwnFilterOutputTest() throws Exception {
        context.turnOffAuthorisationSystem();
        try {
            Item item = createItem();
            Bitstream original = createOriginalBitstream(item, "source.txt");
            StubFilterA filterA = new StubFilterA();
            StubFilterB filterB = new StubFilterB();
            mediaFilterService.processBitstream(context, item, original, filterA);
            mediaFilterService.processBitstream(context, item, original, filterB);

            List<Bitstream> derivedA = mediaFilterService.getDerivativeBitstreams(item, original, filterA);
            List<Bitstream> derivedB = mediaFilterService.getDerivativeBitstreams(item, original, filterB);
            assertEquals(1, derivedA.size());
            assertEquals("source.txt.a", derivedA.get(0).getName());
            assertEquals(1, derivedB.size());
            assertEquals("source.txt.b", derivedB.get(0).getName());
        } finally {
            context.restoreAuthSystemState();
        }
    }

    @Test
    public void sameOutputNameFromDifferentFilterClassesIsDistinguishedTest() throws Exception {
        context.turnOffAuthorisationSystem();
        try {
            Item item = createItem();
            Bitstream original = createOriginalBitstream(item, "source.txt");
            StubFilterA filterA = new StubFilterA();
            StubFilterA2 filterA2 = new StubFilterA2();
            assertTrue(mediaFilterService.processBitstream(context, item, original, filterA));
            assertTrue("A different filter class with the same output name must not be skipped",
                mediaFilterService.processBitstream(context, item, original, filterA2));

            List<Bitstream> derivedA = mediaFilterService.getDerivativeBitstreams(item, original, filterA);
            List<Bitstream> derivedA2 = mediaFilterService.getDerivativeBitstreams(item, original, filterA2);
            assertEquals(1, derivedA.size());
            assertEquals(1, derivedA2.size());
            assertNotEquals(derivedA.get(0).getID(), derivedA2.get(0).getID());
            assertTrue(derivedA.get(0).getSource().contains(StubFilterA.class.getName() + " "));
            assertTrue(derivedA2.get(0).getSource().contains(StubFilterA2.class.getName() + " "));
        } finally {
            context.restoreAuthSystemState();
        }
    }

    @Test
    public void processBitstreamPersistsMasterAfterCommitTest() throws Exception {
        context.turnOffAuthorisationSystem();
        try {
            Item item = createItem();
            Bitstream original = createOriginalBitstream(item, "source.txt");
            StubFilterA filterA = new StubFilterA();
            assertTrue(mediaFilterService.processBitstream(context, item, original, filterA));

            Bitstream derivative = mediaFilterService.getDerivativeBitstreams(item, original, filterA).get(0);
            // note: DSpaceObject never resets isMetadataModified(), so it cannot be asserted here
            UUID derivativeId = derivative.getID();
            context.commit();
            context.reloadEntity(derivative);
            Bitstream reloaded = bitstreamService.find(context, derivativeId);
            assertEquals(original.getID().toString(), bitstreamService.getMetadataFirstValue(reloaded,
                BitstreamMetadataUtils.METADATA_MASTER_ARRAY[0], BitstreamMetadataUtils.METADATA_MASTER_ARRAY[1],
                BitstreamMetadataUtils.METADATA_MASTER_ARRAY[2], Item.ANY));
        } finally {
            context.restoreAuthSystemState();
        }
    }

    @Test
    public void replaceRemovesMetadataLinkedDerivativeWithNonStandardNameTest() throws Exception {
        configurationService.setProperty("replace-bitstream.enabled", true);
        context.turnOffAuthorisationSystem();
        try {
            Item item = createItem();
            Bitstream original = createOriginalBitstream(item, "source.txt");
            Bitstream derivative = createDerivative(item, "TEXT", "custom-extracted-text.dat", original);
            Bitstream unrelated = createDerivative(item, "TEXT", "unrelated-file.dat", null);

            Bitstream replacement = createReplacementBitstream("replacement.txt");
            bitstreamService.replace(context, original, replacement, false);

            Bitstream deletedDerivative = bitstreamService.find(context, derivative.getID());
            assertTrue("The metadata-linked non-standard-named derivative should be deleted",
                deletedDerivative == null || deletedDerivative.isDeleted());
            Bitstream remainingUnrelated = bitstreamService.find(context, unrelated.getID());
            assertNotNull("A derivative not linked to the replaced original should remain",
                remainingUnrelated);
            assertFalse("A derivative not linked to the replaced original should not be deleted",
                remainingUnrelated.isDeleted());
        } finally {
            context.restoreAuthSystemState();
            configurationService.setProperty("replace-bitstream.enabled", false);
        }
    }

    @Test
    public void replaceRemovesDerivativeWithoutMetadataUsingFilenameFallbackTest() throws Exception {
        configurationService.setProperty("replace-bitstream.enabled", true);
        context.turnOffAuthorisationSystem();
        try {
            Item item = createItem();
            Bitstream original = createOriginalBitstream(item, "source.txt");
            Bitstream derivative = createDerivative(item, "TEXT", "source.txt.txt", null);
            Bitstream nonMatching = createDerivative(item, "TEXT", "other-file.txt.txt", null);

            Bitstream replacement = createReplacementBitstream("replacement.txt");
            bitstreamService.replace(context, original, replacement, false);

            Bitstream deletedDerivative = bitstreamService.find(context, derivative.getID());
            assertTrue("The filename-matching legacy derivative should be deleted",
                deletedDerivative == null || deletedDerivative.isDeleted());
            Bitstream remainingNonMatching = bitstreamService.find(context, nonMatching.getID());
            assertNotNull("A legacy derivative with a different filename should remain", remainingNonMatching);
            assertFalse("A legacy derivative with a different filename should not be deleted",
                remainingNonMatching.isDeleted());
        } finally {
            context.restoreAuthSystemState();
            configurationService.setProperty("replace-bitstream.enabled", false);
        }
    }

    @Test
    public void updatePoliciesReachesMetadataLinkedDerivativeWithNonStandardNameTest() throws Exception {
        context.turnOffAuthorisationSystem();
        try {
            Item item = createItem();
            Bitstream original = createOriginalBitstream(item, "source.pdf");
            Bitstream derivative = createDerivative(item, "THUMBNAIL", "custom-thumbnail.dat", original);
            prepareSourcePolicyAndClearDerivativePolicies(original, derivative);

            mediaFilterService.setFilterClasses(List.of(new PDFBoxThumbnail()));
            mediaFilterService.updatePoliciesOfDerivativeBitstreams(context, item, original);

            assertDerivativePolicyMatchesSource(original, derivative);
        } finally {
            context.restoreAuthSystemState();
        }
    }

    @Test
    public void updatePoliciesReachesDerivativeWithoutMetadataUsingFilenameFallbackTest() throws Exception {
        context.turnOffAuthorisationSystem();
        try {
            Item item = createItem();
            Bitstream original = createOriginalBitstream(item, "source.pdf");
            Bitstream derivative = createDerivative(item, "THUMBNAIL", "source.pdf.jpg", null);
            Bitstream nonMatching = createDerivative(item, "THUMBNAIL", "different-thumbnail.jpg", null);
            prepareSourcePolicyAndClearDerivativePolicies(original, derivative);
            authorizeService.removeAllPolicies(context, nonMatching);

            mediaFilterService.setFilterClasses(List.of(new PDFBoxThumbnail()));
            mediaFilterService.updatePoliciesOfDerivativeBitstreams(context, item, original);

            assertDerivativePolicyMatchesSource(original, derivative);
            assertTrue("A legacy derivative with a different filename should not receive policies",
                authorizeService.getPolicies(context, nonMatching).isEmpty());
        } finally {
            context.restoreAuthSystemState();
        }
    }

    @Test
    public void updatePoliciesPropagatesCustomWritePolicyToDerivativeMatchingByNameTest() throws Exception {
        context.turnOffAuthorisationSystem();
        try {
            Item item = createItem();
            Bitstream original = createOriginalBitstream(item, "document.pdf");
            Bitstream derivative = createDerivative(item, "THUMBNAIL", "document.pdf.jpg", null);
            Group group = GroupBuilder.createGroup(context).withName("Thumbnail writers").build();
            authorizeService.removeAllPolicies(context, original);
            authorizeService.addPolicy(context, original, Constants.WRITE, group);
            authorizeService.removeAllPolicies(context, derivative);

            mediaFilterService.setFilterClasses(List.of(new PDFBoxThumbnail()));
            mediaFilterService.updatePoliciesOfDerivativeBitstreams(context, item, original);

            List<ResourcePolicy> derivativePolicies = authorizeService.getPolicies(context, derivative);
            assertEquals(1, derivativePolicies.size());
            assertEquals(Constants.WRITE, derivativePolicies.get(0).getAction());
            assertNotNull(derivativePolicies.get(0).getGroup());
            assertEquals(group.getID(), derivativePolicies.get(0).getGroup().getID());
        } finally {
            context.restoreAuthSystemState();
        }
    }

    @Test
    public void updatePoliciesOnlyAffectsDerivativeInFilterBundleTest() throws Exception {
        context.turnOffAuthorisationSystem();
        try {
            Item item = createItem();
            Bitstream original = createOriginalBitstream(item, "document.pdf");
            Bitstream derivative = createDerivative(item, "THUMBNAIL", "document.pdf.jpg", null);
            Bitstream decoy = createDerivative(item, "MISC", "document.pdf.jpg", null);
            prepareSourcePolicyAndClearDerivativePolicies(original, derivative);
            authorizeService.removeAllPolicies(context, decoy);

            mediaFilterService.setFilterClasses(List.of(new PDFBoxThumbnail()));
            mediaFilterService.updatePoliciesOfDerivativeBitstreams(context, item, original);

            assertDerivativePolicyMatchesSource(original, derivative);
            assertTrue("A same-named bitstream in another bundle should not receive policies",
                authorizeService.getPolicies(context, decoy).isEmpty());
        } finally {
            context.restoreAuthSystemState();
        }
    }

    @Test
    public void updatePoliciesWithoutDerivativeBundleLeavesSourceUnchangedTest() throws Exception {
        context.turnOffAuthorisationSystem();
        try {
            Item item = createItem();
            Bitstream original = createOriginalBitstream(item, "document.pdf");
            Group anonymous = groupService.findByName(context, Group.ANONYMOUS);
            authorizeService.removeAllPolicies(context, original);
            authorizeService.addPolicy(context, original, Constants.READ, anonymous);

            mediaFilterService.setFilterClasses(List.of(new PDFBoxThumbnail()));
            mediaFilterService.updatePoliciesOfDerivativeBitstreams(context, item, original);

            assertTrue(mediaFilterService.getDerivativeBitstreams(item, original, new PDFBoxThumbnail())
                .isEmpty());
            List<ResourcePolicy> sourcePolicies = authorizeService.getPolicies(context, original);
            assertEquals(1, sourcePolicies.size());
            assertEquals(Constants.READ, sourcePolicies.get(0).getAction());
            assertEquals(anonymous.getID(), sourcePolicies.get(0).getGroup().getID());
        } finally {
            context.restoreAuthSystemState();
        }
    }

    private Item createItem() throws Exception {
        return ItemBuilder.createItem(context, collection).withTitle("Test item").build();
    }

    private Bitstream createOriginalBitstream(Item item, String name) throws Exception {
        try (InputStream is = IOUtils.toInputStream("original content", StandardCharsets.UTF_8)) {
            return BitstreamBuilder.createBitstream(context, item, is)
                .withName(name)
                .withMimeType("application/pdf")
                .build();
        }
    }

    private Bitstream createDerivative(Item item, String bundleName, String name, Bitstream master) throws Exception {
        Bundle bundle;
        List<Bundle> bundles = itemService.getBundles(item, bundleName);
        if (bundles.isEmpty()) {
            bundle = bundleService.create(context, item, bundleName);
        } else {
            bundle = bundles.get(0);
        }
        try (InputStream is = IOUtils.toInputStream("derivative content", StandardCharsets.UTF_8)) {
            BitstreamBuilder builder = BitstreamBuilder.createBitstream(context, bundle, is)
                .withName(name)
                .withMimeType("text/plain");
            if (master != null) {
                builder.withMetadata(BitstreamMetadataUtils.METADATA_MASTER_ARRAY[0],
                    BitstreamMetadataUtils.METADATA_MASTER_ARRAY[1],
                    BitstreamMetadataUtils.METADATA_MASTER_ARRAY[2], null, master.getID().toString());
            }
            return builder.build();
        }
    }

    private Bitstream createReplacementBitstream(String name) throws Exception {
        try (InputStream is = IOUtils.toInputStream("replacement content", StandardCharsets.UTF_8)) {
            Bitstream replacement = bitstreamService.create(context, is);
            replacement.setName(context, name);
            bitstreamService.update(context, replacement);
            return replacement;
        }
    }

    private void prepareSourcePolicyAndClearDerivativePolicies(Bitstream source, Bitstream derivative)
        throws Exception {
        Group anonymous = groupService.findByName(context, Group.ANONYMOUS);
        authorizeService.removeAllPolicies(context, source);
        authorizeService.addPolicy(context, source, Constants.READ, anonymous);
        authorizeService.removeAllPolicies(context, derivative);
        assertTrue("The derivative should have no policies before propagation",
            authorizeService.getPolicies(context, derivative).isEmpty());
    }

    private void assertDerivativePolicyMatchesSource(Bitstream source, Bitstream derivative) throws Exception {
        Group anonymous = groupService.findByName(context, Group.ANONYMOUS);
        List<ResourcePolicy> sourcePolicies = authorizeService.getPolicies(context, source);
        List<ResourcePolicy> derivativePolicies = authorizeService.getPolicies(context, derivative);
        assertEquals("The derivative should receive the same number of policies as its source",
            sourcePolicies.size(), derivativePolicies.size());
        assertTrue("The derivative should receive the READ policy of its source",
            derivativePolicies.stream().anyMatch(policy ->
                policy.getAction() == Constants.READ
                    && policy.getGroup() != null
                    && anonymous.getID().equals(policy.getGroup().getID())));
    }

    /** Stub filter writing a TEXT derivative named after the source plus a fixed suffix. */
    public abstract static class AbstractStubFilter extends MediaFilter {
        private final String suffix;

        protected AbstractStubFilter(String suffix) {
            this.suffix = suffix;
        }

        @Override
        public String getFilteredName(String sourceName) {
            return sourceName + suffix;
        }

        @Override
        public String getBundleName() {
            return "TEXT";
        }

        @Override
        public String getFormatString() {
            return "Text";
        }

        @Override
        public String getDescription() {
            return "stub";
        }

        @Override
        public InputStream getDestinationStream(Item item, InputStream source, boolean verbose) {
            return IOUtils.toInputStream("filtered", StandardCharsets.UTF_8);
        }
    }

    public static class StubFilterA extends AbstractStubFilter {
        public StubFilterA() {
            super(".a");
        }
    }

    public static class StubFilterB extends AbstractStubFilter {
        public StubFilterB() {
            super(".b");
        }
    }

    /** Different class producing the same output name as {@link StubFilterA}. */
    public static class StubFilterA2 extends AbstractStubFilter {
        public StubFilterA2() {
            super(".a");
        }
    }
}
