/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.service.impl;

import static org.apache.commons.lang3.StringUtils.ordinalIndexOf;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

import jakarta.servlet.http.HttpServletRequest;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.dspace.core.Utils;
import org.dspace.service.ClientInfoService;
import org.dspace.services.ConfigurationService;
import org.dspace.statistics.util.IPTable;
import org.dspace.util.IpAddressUtils;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Implementation of {@link ClientInfoService} that can provide information on DSpace client requests
 *
 * @author tom dot desair at gmail dot com
 */
public class ClientInfoServiceImpl implements ClientInfoService {

    private static final String X_FORWARDED_FOR_HEADER = "X-Forwarded-For";

    private static final Logger log = LogManager.getLogger();

    private Boolean useProxiesEnabled;

    private final ConfigurationService configurationService;

    /**
     * Sparse HashTable structure to hold IP address ranges of trusted proxies
     */
    private final IPTable trustedProxies;

    /**
     * Name of the header in which a CDN sets the address of the client, or null
     */
    private final String clientIpHeader;

    @Autowired(required = true)
    public ClientInfoServiceImpl(ConfigurationService configurationService) {
        this.configurationService = configurationService;
        this.trustedProxies = parseTrustedProxyRanges();
        this.clientIpHeader = parseClientIpHeader();
    }

    @Override
    public String getClientIp(HttpServletRequest request) {
        return getClientIp(request.getRemoteAddr(), request.getHeader(X_FORWARDED_FOR_HEADER));
    }

    @Override
    public String getClientIp(String remoteIp, String xForwardedForHeaderValue) {
        String ip = remoteIp;

        if (isUseProxiesEnabled()) {
            int hops = getTrustedProxyHops();
            if (clientIpHeader != null) {
                // The client address was read from the header of the CDN when the request came in, and the
                // X-Forwarded-For header is not used: remoteIp is already the client address
                log.debug("Client address read from the {} header, X-Forwarded-For ignored", clientIpHeader);
            } else if (hops > 0) {
                // Proxies trusted by number: the entry appended by the outermost proxy, whatever the addresses
                String xForwardedForIp = IpAddressUtils.getClientAddressFromXForwardedFor(
                        xForwardedForHeaderValue, hops);
                if (StringUtils.isNotBlank(xForwardedForIp)) {
                    ip = xForwardedForIp;
                }
            // Check the sender first: the header of a client that is not a trusted proxy is not read at all
            } else if (StringUtils.isNotBlank(xForwardedForHeaderValue) && isRequestFromTrustedProxy(ip)) {
                String xForwardedForIp = getXForwardedForIpValue(remoteIp, xForwardedForHeaderValue);
                if (StringUtils.isNotBlank(xForwardedForIp)) {
                    ip = xForwardedForIp;
                }
            }

        } else if (StringUtils.isNotBlank(xForwardedForHeaderValue)) {
            log.warn("X-Forwarded-For header sent from client, but useProxies is not enabled. " +
                         "To trust X-Forwarded-For headers, set useProxies=true.");
        }

        if (isIPv4Address(ip)) {
            int ipAnonymizationBytes = getIpAnonymizationBytes();
            if (ipAnonymizationBytes > 0) {
                ip = anonymizeIpAddress(ip, ipAnonymizationBytes);
            }
        }

        return ip;
    }

    @Override
    public boolean isUseProxiesEnabled() {
        if (useProxiesEnabled == null) {
            useProxiesEnabled = configurationService.getBooleanProperty("useProxies", true);
            log.info("Proxies (useProxies) enabled? {}", useProxiesEnabled);
        }

        return useProxiesEnabled;
    }

    /**
     * Parse / Determine trusted proxies based on configuration. "Trusted" proxies are the IP addresses from which we'll
     * allow the X-FORWARDED-FOR header. We don't accept that header from any IP address, as the header could be used
     * to spoof/fake your IP address.
     * <P>
     * If "proxies.trusted.include_ui_ip = true" (which is the default), then we lookup the IP address(es) associated
     * with ${dspace.ui.url}, and append them to the list of trusted proxies. This is necessary to allow the Angular
     * UI server-side rendering (SSR) to send us the X-FORWARDED-FOR header, which it usually uses to specify the
     * original client IP address.
     * <P>
     * If "proxies.trusted.ipranges" configuration is specified, those IP addresses/ranges are also included in the
     * list of trusted proxies.
     * <P>
     * Localhost (127.0.0.1) is ALWAYS included in the list of trusted proxies
     *
     * @return IPTable of trusted IP addresses/ranges, or null if none could be found.
     */
    private IPTable parseTrustedProxyRanges() {
        String localhostIP = "127.0.0.1";
        IPTable ipTable = new IPTable();

        // Get list of trusted proxy IP ranges
        String[] trustedIpRanges = configurationService.getArrayProperty("proxies.trusted.ipranges");
        // Always append localhost (127.0.0.1) to the list of trusted proxies, if not already included
        if (!ArrayUtils.contains(trustedIpRanges, localhostIP)) {
            trustedIpRanges = ArrayUtils.add(trustedIpRanges, localhostIP);
        }
        // Load all IPs into our IP Table. An invalid range is skipped, so that it does not prevent the
        // ranges after it (including localhost) from being loaded
        for (String ipRange : trustedIpRanges) {
            try {
                ipTable.add(ipRange);
            } catch (IPTable.IPFormatException e) {
                log.error("Property 'proxies.trusted.ipranges' contains an invalid IP range", e);
            }
        }

        // Is the UI IP address always trusted (default = true)
        boolean uiIsTrustedProxy = configurationService.getBooleanProperty("proxies.trusted.include_ui_ip", true);

        // As long as the UI is a trusted proxy, determine IP(s) of ${dspace.ui.url}
        if (uiIsTrustedProxy) {
            String uiUrl = configurationService.getProperty("dspace.ui.url");
            // Get any IP address(es) associated with our UI
            String[] uiIpAddresses = Utils.getIPAddresses(uiUrl);

            if (ArrayUtils.isNotEmpty(uiIpAddresses)) {
                try {
                    // Load all UI IPs into our IP Table
                    for (String ipRange : uiIpAddresses) {
                        ipTable.add(ipRange);
                    }
                } catch (IPTable.IPFormatException e) {
                    log.error("IP address lookup for dspace.ui.url={} was invalid and could not be added to trusted" +
                                  " proxies", uiUrl, e);
                }
            }
        }

        // If our IPTable is not empty, log the trusted proxies and return it
        if (!ipTable.isEmpty()) {
            log.info("Trusted proxies (configure via 'proxies.trusted.ipranges'): {}", ipTable);
            return ipTable;
        } else {
            return null;
        }
    }

    /**
     * Whether a request is from a trusted proxy or not. Only returns true if trusted proxies are specified
     * and the ipAddress is contained in those proxies. False in all other cases
     * @param ipAddress IP address to check for
     * @return true if trusted, false otherwise
     */
    @Override
    public boolean isRequestFromTrustedProxy(String ipAddress) {
        try {
            // Only an IP address is checked, as contains() would look up a host name in DNS
            return trustedProxies != null && ipAddress != null && IpAddressUtils.isValidIpAddress(ipAddress)
                && trustedProxies.contains(ipAddress);
        } catch (IPTable.IPFormatException e) {
            log.error("Request contains invalid remote address", e);
            return false;
        }
    }

    @Override
    public String getTrustedProxiesRegex() {
        if (!isUseProxiesEnabled() || trustedProxies == null) {
            return null;
        }
        return trustedProxies.toRegex();
    }

    @Override
    public Set<String> getAllowedForwardedHosts() {
        Set<String> hosts = new LinkedHashSet<>();
        String serverHost = getHost(configurationService.getProperty("dspace.server.url"));
        if (serverHost != null) {
            hosts.add(serverHost);
        } else {
            log.warn("No host could be read from dspace.server.url: the X-Forwarded-Host header is only applied for "
                         + "the hosts in proxies.trusted.forwarded_hosts");
        }
        for (String value : configurationService.getArrayProperty("proxies.trusted.forwarded_hosts")) {
            String host = getHost(value);
            if (host != null) {
                hosts.add(host);
            } else if (StringUtils.isNotBlank(value)) {
                log.warn("Ignoring invalid host '{}' in proxies.trusted.forwarded_hosts", value);
            }
        }
        return Collections.unmodifiableSet(hosts);
    }

    /**
     * The host name of a URL or of a host name with an optional port, in lower case.
     * @param value e.g. "https://repository.example.org/server", "repository.example.org" or
     *              "repository.example.org:8443"
     * @return the host name (e.g. "repository.example.org"), or null when there is none
     */
    private String getHost(String value) {
        String trimmed = StringUtils.trimToNull(value);
        if (trimmed == null) {
            return null;
        }
        try {
            String host = new URI(trimmed.contains("://") ? trimmed : "http://" + trimmed).getHost();
            return host == null ? null : host.toLowerCase(Locale.ROOT);
        } catch (URISyntaxException e) {
            return null;
        }
    }

    @Override
    public String getClientIpHeader() {
        return isUseProxiesEnabled() ? clientIpHeader : null;
    }

    /**
     * Read the "proxies.trusted.client_ip_header" property.
     * @return the name of the header, or null when it is not set or not a valid header name
     */
    private String parseClientIpHeader() {
        String header = StringUtils.trimToNull(configurationService.getProperty("proxies.trusted.client_ip_header"));
        if (header == null) {
            return null;
        }
        if (!header.matches("[A-Za-z0-9-]+")) {
            log.warn("Ignoring proxies.trusted.client_ip_header={}: it is not a valid header name", header);
            return null;
        }
        if (X_FORWARDED_FOR_HEADER.equalsIgnoreCase(header)) {
            log.warn("Ignoring proxies.trusted.client_ip_header={}: it holds a list of addresses, which the client "
                         + "can write to. Use proxies.trusted.hops instead", header);
            return null;
        }
        if (getTrustedProxyHops() > 0) {
            log.warn("proxies.trusted.hops is not used while proxies.trusted.client_ip_header is set");
        }
        return header;
    }

    @Override
    public int getTrustedProxyHops() {
        int hops = configurationService.getIntProperty("proxies.trusted.hops", 0);
        if (hops < 0) {
            log.warn("Ignoring proxies.trusted.hops={}: the number of trusted proxy hops cannot be negative", hops);
            return 0;
        }
        return hops;
    }
    /**
     * Get the first X-FORWARDED-FOR header value which does not match the IP or another proxy IP. This is the most
     * likely client IP address when proxies are in use.
     * <P>
     * NOTE: This method does NOT validate the X-FORWARDED-FOR header value is accurate, so be aware this header
     * could contain a spoofed value. Therefore, any code calling this method should verify the source is somehow
     * trusted, e.g. by using isRequestFromTrustedProxy() or similar.
     * @param remoteIp remote IP address
     * @param xForwardedForValue X-FORWARDED-FOR header value passed by that address
     * @return likely client IP address from X-FORWARDED-FOR header
     */
    private String getXForwardedForIpValue(String remoteIp, String xForwardedForValue) {
        String ip = null;

        /* This header is a comma delimited list */
        String headerValue = StringUtils.trimToEmpty(xForwardedForValue);
        for (String xfip : headerValue.split(",")) {
            xfip = xfip.trim();
            /* proxy itself will sometime populate this header with the same value in
               remote address. ordering in spec is vague, we'll just take the last
               not equal to the proxy
            */
            if (!StringUtils.equals(remoteIp, xfip) && StringUtils.isNotBlank(xfip)
                    // if we have trusted proxies, we'll assume that they are not the client IP
                    && !isRequestFromTrustedProxy(xfip)) {
                ip = xfip;
            }
        }

        return IpAddressUtils.isValidIpAddress(ip) ? ip : null;
    }

    /**
     * Anonymize the given IP address by setting the last specified bytes to 0.
     * @param  ipAddress the ip address to be anonymized
     * @param  bytes     the number of bytes to be set to 0
     * @return           the modified ip address
     */
    private String anonymizeIpAddress(String ipAddress, int bytes) {

        if (bytes > 4) {
            log.warn("It is not possible to anonymize {} bytes of an IPv4 address.", bytes);
            return ipAddress;
        }

        if (bytes == 4) {
            return "0.0.0.0";
        }

        String zeroSuffix = StringUtils.repeat(".0", bytes);
        return removeLastBytes(ipAddress, bytes) + zeroSuffix;

    }

    private String removeLastBytes(String ipAddress, int bytes) {
        return ipAddress.substring(0, ordinalIndexOf(ipAddress, ".", 4 - bytes));
    }

    private int getIpAnonymizationBytes() {
        return configurationService.getIntProperty("client.ip-anonymization.parts", 0);
    }

    private boolean isIPv4Address(String ipAddress) {
        return IpAddressUtils.isIpv4Address(ipAddress);
    }
}
