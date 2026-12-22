/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.app.rest;

import static org.dspace.app.rest.utils.ContextUtil.obtainContext;
import static org.dspace.app.rest.utils.RegexUtils.REGEX_REQUESTMAPPING_IDENTIFIER_AS_UUID;
import static org.springframework.web.bind.annotation.RequestMethod.PUT;

import java.io.IOException;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.core.Response;
import org.apache.catalina.connector.ClientAbortException;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.Logger;
import org.dspace.app.requestitem.service.RequestItemService;
import org.dspace.app.rest.converter.ConverterService;
import org.dspace.app.rest.exception.DSpaceBadRequestException;
import org.dspace.app.rest.model.BitstreamRest;
import org.dspace.app.rest.model.hateoas.BitstreamResource;
import org.dspace.app.rest.utils.ContextUtil;
import org.dspace.app.rest.utils.HttpHeadersInitializer;
import org.dspace.app.rest.utils.Utils;
import org.dspace.authorize.AuthorizeException;
import org.dspace.content.Bitstream;
import org.dspace.content.BitstreamFormat;
import org.dspace.content.service.BitstreamService;
import org.dspace.core.Context;
import org.dspace.disseminate.service.CitationDocumentService;
import org.dspace.eperson.EPerson;
import org.dspace.services.ConfigurationService;
import org.dspace.services.EventService;
import org.dspace.storage.bitstore.service.BitstreamStorageService;
import org.dspace.usage.UsageEvent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.rest.webmvc.ResourceNotFoundException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PostAuthorize;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

/**
 * This is a specialized controller to provide access to the bitstream binary
 * content
 *
 * The mapping for requested endpoint try to resolve a valid UUID, for example
 * <pre>
 * {@code
 * https://<dspace.server.url>/api/core/bitstreams/26453b4d-e513-44e8-8d5b-395f62972eff/content
 * }
 * </pre>
 *
 * @author Andrea Bollini (andrea.bollini at 4science.it)
 * @author Tom Desair (tom dot desair at atmire dot com)
 * @author Frederic Van Reet (frederic dot vanreet at atmire dot com)
 */
@RestController
@RequestMapping("/api/" + BitstreamRest.CATEGORY + "/" + BitstreamRest.PLURAL_NAME
    + REGEX_REQUESTMAPPING_IDENTIFIER_AS_UUID)
public class BitstreamRestController {

    private static final Logger log = org.apache.logging.log4j.LogManager
            .getLogger(BitstreamRestController.class);

    //Most file systems are configured to use block sizes of 4096 or 8192 and our buffer should be a multiple of that.
    private static final int BUFFER_SIZE = 4096 * 10;

    @Autowired
    private BitstreamService bitstreamService;

    @Autowired
    private EventService eventService;

    @Autowired
    private CitationDocumentService citationDocumentService;

    @Autowired
    private ConfigurationService configurationService;

    @Autowired
    private RequestItemService requestItemService;

    @Autowired
    ConverterService converter;

    @Autowired
    Utils utils;

    @Autowired
    private BitstreamStorageService bitstreamStorageService;

    /**
     * Retrieve bitstream. An access token (created by request a copy for some files, if enabled) can optionally
     * be used for authorization instead of current user/group
     *
     * @param uuid bitstream ID
     * @param accessToken request-a-copy access token (optional)
     * @param response HTTP response
     * @param request HTTP request
     * @return response entity with bitstream content
     * @throws IOException
     * @throws SQLException
     * @throws AuthorizeException
     */
    @PreAuthorize("T(org.apache.commons.lang3.StringUtils).isNotBlank(#accessToken)" +
        " || hasPermission(#uuid, 'BITSTREAM', 'READ')")
    @RequestMapping( method = {RequestMethod.GET, RequestMethod.HEAD}, value = "content")
    public ResponseEntity retrieve(@PathVariable UUID uuid,
                                   @Parameter(value = "accessToken", required = false) String accessToken,
                                   HttpServletResponse response,
                                   HttpServletRequest request) throws IOException, SQLException, AuthorizeException {
        // Any non-null access token will skip the preauthorize check above so we can
        // quickly check here to see if the feature is even enabled. If it is not, throw
        // an authorize exception.
        if (StringUtils.isNotBlank(accessToken) && !requestACopyEnabled()) {
            throw new AuthorizeException("Access by token is not allowed");
        }
        // Obtain context
        Context context = ContextUtil.obtainContext(request);
        // Find bitstream
        Bitstream bit = bitstreamService.find(context, uuid);

        // If an access token is supplied, authorize it *before* revealing whether the bitstream exists.
        // This must happen prior to the existence check below so that an invalid token always yields the same
        // response (401) regardless of whether the UUID is real. Otherwise the status code becomes an existence
        // oracle, letting an unauthorized caller distinguish an existing restricted bitstream from a nonexistent one.
        // An AuthorizeException will be thrown if the token is invalid, expired, for the wrong bitstream, does not
        // match, or if the bitstream is null (see RequestItemService). Even if eperson is not null and has access,
        // we treat this token as the primary means of authorizing bitstream download access.
        boolean authorizedByAccessToken = false;
        if (StringUtils.isNotBlank(accessToken) && requestACopyEnabled()) {
            requestItemService.authorizeAccessByAccessToken(context, bit, accessToken);
            authorizedByAccessToken = true;
            log.debug("Authorize access by token={} bitstream={}", accessToken, uuid);
        }
        // If an authorization error was encountered it will be rethrown by the above method even if the eperson
        // could technically READ the bitstream normally. This is for consistency and clarify of usage - if we
        // want a fallback we will need to reauthenticate as otherwise any eperson could have supplied a non-blank
        // access token here

        if (bit == null || bit.isDeleted()) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return null;
        }
        // Get EPerson
        EPerson currentUser = context.getCurrentUser();

        // Get bitstream metadata
        Long lastModified = bitstreamService.getLastModified(bit);
        BitstreamFormat format = bit.getFormat(context);
        String mimetype = (format != null && format.getMIMEType() != null)
            ? format.getMIMEType() : "application/octet-stream";
        String name = getBitstreamName(bit, format);
        if (StringUtils.isBlank(request.getHeader("Range"))) {
            //We only log a download request when serving a request without Range header. This is because
            //a browser always sends a regular request first to check for Range support.
            eventService.fireEvent(
                new UsageEvent(
                    UsageEvent.Action.VIEW,
                    request,
                    context,
                    bit));
        }

        // Begin actual bitstream delivery
        try {
            // Check if a citation coverpage is valid for this download
            long filesize = bit.getSizeBytes();
            Boolean citationEnabledForBitstream = citationDocumentService.isCitationEnabledForBitstream(bit, context);
            context.turnOffAuthorisationSystem();

            // Generate a special bitstream resource stream depending on whether we are accessing by token
            // or eperson / group access
            org.dspace.app.rest.utils.BitstreamResource bitstreamResource;
            if (authorizedByAccessToken) {
                // Get input stream using temporary privileged context and re-authorize the token
                bitstreamResource = new org.dspace.app.rest.utils.BitstreamResourceAccessByToken(name, uuid,
                                currentUser != null ? currentUser.getID() : null,
                                context.getSpecialGroupUuids(), citationEnabledForBitstream, accessToken);
            } else {
                // Get input stream using CRIS privileged delivery after the request was authorized
                bitstreamResource =
                        new org.dspace.app.rest.utils.BitstreamResource(name, uuid,
                                currentUser != null ? currentUser.getID() : null,
                                context.getSpecialGroupUuids(), citationEnabledForBitstream, true);
            }

            // Set http headers
            HttpHeadersInitializer httpHeadersInitializer = new HttpHeadersInitializer()
                    .withBufferSize(BUFFER_SIZE)
                    .withFileName(name)
                    .withChecksum(bitstreamResource.getChecksum())
                    .withLength(bitstreamResource.contentLength())
                    .withMimetype(mimetype)
                    .with(request)
                    .with(response);

            // Set last modified in headers
            if (lastModified != null) {
                httpHeadersInitializer.withLastModified(lastModified);
            }

            // Determine if we need to send the file as a download or if the browser can open it inline.
            // By default, all files will be downloaded as that is more secure. File formats will only be opened inline
            // if they are listed in the "webui.content_disposition_inline" config and size is less than the
            // configured "webui.content_disposition_threshold" (default = 8MB)
            long dispositionThreshold = configurationService.getLongProperty("webui.content_disposition_threshold",
                                                                             8388608);
            if (checkFormatForContentDispositionInline(format) &&
                filesize <= dispositionThreshold) {
                httpHeadersInitializer.withDisposition(HttpHeadersInitializer.CONTENT_DISPOSITION_INLINE);
            } else {
                httpHeadersInitializer.withDisposition(HttpHeadersInitializer.CONTENT_DISPOSITION_ATTACHMENT);
            }

            //We have all the data we need, close the connection to the database so that it doesn't stay open during
            //download/streaming
            context.complete();

            //Send the data
            if (httpHeadersInitializer.isValid()) {
                HttpHeaders httpHeaders = httpHeadersInitializer.initialiseHeaders();

                if (RequestMethod.HEAD.name().equals(request.getMethod())) {
                    log.debug("HEAD request - no response body");
                    return ResponseEntity.ok().headers(httpHeaders).build();
                }

                return ResponseEntity.ok().headers(httpHeaders).body(bitstreamResource);
            }

        } catch (ClientAbortException ex) {
            log.debug("Client aborted the request before the download was completed. " +
                          "Client is probably switching to a Range request.", ex);
        } catch (Exception e) {
            throw e;
        } finally {
            context.restoreAuthSystemState();
        }
        return null;
    }

    /**
     * Get the name for attachment disposition headers
     * @param bit bitstream
     * @param format bitstream format
     * @return name
     */
    private String getBitstreamName(Bitstream bit, BitstreamFormat format) {
        String name = bit.getName();
        if (name == null) {
            // give a default name to the file based on the UUID and the primary extension of the format
            name = bit.getID().toString();
            if (format != null && format.getExtensions() != null && format.getExtensions().size() > 0) {
                name += "." + format.getExtensions().get(0);
            }
        }
        return name;
    }

    /**
     * Check for a success or other non-error response message
     * @param response HTTP resposnse
     * @return success or redirection code indication as boolean
     */
    private boolean isNotAnErrorResponse(HttpServletResponse response) {
        Response.Status.Family responseCode = Response.Status.Family.familyOf(response.getStatus());
        return responseCode.equals(Response.Status.Family.SUCCESSFUL)
            || responseCode.equals(Response.Status.Family.REDIRECTION);
    }

    /**
     * Check if a Bitstream of the specified format should be opened inline (i.e. "content-disposition: inline")
     * instead of the default behavior of always downloading (i.e. "content-disposition: attachment").
     * <P>
     * NOTE that downloading via "attachment" is more secure, as the user's browser will not attempt to process or
     * display the file. But, downloading via "inline" may be seen as more user-friendly for common formats.
     * @param format BitstreamFormat
     * @return true if format is configured to be opened inline ("inline"). false if always download ("attachment")
     */
    private boolean checkFormatForContentDispositionInline(BitstreamFormat format) {
        // Undefined or Unknown formats should ALWAYS be downloaded for additional security.
        if (format == null || format.getSupportLevel() == BitstreamFormat.UNKNOWN) {
            return false;
        }

        // Return false for BANNED inline formats. Some formats, especially XML / HTML / Javascript based formats,
        // when loaded inline may be susceptible to XSS attacks. Therefore, we will refuse to allow those formats to be
        // displayed inline for security purposes.
        // NOTE: "+xml" in this list will match any MIME Type that ends in "+xml", as those are XML-based formats.
        List<String> bannedInlineFormats = List.of("text/html", "text/javascript", "text/xml", "application/xml",
                                             "+xml");
        String mimeType = format.getMIMEType();
        if (mimeType == null) {
            return false;
        }
        for (String bannedInlineFormat : bannedInlineFormats) {
            // If our format MIME Type contains one of the banned inline formats, we refuse to display it inline
            if (mimeType.contains(bannedInlineFormat)) {
                return false;
            }
        }

        // Load formats configured to allow inline display
        List<String> formats = List.of(configurationService.
                                                     getArrayProperty("webui.content_disposition_inline"));

        // See if the passed in format's MIME type or file extension is listed.
        boolean inline = formats.contains(mimeType);
        if (!inline) {
            for (String ext : format.getExtensions()) {
                if (formats.contains(ext)) {
                    inline = true;
                    break;
                }
            }
        }
        return inline;
    }

    /**
     * Quick check to see if request a copy is enabled. If not, for safety, we'll deny any downoads
     * @return true or false
     */
    private boolean requestACopyEnabled() {
        // If the feature is not enabled, throw exception
        return configurationService.getProperty("request.item.type") != null;
    }

    /**
     * This method will update the bitstream format of the bitstream that corresponds to the provided bitstream uuid.
     *
     * @param uuid The UUID of the bitstream for which to update the bitstream format
     * @param request  The request object
     * @return The wrapped resource containing the bitstream which in turn contains the bitstream format
     * @throws SQLException       If something goes wrong in the database
     */
    @RequestMapping(method = PUT, consumes = {"text/uri-list"}, value = "format")
    @PreAuthorize("hasPermission(#uuid, 'BITSTREAM','WRITE')")
    @PostAuthorize("returnObject != null")
    public BitstreamResource updateBitstreamFormat(@PathVariable UUID uuid,
                                                   HttpServletRequest request) throws SQLException {

        Context context = obtainContext(request);

        List<BitstreamFormat> bitstreamFormats = utils.constructBitstreamFormatList(request, context);

        if (bitstreamFormats.size() > 1) {
            throw new DSpaceBadRequestException("Only one bitstream format is allowed");
        }

        BitstreamFormat bitstreamFormat = bitstreamFormats.stream().findFirst()
                .orElseThrow(() -> new DSpaceBadRequestException("No valid bitstream format was provided"));

        Bitstream bitstream = bitstreamService.find(context, uuid);

        if (bitstream == null) {
            throw new ResourceNotFoundException("Bitstream with id: " + uuid + " not found");
        }

        bitstream.setFormat(context, bitstreamFormat);

        context.commit();

        BitstreamRest bitstreamRest = converter.toRest(context.reloadEntity(bitstream), utils.obtainProjection());
        return converter.toResource(bitstreamRest);
    }

    /**
     * This method will retrieve the presigned URL for the bitstream that corresponds to the provided UUID.
     * The presigned URL allows direct download from the storage (S3 or local) without going through DSpace.
     *
     * @param uuid The UUID of the bitstream for which to retrieve the presigned URL
     * @param request  The request object
     * @param response The response object
     * @return ResponseEntity containing the presigned URL as JSON, or null if an error occurred
     * @throws SQLException       If something goes wrong in the database
     * @throws IOException        If something goes wrong accessing the storage
     * @throws AuthorizeException If the user is not authorized to access the bitstream
     */
    @RequestMapping(method = RequestMethod.GET, value = "signedurl")
    @PreAuthorize("hasPermission(#uuid, 'BITSTREAM','READ')")
    public ResponseEntity<?> getPresignedUrl(@PathVariable UUID uuid,
                                           HttpServletRequest request,
                                           HttpServletResponse response)
            throws SQLException, IOException, AuthorizeException {

        Context context = obtainContext(request);

        Bitstream bitstream = bitstreamService.find(context, uuid);

        if (bitstream == null) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return null;
        }

        // Fire a download/view event for Solr statistics
        eventService.fireEvent(
            new UsageEvent(
                UsageEvent.Action.VIEW,
                request,
                context,
                bitstream));

        try {
            String presignedUrl = bitstreamStorageService.getPresignedUrl(context, bitstream);
            if (StringUtils.isBlank(presignedUrl)) {
                response.sendError(HttpServletResponse.SC_NOT_FOUND);
                return null;
            }

            // Return the presigned URL as JSON
            Map<String, String> result = new HashMap<>();
            result.put("presignedUrl", presignedUrl);

            log.info("Generated presigned URL for bitstream: {}, StoreNumber: {}, FormatId: {}",
                     bitstream.getID(), bitstream.getStoreNumber(), bitstream.getFormat(context).getID());
            return ResponseEntity.ok(result);

        } catch (Exception e) {
            log.error("Unable to get presigned url for Bitstream with id: " + uuid, e);
            response.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
            return null;
        }
    }
}
