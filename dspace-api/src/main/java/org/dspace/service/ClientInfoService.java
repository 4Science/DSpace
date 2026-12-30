/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.service;

import java.util.Set;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Service that can be used to retrieve information about DSpace clients
 */
public interface ClientInfoService {

    /**
     * Get the client IP of this request taking into account the X-Forwarded-For header and the "useProxies" setting
     * @param request The client HTTP request
     * @return The IP address of the originating client
     */
    String getClientIp(HttpServletRequest request);

    /**
     * Get the client IP of this request taking into account the X-Forwarded-For header and the "useProxies" setting
     * @param remoteIp the remote address of the current request
     * @param xForwardedForHeaderValue The value of the X-Forwarded-For header
     * @return The IP address of the originating client
     */
    String getClientIp(String remoteIp, String xForwardedForHeaderValue);

    /**
     * Does DSpace take into account HTTP proxy headers or not
     * @return true if this is the case, false otherwise
     */
    boolean isUseProxiesEnabled();

    /**
     * Whether a request is from a trusted proxy or not. Only returns true if trusted proxies are specified
     * and the ipAddress is contained in those proxies. False in all other cases
     * @param ipAddress IP address to check for
     * @return true if trusted, false otherwise
     */
    boolean isRequestFromTrustedProxy(String ipAddress);

    /**
     * Get the trusted proxies as a regular expression, for components that are configured with a pattern of
     * addresses. When "useProxies" is enabled, the expression matches an IPv4 address (in its canonical
     * dotted-quad form, e.g. 10.1.0.1 and not 10.01.0.1) exactly when
     * {@link #isRequestFromTrustedProxy(String)} is true for it.
     * @return the regular expression, or null if no proxy is trusted (e.g. because "useProxies" is disabled)
     */
    String getTrustedProxiesRegex();


    /**
     * Get the number of proxies in front of DSpace (configured via "proxies.trusted.hops"), for when the proxies
     * are trusted by their number instead of by their addresses (e.g. behind a CDN such as AWS CloudFront, whose
     * addresses cannot be listed). The client address of a request is then the X-Forwarded-For entry appended by
     * the outermost proxy, whatever the proxy addresses. The two ways of trusting the proxies are exclusive: when
     * this number is set, "proxies.trusted.ipranges" and "proxies.trusted.include_ui_ip" are not used to resolve
     * the client address.
     * @return the number of trusted proxy hops, or 0 (the default) when the proxies are trusted by address
     */
    int getTrustedProxyHops();
    /**
     * Get the name of the header in which a CDN or proxy in front of DSpace sets the address of the client
     * (configured via "proxies.trusted.client_ip_header"), e.g. CloudFront-Viewer-Address (AWS CloudFront),
     * CF-Connecting-IP (Cloudflare), True-Client-IP (Akamai) or Fastly-Client-IP (Fastly). Such a header holds a
     * single address, which the CDN replaces when the viewer sends the same header, so it cannot be forged by a
     * client going through the CDN, whatever the number of proxies behind it. When it is set, the client address is
     * read from this header only: X-Forwarded-For, "proxies.trusted.hops" and "proxies.trusted.ipranges" are not
     * used to resolve it, and the connection address is used when the header is missing or invalid.
     * @return the name of the header, or null (the default) when the client address is not read from a header
     */
    String getClientIpHeader();

    /**
     * Get the host names that a proxy may send in the X-Forwarded-Host header, i.e. the public host names of
     * DSpace: the host of "dspace.server.url" and those listed in "proxies.trusted.forwarded_hosts". An
     * X-Forwarded-Host header naming another host is ignored, as it may come from the client.
     * @return the allowed host names, in lower case and without port
     */
    Set<String> getAllowedForwardedHosts();
}
