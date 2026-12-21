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

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import jakarta.servlet.http.HttpServletRequest;
import org.apache.catalina.Globals;
import org.junit.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * Unit test of {@link TrustedHopsRemoteIpFilter}, run through the actual RemoteIpFilter logic. The setup is the
 * one of a CDN in front of a load balancer (2 hops).
 */
public class TrustedHopsRemoteIpFilterTest {

    private static final String LOAD_BALANCER = "10.0.1.10";

    private static final String CDN_EDGE = "130.176.0.1";

    private static final String CLIENT = "198.51.100.7";

    private static final String SPOOFED = "203.0.113.1";

    private static final Set<String> ALLOWED_HOSTS = Set.of("repository.example.org");

    @Test
    public void clientAddressBehindTheProxies() throws Exception {
        HttpServletRequest request = filter(2, LOAD_BALANCER, CLIENT + ", " + CDN_EDGE);

        assertEquals(CLIENT, request.getRemoteAddr());
        assertNull(request.getHeader("X-Forwarded-For"));
    }

    @Test
    public void spoofedEntriesAreNotUsed() throws Exception {
        // The client sent its own X-Forwarded-For header, which the CDN and the load balancer appended to
        HttpServletRequest request = filter(2, LOAD_BALANCER, SPOOFED + ", " + CLIENT + ", " + CDN_EDGE);

        assertEquals(CLIENT, request.getRemoteAddr());
        assertNull(request.getHeader("X-Forwarded-For"));
    }

    @Test
    public void proxyAddressesAreNotChecked() throws Exception {
        // Any connection address, and internal addresses in the header: the hops are counted
        assertEquals(CLIENT, filter(2, "192.0.2.99", CLIENT + ", " + CDN_EDGE).getRemoteAddr());
        assertEquals("10.0.5.5", filter(2, LOAD_BALANCER, "10.0.5.5, " + CDN_EDGE).getRemoteAddr());
        assertEquals("127.0.0.1", filter(1, LOAD_BALANCER, "127.0.0.1").getRemoteAddr());
    }

    @Test
    public void angularServerSideRendering() throws Exception {
        // The SSR forwards the header it received from the load balancer as is, and connects itself
        HttpServletRequest request = filter(2, "10.0.3.30", SPOOFED + ", " + CLIENT + ", " + CDN_EDGE);

        assertEquals(CLIENT, request.getRemoteAddr());
    }

    @Test
    public void multipleHeaderLines() throws Exception {
        MockHttpServletRequest request = request(LOAD_BALANCER);
        request.addHeader("X-Forwarded-For", SPOOFED + ", " + CLIENT);
        request.addHeader("X-Forwarded-For", CDN_EDGE);

        assertEquals(CLIENT, filter(2, request).getRemoteAddr());
    }

    @Test
    public void fewerEntriesThanHops() throws Exception {
        // Not every expected proxy appended an entry: the header is not trusted and the connection address is kept
        assertEquals(LOAD_BALANCER, filter(3, LOAD_BALANCER, CLIENT + ", " + CDN_EDGE).getRemoteAddr());
    }

    @Test
    public void spoofedOldestEntryWithFewerEntriesThanHops() throws Exception {
        // A path with fewer appends than configured must not fall back to the client-controlled leftmost entry
        assertEquals(LOAD_BALANCER, filter(3, LOAD_BALANCER, SPOOFED + ", " + CLIENT).getRemoteAddr());
    }

    @Test
    public void invalidClientAddressesAreNotTrusted() throws Exception {
        assertEquals(LOAD_BALANCER, filter(1, LOAD_BALANCER, "unknown").getRemoteAddr());
        assertEquals(LOAD_BALANCER, filter(1, LOAD_BALANCER, "198.51.100.7:443").getRemoteAddr());
        assertEquals(LOAD_BALANCER, filter(1, LOAD_BALANCER, "[2001:db8::1]").getRemoteAddr());
        assertEquals(LOAD_BALANCER, filter(1, LOAD_BALANCER, "not-an-ip").getRemoteAddr());
    }

    @Test
    public void validIpv6ClientAddressIsAccepted() throws Exception {
        assertEquals("2001:db8::1", filter(1, LOAD_BALANCER, "2001:db8::1").getRemoteAddr());
    }

    @Test
    public void withoutHeaderTheConnectionAddress() throws Exception {
        MockHttpServletRequest request = request(LOAD_BALANCER);

        HttpServletRequest filtered = filter(2, request);

        assertEquals(LOAD_BALANCER, filtered.getRemoteAddr());
        assertNull(filtered.getHeader("X-Forwarded-For"));
    }

    @Test
    public void schemeAndHostApplied() throws Exception {
        MockHttpServletRequest request = request(LOAD_BALANCER);
        request.addHeader("X-Forwarded-For", CLIENT + ", " + CDN_EDGE);
        request.addHeader("X-Forwarded-Proto", "https");
        request.addHeader("X-Forwarded-Host", "repository.example.org");

        HttpServletRequest filtered = filter(2, request);

        assertEquals(CLIENT, filtered.getRemoteAddr());
        // RemoteIpFilter marks the request as secure with an attribute, read by Tomcat's own request (not by a mock)
        assertEquals(Boolean.TRUE, filtered.getAttribute(Globals.REMOTE_IP_FILTER_SECURE));
        assertEquals("https", filtered.getScheme());
        assertEquals("repository.example.org", filtered.getServerName());
    }

    @Test
    public void spoofedHostIsNotApplied() throws Exception {
        // The client sends X-Forwarded-Host, which the CDN and the load balancer pass on as it is
        MockHttpServletRequest request = request(LOAD_BALANCER);
        request.setServerName("repository.example.org");
        request.addHeader("X-Forwarded-For", CLIENT + ", " + CDN_EDGE);
        request.addHeader("X-Forwarded-Proto", "https");
        request.addHeader("X-Forwarded-Host", "attacker.example.com");

        HttpServletRequest filtered = filter(2, request);

        assertEquals(CLIENT, filtered.getRemoteAddr());
        assertEquals("https", filtered.getScheme());
        assertEquals("repository.example.org", filtered.getServerName());
        assertNull(filtered.getHeader("X-Forwarded-Host"));
    }

    @Test
    public void getClientAddress() {
        List<String> entries = Arrays.asList("203.0.113.1", "198.51.100.7", "130.176.0.1");
        assertNull(TrustedHopsRemoteIpFilter.getClientAddress(Collections.emptyList(), 2));
        assertEquals("198.51.100.7", TrustedHopsRemoteIpFilter.getClientAddress(entries, 2));
        assertEquals("130.176.0.1", TrustedHopsRemoteIpFilter.getClientAddress(entries, 1));
        assertEquals("203.0.113.1", TrustedHopsRemoteIpFilter.getClientAddress(entries, 3));
        // Fewer entries than hops: fail closed instead of returning the oldest (client-controlled) entry
        assertNull(TrustedHopsRemoteIpFilter.getClientAddress(entries, 5));
        // Invalid selected entry: fail closed
        assertNull(TrustedHopsRemoteIpFilter.getClientAddress(
                Arrays.asList("203.0.113.1", "unknown", "130.176.0.1"), 2));
    }

    @Test(expected = IllegalArgumentException.class)
    public void atLeastOneHop() {
        new TrustedHopsRemoteIpFilter(0, ALLOWED_HOSTS);
    }

    @Test(expected = UnsupportedOperationException.class)
    public void internalProxiesCannotBeSet() {
        new TrustedHopsRemoteIpFilter(2, ALLOWED_HOSTS).setInternalProxies("10\\.0\\.0\\.1");
    }

    private HttpServletRequest filter(int hops, String remoteAddr, String xForwardedFor) throws Exception {
        MockHttpServletRequest request = request(remoteAddr);
        request.addHeader("X-Forwarded-For", xForwardedFor);
        return filter(hops, request);
    }

    private HttpServletRequest filter(int hops, MockHttpServletRequest request) throws Exception {
        // Configured like WebApplication#remoteIpFilter()
        TrustedHopsRemoteIpFilter filter = new TrustedHopsRemoteIpFilter(hops, ALLOWED_HOSTS);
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
