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
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.catalina.filters.RemoteIpFilter;
import org.apache.commons.lang3.StringUtils;
import org.dspace.util.IpAddressUtils;

/**
 * A {@link RemoteIpFilter} which reads the client address from a header set by the CDN in front of DSpace, e.g.
 * {@code CloudFront-Viewer-Address} (AWS CloudFront), {@code CF-Connecting-IP} (Cloudflare),
 * {@code True-Client-IP} (Akamai) or {@code Fastly-Client-IP} (Fastly), instead of the X-Forwarded-For header.
 * <P>
 * X-Forwarded-For is a list that every proxy appends to and that the client can write to, so the client address
 * can only be told by counting the proxies from the right. The header of a CDN holds a single address, which the CDN
 * sets from the connection of the viewer and replaces when the viewer sends the same header: the client cannot
 * choose it, whatever the number of proxies between the CDN and DSpace (an ALB, an ingress controller, an
 * interceptor...), so there is no number to count and keep in line with the infrastructure.
 * <P>
 * The value may carry the source port ({@code CloudFront-Viewer-Address} is {@code 198.51.100.10:46532}), see
 * {@link IpAddressUtils#getClientAddressFromHeader(List)}. When the header is missing or invalid the client
 * address is not trusted and the connection address is used instead. The X-Forwarded-For header is never used for
 * the client address.
 * <P>
 * No proxy address is checked, so every request is considered to come through the CDN, and its X-Forwarded-Proto
 * and X-Forwarded-Port headers are applied as well, and its X-Forwarded-Host header when it names an allowed host
 * (see {@link AllowedHostRemoteIpFilter}). This prevents IP spoofing only if DSpace can only be reached through the
 * CDN: a client connecting to the load balancer or to DSpace directly chooses its address by sending the header
 * itself, and the scheme of the generated links.
 */
public class ClientIpHeaderRemoteIpFilter extends AllowedHostRemoteIpFilter {

    /* Matches any address: no proxy address is checked */
    private static final String ANY_ADDRESS = ".*";

    private final String clientIpHeader;

    /**
     * @param clientIpHeader the name of the header in which the CDN sets the client address
     * @param allowedHosts   the host names allowed in the X-Forwarded-Host header, see
     *                       {@link AllowedHostRemoteIpFilter}
     */
    public ClientIpHeaderRemoteIpFilter(String clientIpHeader, Collection<String> allowedHosts) {
        super(allowedHosts);
        if (StringUtils.isBlank(clientIpHeader)) {
            throw new IllegalArgumentException("The name of the client address header cannot be blank");
        }
        this.clientIpHeader = clientIpHeader.trim();
        // Every request is processed. The X-Forwarded-For header given to RemoteIpFilter only holds the client
        // address (see doFilter), which is then used as it is
        super.setInternalProxies(ANY_ADDRESS);
    }

    public String getClientIpHeader() {
        return clientIpHeader;
    }

    /**
     * The trusted proxies are not matched by address: the internal proxies cannot be changed.
     */
    @Override
    public void setInternalProxies(String internalProxies) {
        throw new UnsupportedOperationException("The client address is read from a header, not from proxies");
    }

    @Override
    public void setTrustedProxies(String trustedProxies) {
        throw new UnsupportedOperationException("The client address is read from a header, not from proxies");
    }

    @Override
    public void doFilter(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        List<String> headerValues = Collections.list(request.getHeaders(clientIpHeader));
        String clientAddress = IpAddressUtils.getClientAddressFromHeader(headerValues);
        // The X-Forwarded-For header given to RemoteIpFilter only holds the client address (or is absent): what the
        // client wrote in it is dropped
        super.doFilter(new HeaderOverrideRequest(request, getRemoteIpHeader(), clientAddress), response, chain);
    }
}
