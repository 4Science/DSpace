/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.app.rest.filter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.Set;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * Unit test of {@link AllowedHostRemoteIpFilter}, run through the actual RemoteIpFilter logic, with the proxies
 * trusted by address (a load balancer in 10.0.0.0/16).
 */
public class AllowedHostRemoteIpFilterTest {

    private static final String INTERNAL_PROXIES = "10\\.0\\.\\d{1,3}\\.\\d{1,3}";

    private static final String LOAD_BALANCER = "10.0.1.10";

    private static final String CLIENT = "198.51.100.7";

    /* The Host header sent by the load balancer, used when X-Forwarded-Host is not applied */
    private static final String HOST = "repository.example.org";

    private static final Set<String> ALLOWED_HOSTS = Set.of("repository.example.org", "alias.example.org");

    @Test
    public void allowedHostIsApplied() throws Exception {
        assertEquals("alias.example.org", filter(ALLOWED_HOSTS, LOAD_BALANCER, "alias.example.org").getServerName());
    }

    @Test
    public void spoofedHostIsNotApplied() throws Exception {
        HttpServletRequest request = filter(ALLOWED_HOSTS, LOAD_BALANCER, "attacker.example.com");

        assertEquals(HOST, request.getServerName());
        assertNull(request.getHeader("X-Forwarded-Host"));
        // The other forwarded headers are still applied
        assertEquals(CLIENT, request.getRemoteAddr());
        assertEquals("https", request.getScheme());
    }

    @Test
    public void allowedHostWithPortOrInUpperCase() throws Exception {
        assertEquals("alias.example.org",
                     filter(ALLOWED_HOSTS, LOAD_BALANCER, "alias.example.org:8443").getServerName());
        assertEquals("ALIAS.example.org", filter(ALLOWED_HOSTS, LOAD_BALANCER, "ALIAS.example.org").getServerName());
    }

    @Test
    public void hostListIsNotApplied() throws Exception {
        // e.g. a proxy which appends to the header, after a value sent by the client
        assertEquals(HOST,
                     filter(ALLOWED_HOSTS, LOAD_BALANCER, "attacker.example.com, alias.example.org").getServerName());
    }

    @Test
    public void withoutAllowedHostsNoHostIsApplied() throws Exception {
        assertEquals(HOST, filter(Collections.emptySet(), LOAD_BALANCER, "alias.example.org").getServerName());
        assertEquals(HOST, filter(null, LOAD_BALANCER, "alias.example.org").getServerName());
    }

    @Test
    public void requestNotFromTrustedProxyIsLeftAsIs() throws Exception {
        HttpServletRequest request = filter(ALLOWED_HOSTS, CLIENT, "alias.example.org");

        assertEquals(HOST, request.getServerName());
        assertEquals(CLIENT, request.getRemoteAddr());
    }

    @Test
    public void isAllowedHost() {
        AllowedHostRemoteIpFilter filter = new AllowedHostRemoteIpFilter(Arrays.asList(" Repository.Example.org ",
                                                                                         "", null, "[2001:db8::1]"));

        assertEquals(Set.of("repository.example.org", "[2001:db8::1]"), filter.getAllowedHosts());
        assertTrue(filter.isAllowedHost("repository.example.org"));
        assertTrue(filter.isAllowedHost(" REPOSITORY.example.org:443 "));
        assertTrue(filter.isAllowedHost("[2001:db8::1]:8080"));
        assertFalse(filter.isAllowedHost("attacker.example.com"));
        assertFalse(filter.isAllowedHost("repository.example.org.attacker.example.com"));
        assertFalse(filter.isAllowedHost("repository.example.org, attacker.example.com"));
        assertFalse(filter.isAllowedHost(""));
        assertFalse(filter.isAllowedHost("repository.example.org:notaport"));
    }

    private HttpServletRequest filter(Set<String> allowedHosts, String remoteAddr, String xForwardedHost)
        throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/server/api");
        request.setRemoteAddr(remoteAddr);
        request.setServerName(HOST);
        request.addHeader("X-Forwarded-For", CLIENT);
        request.addHeader("X-Forwarded-Proto", "https");
        request.addHeader("X-Forwarded-Host", xForwardedHost);

        // Configured like WebApplication#remoteIpFilter()
        AllowedHostRemoteIpFilter filter = new AllowedHostRemoteIpFilter(allowedHosts);
        filter.setInternalProxies(INTERNAL_PROXIES);
        filter.setRemoteIpHeader("x-forwarded-for");
        filter.setProtocolHeader("x-forwarded-proto");
        filter.setPortHeader("x-forwarded-port");
        filter.setHostHeader("x-forwarded-host");
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        return (HttpServletRequest) chain.getRequest();
    }
}
