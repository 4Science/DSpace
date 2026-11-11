/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.app.rest;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.dspace.app.util.XMLUtils;
import org.dspace.importer.external.datamodel.ImportRecord;
import org.dspace.importer.external.metadatamapping.MetadatumDTO;
import org.dspace.importer.external.openaire.service.OpenAireImportMetadataSourceServiceImpl;
import org.dspace.services.factory.DSpaceServicesFactory;
import org.jdom2.Document;
import org.jdom2.Element;
import org.jdom2.Namespace;
import org.jdom2.filter.Filters;
import org.jdom2.input.SAXBuilder;
import org.jdom2.xpath.XPathExpression;
import org.jdom2.xpath.XPathFactory;
import org.junit.Test;

/**
 * Integration tests for {@link OpenAireImportMetadataSourceServiceImpl}.
 */
public class OpenaireImportMetadataSourceServiceIT extends AbstractLiveImportIntegrationTest {

    @Test
    public void openaireImportMetadataMappingTest() throws Exception {
        OpenAireImportMetadataSourceServiceImpl openAireImportService = DSpaceServicesFactory.getInstance()
                .getServiceManager()
                .getServiceByName("openaireImportServiceByTitle", OpenAireImportMetadataSourceServiceImpl.class);

        Element record = readRecord("openaire-import-test.xml", "/response/results/result",
                Arrays.asList(
                        Namespace.getNamespace("dri", "http://www.driver-repository.eu/namespace/dri"),
                        Namespace.getNamespace("oaf", "http://namespace.openaire.eu/oaf")));

        ImportRecord importedRecord = openAireImportService.transformSourceRecords(record);

        ArrayList<ImportRecord> recordsImported = new ArrayList<>();
        recordsImported.add(importedRecord);

        matchRecords(recordsImported, getExpectedRecords());
    }

    private ArrayList<ImportRecord> getExpectedRecords() {
        ArrayList<ImportRecord> records = new ArrayList<>();
        List<MetadatumDTO> metadatums = new ArrayList<>();

        MetadatumDTO title = createMetadatumDTO("dc", "title", null,
                "Sample OpenAIRE publication for integration test");
        MetadatumDTO description = createMetadatumDTO("dc", "description", "abstract",
                "A short sample abstract used to verify the metadata mapping.");
        MetadatumDTO date = createMetadatumDTO("dc", "date", "issued", "2022-01-01");
        MetadatumDTO doi = createMetadatumDTO("dc", "relation", "hasversion",
                "10.1234/openaire.sample.001");
        MetadatumDTO source = createMetadatumDTO("dc", "source", null, "Sample Repository");
        MetadatumDTO subject = createMetadatumDTO("dc", "subject", null, "Open Science");
        MetadatumDTO subject2 = createMetadatumDTO("dc", "subject", null, "Repositories");
        MetadatumDTO author = createMetadatumDTO("dc", "contributor", "author", "Doe, John");
        MetadatumDTO author2 = createMetadatumDTO("dc", "contributor", "author", "Roe, Jane");
        MetadatumDTO other = createMetadatumDTO("dc", "identifier", "other", "doajarticles::0001sample");

        metadatums.add(title);
        metadatums.add(description);
        metadatums.add(date);
        metadatums.add(doi);
        metadatums.add(source);
        metadatums.add(subject);
        metadatums.add(subject2);
        metadatums.add(author);
        metadatums.add(author2);
        metadatums.add(other);

        records.add(new ImportRecord(metadatums));
        return records;
    }

    private Element readRecord(String resource, String xpathExpression, List<Namespace> namespaces)
            throws Exception {
        try (InputStream in = getClass().getResourceAsStream(resource)) {
            SAXBuilder saxBuilder = XMLUtils.getSAXBuilder();
            Document document = saxBuilder.build(in);
            XPathExpression<Element> xpath =
                    XPathFactory.instance().compile(xpathExpression, Filters.element(), null, namespaces);
            return xpath.evaluateFirst(document);
        }
    }

}
