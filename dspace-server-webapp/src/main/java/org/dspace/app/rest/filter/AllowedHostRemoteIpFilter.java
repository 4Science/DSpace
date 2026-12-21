/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.app.rest.filter;

import java.io.IOException;
import java.util.Collection;
import java.util.Collections;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.catalina.filters.RemoteIpFilter;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.tomcat.util.http.parser.Host;

/**
 * A {@link RemoteIpFilter} which only applies an X-Forwarded-Host header naming one of the allowed hosts, i.e. the
 * public host names of DSpace.
 * <P>
 * Unlike X-Forwarded-For, the X-Forwarded-Host header is not appended to by the proxies: a proxy which does not set
 * it (e.g. AWS ALB or CloudFront) passes on the value sent by the client. {@link RemoteIpFilter} would then use
 * that value as the server name, so a client could choose the host of every link generated in its response (and
 * of a response stored in a cache in front of DSpace). This filter therefore removes an X-Forwarded-Host header
 * whose host (without port, case insensitive) is not allowed, and the server name then comes from the Host header.
 * A header with several values (a comma separated list) is removed as well.
 */
public class AllowedHostRemoteIpFilter extends RemoteIpFilter {

    private static final Logger log = LogManager.getLogger();

    private final Set<String> allowedHosts;

    /* The header read by RemoteIpFilter for the host, which it does not expose */
    private String hostHeader;

    /**
     * @param allowedHosts the host names (without port) allowed in the X-Forwarded-Host header, compared case
     *                     insensitively; no X-Forwarded-Host header is applied when empty
     */
    public AllowedHostRemoteIpFilter(Collection<String> allowedHosts) {
        this.allowedHosts = allowedHosts == null ? Collections.emptySet()
            : allowedHosts.stream()
                          .filter(StringUtils::isNotBlank)
                          .map(host -> host.trim().toLowerCase(Locale.ROOT))
                          .collect(Collectors.toUnmodifiableSet());
    }

    public Set<String> getAllowedHosts() {
        return allowedHosts;
    }

    @Override
    public void setHostHeader(String hostHeader) {
        super.setHostHeader(hostHeader);
        this.hostHeader = hostHeader;
    }

    @Override
    public void doFilter(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        if (hostHeader != null) {
            String forwardedHost = request.getHeader(hostHeader);
            if (forwardedHost != null && !isAllowedHost(forwardedHost)) {
                // Not logged above debug: any client can send this header
                log.debug("Ignoring {} header {}: not one of the allowed hosts {}", hostHeader, forwardedHost,
                          allowedHosts);
                request = new HeaderOverrideRequest(request, hostHeader, null);
            }
        }
        super.doFilter(request, response, chain);
    }

    /**
     * Whether an X-Forwarded-Host header value names one of the allowed hosts.
     *
     * @param value the header value, e.g. "repository.example.org" or "repository.example.org:443"
     * @return true if allowed, false otherwise (including for an invalid value or a list of values)
     */
    boolean isAllowedHost(String value) {
        String host = StringUtils.trimToEmpty(value);
        if (host.isEmpty() || host.contains(",")) {
            return false;
        }
        try {
            // The same parsing as RemoteIpFilter, which ignores the port
            int portIndex = Host.parse(host);
            if (portIndex > -1) {
                host = host.substring(0, portIndex);
            }
        } catch (IllegalArgumentException e) {
            return false;
        }
        return allowedHosts.contains(host.toLowerCase(Locale.ROOT));
    }
}
