/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.app.rest.filter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.Set;

import jakarta.servlet.http.HttpServletRequest;
import org.apache.catalina.Globals;
import org.junit.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * Unit test of {@link ClientIpHeaderRemoteIpFilter}, run through the actual RemoteIpFilter logic. The setup is the
 * one of AWS CloudFront in front of a load balancer, with the origin request policy forwarding the
 * CloudFront-Viewer-Address header.
 */
public class ClientIpHeaderRemoteIpFilterTest {

    private static final String HEADER = "CloudFront-Viewer-Address";

    private static final String LOAD_BALANCER = "10.0.1.10";

    private static final String CDN_EDGE = "130.176.0.1";

    private static final String CLIENT = "198.51.100.7";

    private static final String SPOOFED = "203.0.113.1";

    private static final Set<String> ALLOWED_HOSTS = Set.of("repository.example.org");

    @Test
    public void clientAddressFromTheHeader() throws Exception {
        MockHttpServletRequest request = request(LOAD_BALANCER);
        request.addHeader(HEADER, CLIENT + ":46532");
        request.addHeader("X-Forwarded-For", CLIENT + ", " + CDN_EDGE);

        HttpServletRequest filtered = filter(request);

        assertEquals(CLIENT, filtered.getRemoteAddr());
        // X-Forwarded-For was consumed by RemoteIpFilter, as the address of the client is the only entry
        assertNull(filtered.getHeader("X-Forwarded-For"));
    }

    @Test
    public void numberOfProxiesDoesNotMatter() throws Exception {
        // The X-Forwarded-For header has any number of entries: it is not used
        for (String forwardedFor : new String[] {CDN_EDGE, CLIENT + ", " + CDN_EDGE,
                                                  SPOOFED + ", " + CLIENT + ", " + CDN_EDGE + ", " + LOAD_BALANCER}) {
            MockHttpServletRequest request = request(LOAD_BALANCER);
            request.addHeader(HEADER, CLIENT + ":46532");
            request.addHeader("X-Forwarded-For", forwardedFor);

            assertEquals(CLIENT, filter(request).getRemoteAddr());
        }
    }

    @Test
    public void spoofedForwardedForIsNotUsed() throws Exception {
        // The client wrote X-Forwarded-For and the CDN sent the real address in its own header
        MockHttpServletRequest request = request(LOAD_BALANCER);
        request.addHeader(HEADER, CLIENT + ":46532");
        request.addHeader("X-Forwarded-For", SPOOFED);

        assertEquals(CLIENT, filter(request).getRemoteAddr());
    }

    @Test
    public void missingHeaderKeepsTheConnectionAddress() throws Exception {
        // e.g. a request which did not go through the CDN: X-Forwarded-For, written by the client, is not trusted
        MockHttpServletRequest request = request(LOAD_BALANCER);
        request.addHeader("X-Forwarded-For", SPOOFED);

        HttpServletRequest filtered = filter(request);

        assertEquals(LOAD_BALANCER, filtered.getRemoteAddr());
        assertNull(filtered.getHeader("X-Forwarded-For"));
    }

    @Test
    public void invalidHeaderKeepsTheConnectionAddress() throws Exception {
        for (String value : new String[] {"unknown", "198.51.100.7:99999", "203.0.113.1, 198.51.100.7", "host:80"}) {
            MockHttpServletRequest request = request(LOAD_BALANCER);
            request.addHeader(HEADER, value);
            request.addHeader("X-Forwarded-For", SPOOFED);

            assertEquals(value, LOAD_BALANCER, filter(request).getRemoteAddr());
        }
    }

    @Test
    public void headerWithSeveralLinesKeepsTheConnectionAddress() throws Exception {
        MockHttpServletRequest request = request(LOAD_BALANCER);
        request.addHeader(HEADER, SPOOFED);
        request.addHeader(HEADER, CLIENT);

        assertEquals(LOAD_BALANCER, filter(request).getRemoteAddr());
    }

    @Test
    public void ipv6ClientAddress() throws Exception {
        MockHttpServletRequest request = request(LOAD_BALANCER);
        request.addHeader(HEADER, "[2001:db8::1]:46532");

        assertEquals("2001:db8::1", filter(request).getRemoteAddr());
    }

    @Test
    public void headerNameIsCaseInsensitive() throws Exception {
        MockHttpServletRequest request = request(LOAD_BALANCER);
        request.addHeader("cloudfront-viewer-address", CLIENT + ":46532");

        assertEquals(CLIENT, filter(request).getRemoteAddr());
    }

    @Test
    public void schemeAndHostApplied() throws Exception {
        MockHttpServletRequest request = request(LOAD_BALANCER);
        request.setServerName("internal.example.org");
        request.addHeader(HEADER, CLIENT + ":46532");
        request.addHeader("X-Forwarded-Proto", "https");
        request.addHeader("X-Forwarded-Host", "repository.example.org");

        HttpServletRequest filtered = filter(request);

        assertEquals(CLIENT, filtered.getRemoteAddr());
        assertEquals(Boolean.TRUE, filtered.getAttribute(Globals.REMOTE_IP_FILTER_SECURE));
        assertEquals("https", filtered.getScheme());
        assertEquals("repository.example.org", filtered.getServerName());
    }

    @Test
    public void spoofedHostIsNotApplied() throws Exception {
        MockHttpServletRequest request = request(LOAD_BALANCER);
        request.setServerName("repository.example.org");
        request.addHeader(HEADER, CLIENT + ":46532");
        request.addHeader("X-Forwarded-Host", "attacker.example.com");

        HttpServletRequest filtered = filter(request);

        assertEquals(CLIENT, filtered.getRemoteAddr());
        assertEquals("repository.example.org", filtered.getServerName());
    }

    @Test(expected = IllegalArgumentException.class)
    public void headerNameRequired() {
        new ClientIpHeaderRemoteIpFilter(" ", ALLOWED_HOSTS);
    }

    @Test(expected = UnsupportedOperationException.class)
    public void internalProxiesCannotBeSet() {
        new ClientIpHeaderRemoteIpFilter(HEADER, ALLOWED_HOSTS).setInternalProxies("10\\.0\\.0\\.1");
    }

    private HttpServletRequest filter(MockHttpServletRequest request) throws Exception {
        // Configured like WebApplication#remoteIpFilter()
        ClientIpHeaderRemoteIpFilter filter = new ClientIpHeaderRemoteIpFilter(HEADER, ALLOWED_HOSTS);
        filter.setRemoteIpHeader("x-forwarded-for");
        filter.setProtocolHeader("x-forwarded-proto");
        filter.setPortHeader("x-forwarded-port");
        filter.setHostHeader("x-forwarded-host");
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        return (HttpServletRequest) chain.getRequest();
    }

    private MockHttpServletRequest request(String remoteAddr) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/server/api");
        request.setRemoteAddr(remoteAddr);
        return request;
    }
}
