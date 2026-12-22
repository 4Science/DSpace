/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.app.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Set;
import java.util.regex.Pattern;

import jakarta.servlet.Filter;
import org.apache.catalina.filters.RemoteIpFilter;
import org.dspace.app.rest.filter.AllowedHostRemoteIpFilter;
import org.dspace.app.rest.filter.ClientIpHeaderRemoteIpFilter;
import org.dspace.app.rest.filter.TrustedHopsRemoteIpFilter;
import org.dspace.service.ClientInfoService;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

/**
 * Unit test of how {@link WebApplication} configures the RemoteIpFilter.
 */
@RunWith(MockitoJUnitRunner.class)
public class WebApplicationTest {

    @InjectMocks
    private WebApplication webApplication;

    @Mock
    private ClientInfoService clientInfoService;

    @Test
    public void internalProxiesWithoutUseProxies() {
        when(clientInfoService.isUseProxiesEnabled()).thenReturn(false);

        assertNull(WebApplication.internalProxies(clientInfoService));
    }

    @Test
    public void internalProxiesAlwaysIncludeLoopback() {
        when(clientInfoService.isUseProxiesEnabled()).thenReturn(true);
        // e.g. when no trusted proxy could be read from "proxies.trusted.ipranges"
        when(clientInfoService.getTrustedProxiesRegex()).thenReturn(null);

        Pattern internalProxies = Pattern.compile(WebApplication.internalProxies(clientInfoService));
        assertTrue(internalProxies.matcher("127.0.0.1").matches());
        assertTrue(internalProxies.matcher("127.255.255.255").matches());
        assertTrue(internalProxies.matcher("0:0:0:0:0:0:0:1").matches());
        assertFalse(internalProxies.matcher("127.999.0.1").matches());
        assertFalse(internalProxies.matcher("10.0.0.1").matches());
    }

    @Test
    public void internalProxiesIncludeTrustedProxies() {
        when(clientInfoService.isUseProxiesEnabled()).thenReturn(true);
        when(clientInfoService.getTrustedProxiesRegex()).thenReturn("10\\.0\\.0\\.1");

        Pattern internalProxies = Pattern.compile(WebApplication.internalProxies(clientInfoService));
        assertTrue(internalProxies.matcher("10.0.0.1").matches());
        assertTrue(internalProxies.matcher("127.0.0.1").matches());
        assertFalse(internalProxies.matcher("10.0.0.2").matches());
    }

    @Test
    public void remoteIpFilterOnlyWithoutSpringForwardedHeaders() {
        when(clientInfoService.isUseProxiesEnabled()).thenReturn(true);

        assertTrue(webApplication.remoteIpFilterRegistration("NONE").isEnabled());
        assertTrue(webApplication.remoteIpFilterRegistration(" none ").isEnabled());
        // Spring would apply the X-Forwarded-* headers itself, so RemoteIpFilter is not registered as well
        assertFalse(webApplication.remoteIpFilterRegistration("FRAMEWORK").isEnabled());
    }

    @Test
    public void remoteIpFilterTrustsProxiesByAddressByDefault() {
        when(clientInfoService.isUseProxiesEnabled()).thenReturn(true);
        when(clientInfoService.getTrustedProxiesRegex()).thenReturn("10\\.0\\.0\\.1");

        Filter filter = webApplication.remoteIpFilterRegistration("NONE").getFilter();
        assertFalse(filter instanceof TrustedHopsRemoteIpFilter);
        assertTrue(((RemoteIpFilter) filter).getInternalProxies().matcher("10.0.0.1").matches());
    }

    @Test
    public void remoteIpFilterTrustsProxiesByHops() {
        when(clientInfoService.isUseProxiesEnabled()).thenReturn(true);
        when(clientInfoService.getTrustedProxyHops()).thenReturn(2);

        Filter filter = webApplication.remoteIpFilterRegistration("NONE").getFilter();
        assertTrue(filter instanceof TrustedHopsRemoteIpFilter);
        assertEquals(2, ((TrustedHopsRemoteIpFilter) filter).getHops());
        // The trusted proxy addresses are not used
        verify(clientInfoService, never()).getTrustedProxiesRegex();
    }

    @Test
    public void remoteIpFilterReadsTheClientAddressFromAHeader() {
        when(clientInfoService.isUseProxiesEnabled()).thenReturn(true);
        when(clientInfoService.getClientIpHeader()).thenReturn("CloudFront-Viewer-Address");
        // The header takes precedence over the number of proxies
        when(clientInfoService.getTrustedProxyHops()).thenReturn(2);

        Filter filter = webApplication.remoteIpFilterRegistration("NONE").getFilter();
        assertTrue(filter instanceof ClientIpHeaderRemoteIpFilter);
        assertEquals("CloudFront-Viewer-Address", ((ClientIpHeaderRemoteIpFilter) filter).getClientIpHeader());
        // The trusted proxy addresses are not used
        verify(clientInfoService, never()).getTrustedProxiesRegex();
    }

    @Test
    public void remoteIpFilterIgnoresTheClientAddressHeaderWithoutUseProxies() {
        when(clientInfoService.isUseProxiesEnabled()).thenReturn(false);
        when(clientInfoService.getClientIpHeader()).thenReturn("CloudFront-Viewer-Address");

        Filter filter = webApplication.remoteIpFilterRegistration("NONE").getFilter();
        assertFalse(filter instanceof ClientIpHeaderRemoteIpFilter);
        assertNull(((RemoteIpFilter) filter).getInternalProxies());
    }

    @Test
    public void remoteIpFilterOnlyAppliesAllowedHosts() {
        when(clientInfoService.isUseProxiesEnabled()).thenReturn(true);
        when(clientInfoService.getAllowedForwardedHosts()).thenReturn(Set.of("repository.example.org"));

        // Proxies trusted by address
        Filter filter = webApplication.remoteIpFilterRegistration("NONE").getFilter();
        assertTrue(filter instanceof AllowedHostRemoteIpFilter);
        assertEquals(Set.of("repository.example.org"), ((AllowedHostRemoteIpFilter) filter).getAllowedHosts());

        // Proxies trusted by hops
        when(clientInfoService.getTrustedProxyHops()).thenReturn(2);
        filter = webApplication.remoteIpFilterRegistration("NONE").getFilter();
        assertTrue(filter instanceof TrustedHopsRemoteIpFilter);
        assertEquals(Set.of("repository.example.org"), ((AllowedHostRemoteIpFilter) filter).getAllowedHosts());
    }

    @Test
    public void remoteIpFilterIgnoresHopsWithoutUseProxies() {
        when(clientInfoService.isUseProxiesEnabled()).thenReturn(false);
        when(clientInfoService.getTrustedProxyHops()).thenReturn(2);

        Filter filter = webApplication.remoteIpFilterRegistration("NONE").getFilter();
        assertFalse(filter instanceof TrustedHopsRemoteIpFilter);
        assertNull(((RemoteIpFilter) filter).getInternalProxies());
    }
}
