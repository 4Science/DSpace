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
import org.dspace.util.IpAddressUtils;

/**
 * A {@link RemoteIpFilter} which trusts a fixed number of proxy hops in front of DSpace, instead of a list of
 * proxy addresses. This is for proxies whose addresses cannot be listed, e.g. the edge servers of a CDN such as
 * AWS CloudFront, which use a large and changing set of addresses.
 * <P>
 * Every proxy appends to the X-Forwarded-For header the address it received the request from, and DSpace receives
 * the request from the last proxy. With {@code hops} proxies, the client address is therefore the {@code hops}-th
 * address counting back from the connection: the right-most X-Forwarded-For entry is the first one before the
 * connection, so the client address is the entry at position {@code hops - 1} from the right. The entries before
 * it were written by the client itself and are ignored, so the client cannot choose its address. When the header has
 * fewer entries than that, or the selected entry is not a valid IP address, the header is not trusted and the
 * connection address is used instead.
 * <P>
 * For example, with 2 hops (client, CloudFront, load balancer, DSpace), the header
 * {@code "203.0.113.1, 198.51.100.7, 130.176.0.1"} sent by the load balancer resolves to {@code 198.51.100.7}:
 * {@code 130.176.0.1} is the CloudFront edge server and {@code 203.0.113.1} was sent by the client.
 * <P>
 * No proxy address is checked, so every request is considered to come through those proxies, and its
 * X-Forwarded-Proto and X-Forwarded-Port headers are applied as well, and its X-Forwarded-Host header when it names
 * an allowed host (see {@link AllowedHostRemoteIpFilter}). This prevents IP spoofing only if the proxies cannot be
 * bypassed, i.e. DSpace can only be reached through them: a client connecting to an inner proxy directly, or to
 * DSpace, chooses its address and the scheme of the generated links.
 */
public class TrustedHopsRemoteIpFilter extends AllowedHostRemoteIpFilter {

    /* Matches any address: no proxy address is checked, the hops are counted instead */
    private static final String ANY_ADDRESS = ".*";

    private final int hops;

    /**
     * @param hops         the number of proxies in front of DSpace, at least 1
     * @param allowedHosts the host names allowed in the X-Forwarded-Host header, see
     *                     {@link AllowedHostRemoteIpFilter}
     */
    public TrustedHopsRemoteIpFilter(int hops, Collection<String> allowedHosts) {
        super(allowedHosts);
        if (hops < 1) {
            throw new IllegalArgumentException("The number of trusted proxy hops must be at least 1: " + hops);
        }
        this.hops = hops;
        // Every request is processed. The X-Forwarded-For header given to RemoteIpFilter only holds the client
        // address (see doFilter), which is then used as it is: an internal proxy entry is not skipped, and is the
        // client address when it is the only one.
        super.setInternalProxies(ANY_ADDRESS);
    }

    public int getHops() {
        return hops;
    }

    /**
     * The trusted proxies are counted, not matched by address: the internal proxies cannot be changed.
     */
    @Override
    public void setInternalProxies(String internalProxies) {
        throw new UnsupportedOperationException("The proxies are trusted by hops, not by address");
    }

    @Override
    public void setTrustedProxies(String trustedProxies) {
        throw new UnsupportedOperationException("The proxies are trusted by hops, not by address");
    }

    @Override
    public void doFilter(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        String headerName = getRemoteIpHeader();
        List<String> headerValues = Collections.list(request.getHeaders(headerName));
        String clientAddress = IpAddressUtils.getClientAddressFromXForwardedFor(headerValues, hops);
        // The X-Forwarded-For header given to RemoteIpFilter only holds the client address (or is absent)
        super.doFilter(new HeaderOverrideRequest(request, headerName, clientAddress), response, chain);
    }

    /**
     * The client address in an X-Forwarded-For header, behind the given number of proxies. The header is not
     * trusted and null is returned when it has fewer entries than hops or the selected entry is not a valid IP
     * address.
     *
     * @param entries the X-Forwarded-For entries, from the oldest (left) to the newest (right)
     * @param hops    the number of proxies in front of DSpace
     * @return the client address, or null when the header cannot be trusted
     */
    static String getClientAddress(List<String> entries, int hops) {
        return IpAddressUtils.getClientAddressFromXForwardedFor(entries, hops);
    }
}
