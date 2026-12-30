/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.service.impl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import java.util.Set;
import java.util.regex.Pattern;

import org.dspace.AbstractDSpaceTest;
import org.dspace.core.Utils;
import org.dspace.service.ClientInfoService;
import org.dspace.services.ConfigurationService;
import org.dspace.services.factory.DSpaceServicesFactory;
import org.dspace.statistics.util.DummyHttpServletRequest;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

/**
 * Unit test class for the {@link ClientInfoServiceImpl} class which implements
 * the {@link ClientInfoService} interface
 *
 * @author tom dot desair at gmail dot com
 */
public class ClientInfoServiceImplTest extends AbstractDSpaceTest {

    private ClientInfoService clientInfoService;

    private ConfigurationService configurationService;

    @Before
    public void init() {
        configurationService = DSpaceServicesFactory.getInstance().getConfigurationService();
    }

    @Test
    public void getClientIpFromRequest() {
        configurationService.setProperty("useProxies", true);
        configurationService.setProperty("proxies.trusted.ipranges", "1.2.3");

        clientInfoService = new ClientInfoServiceImpl(configurationService);

        DummyHttpServletRequest req = new DummyHttpServletRequest();
        req.setAddress("1.2.3.4");
        req.addHeader("X-Forwarded-For", "192.168.1.24");

        // Ensure X-Forwarded-For trusted from an IP in that trusted range
        assertEquals("192.168.1.24", clientInfoService.getClientIp(req));
    }

    @Test
    public void getClientIpWithTrustedProxy() {
        configurationService.setProperty("useProxies", true);
        configurationService.setProperty("proxies.trusted.ipranges", "1.2.3");

        clientInfoService = new ClientInfoServiceImpl(configurationService);

        String remoteIp = "1.2.3.4";
        String xForwardedFor = "192.168.1.24";

        // Ensure X-Forwarded-For trusted from an IP in that trusted range
        assertEquals("192.168.1.24",
                clientInfoService.getClientIp(remoteIp, xForwardedFor));

        // Ensure X-Forwarded-For also ALWAYS trusted from localhost
        assertEquals("192.168.1.24",
                     clientInfoService.getClientIp("127.0.0.1", xForwardedFor));
    }

    @Test
    public void getClientIpReadsHeaderOnlyFromTrustedProxy() {
        configurationService.setProperty("useProxies", true);
        configurationService.setProperty("proxies.trusted.ipranges", "1.2.3");

        clientInfoService = spy(new ClientInfoServiceImpl(configurationService));

        // The X-Forwarded-For values of a client that is not a trusted proxy are not even looked at
        assertEquals("198.51.100.7", clientInfoService.getClientIp("198.51.100.7", "192.0.2.10, 192.0.2.11"));
        verify(clientInfoService, never()).isRequestFromTrustedProxy("192.0.2.10");
        verify(clientInfoService, never()).isRequestFromTrustedProxy("192.0.2.11");
    }

    @Test
    public void isRequestFromTrustedProxyOnlyForIpAddresses() {
        configurationService.setProperty("useProxies", true);
        configurationService.setProperty("proxies.trusted.ipranges", "1.2.3");

        clientInfoService = new ClientInfoServiceImpl(configurationService);

        assertTrue(clientInfoService.isRequestFromTrustedProxy("127.0.0.1"));
        // A host name is not looked up, even one that resolves to a trusted address
        assertFalse(clientInfoService.isRequestFromTrustedProxy("localhost"));
        assertFalse(clientInfoService.isRequestFromTrustedProxy(null));
    }


    @Test
    public void getClientIpWithUntrustedProxy() {
        configurationService.setProperty("useProxies", true);
        configurationService.setProperty("proxies.trusted.ipranges", "192.168.1.1");

        clientInfoService = new ClientInfoServiceImpl(configurationService);

        String remoteIp = "10.24.64.14";
        String xForwardedFor = "192.168.1.24";

        // Ensure X-Forwarded-For value is NOT trusted & instead remote IP is used
        assertEquals("10.24.64.14",
                clientInfoService.getClientIp(remoteIp, xForwardedFor));
    }

    @Test
    public void getClientIpWithMultipleTrustedProxies() {
        configurationService.setProperty("useProxies", true);
        configurationService.setProperty("proxies.trusted.ipranges", "1.2.3,192.168.1");

        clientInfoService = new ClientInfoServiceImpl(configurationService);

        String remoteIp = "1.2.3.4";
        String xForwardedFor = "10.24.64.14, 192.168.1.24";

        // Ensure first X-Forwarded-For value is returned
        assertEquals("10.24.64.14",
                clientInfoService.getClientIp(remoteIp, xForwardedFor));

        xForwardedFor = "192.168.1.24, 10.24.64.14";

        // Ensure second X-Forwarded-For value is returned (as first is listed as a trusted proxy & is ignored)
        assertEquals("10.24.64.14",
                clientInfoService.getClientIp(remoteIp, xForwardedFor));
    }

    @Test
    public void getTrustedProxiesRegex() {
        configurationService.setProperty("useProxies", true);
        configurationService.setProperty("proxies.trusted.ipranges", "172.16.0.0/12,10.0.0.5-10.0.0.9");
        configurationService.setProperty("proxies.trusted.include_ui_ip", false);
        try {
            clientInfoService = new ClientInfoServiceImpl(configurationService);
            Pattern trustedProxies = Pattern.compile(clientInfoService.getTrustedProxiesRegex());

            // Localhost is always trusted
            assertTrue(trustedProxies.matcher("127.0.0.1").matches());
            assertTrue(trustedProxies.matcher("172.20.1.1").matches());
            assertTrue(trustedProxies.matcher("10.0.0.7").matches());
            assertFalse(trustedProxies.matcher("10.0.0.10").matches());
            assertFalse(trustedProxies.matcher("172.32.0.1").matches());
        } finally {
            configurationService.setProperty("proxies.trusted.include_ui_ip", true);
        }
    }

    @Test
    public void invalidTrustedProxyRangeDoesNotDropTheOtherRanges() {
        configurationService.setProperty("useProxies", true);
        configurationService.setProperty("proxies.trusted.ipranges", "10.0.0.0/33,172.16.0.0/12");
        configurationService.setProperty("proxies.trusted.include_ui_ip", false);
        try {
            clientInfoService = new ClientInfoServiceImpl(configurationService);

            // The ranges after the invalid one, and localhost, are still trusted
            assertTrue(clientInfoService.isRequestFromTrustedProxy("172.20.1.1"));
            assertTrue(clientInfoService.isRequestFromTrustedProxy("127.0.0.1"));
        } finally {
            configurationService.setProperty("proxies.trusted.include_ui_ip", true);
        }
    }

    @Test
    public void getTrustedProxiesRegexWithoutUseProxies() {
        configurationService.setProperty("useProxies", false);

        clientInfoService = new ClientInfoServiceImpl(configurationService);

        assertNull(clientInfoService.getTrustedProxiesRegex());
    }

    @Test
    public void getTrustedProxyHops() {
        clientInfoService = new ClientInfoServiceImpl(configurationService);
        try {
            configurationService.setProperty("proxies.trusted.hops", null);
            assertEquals("Proxies are trusted by address by default", 0, clientInfoService.getTrustedProxyHops());

            configurationService.setProperty("proxies.trusted.hops", 2);
            assertEquals(2, clientInfoService.getTrustedProxyHops());

            configurationService.setProperty("proxies.trusted.hops", -1);
            assertEquals("A negative value is ignored", 0, clientInfoService.getTrustedProxyHops());
        } finally {
            configurationService.setProperty("proxies.trusted.hops", null);
        }
    }

    @Test
    public void getAllowedForwardedHosts() {
        String serverUrl = configurationService.getProperty("dspace.server.url");
        clientInfoService = new ClientInfoServiceImpl(configurationService);
        try {
            configurationService.setProperty("dspace.server.url", "https://Repository.Example.org:8443/server");
            configurationService.setProperty("proxies.trusted.forwarded_hosts", null);
            assertEquals("The host of dspace.server.url is always allowed",
                         Set.of("repository.example.org"), clientInfoService.getAllowedForwardedHosts());

            configurationService.setProperty("proxies.trusted.forwarded_hosts",
                                             new String[] {" Alias.example.org ", "other.example.org:8080",
                                                 "https://third.example.org/server", "", "not a host"});
            assertEquals(Set.of("repository.example.org", "alias.example.org", "other.example.org",
                                "third.example.org"), clientInfoService.getAllowedForwardedHosts());

            configurationService.setProperty("dspace.server.url", null);
            configurationService.setProperty("proxies.trusted.forwarded_hosts", null);
            assertEquals("No host allowed without dspace.server.url", Set.of(),
                         clientInfoService.getAllowedForwardedHosts());
        } finally {
            configurationService.setProperty("dspace.server.url", serverUrl);
            configurationService.setProperty("proxies.trusted.forwarded_hosts", null);
        }
    }

    @Test
    public void getClientIpWithTrustedProxyHops() {
        configurationService.setProperty("useProxies", true);
        // Not used when the proxies are trusted by hops
        configurationService.setProperty("proxies.trusted.ipranges", "1.2.3");
        try {
            configurationService.setProperty("proxies.trusted.hops", 2);
            clientInfoService = new ClientInfoServiceImpl(configurationService);

            // client -> CDN -> load balancer -> DSpace: the entry appended by the CDN, whatever the addresses
            assertEquals("198.51.100.7",
                         clientInfoService.getClientIp("10.0.1.10", "203.0.113.1, 198.51.100.7, 130.176.0.1"));
            assertEquals("198.51.100.7", clientInfoService.getClientIp("10.0.1.10", "198.51.100.7, 130.176.0.1"));
            // Fewer entries than the hops: fail closed and keep the connection address
            assertEquals("10.0.1.10", clientInfoService.getClientIp("10.0.1.10", "130.176.0.1"));
            // No header: the connection address
            assertEquals("10.0.1.10", clientInfoService.getClientIp("10.0.1.10", null));
            assertEquals("10.0.1.10", clientInfoService.getClientIp("10.0.1.10", " , "));
            // The address of the connection is not checked against the trusted ranges either
            assertEquals("198.51.100.7", clientInfoService.getClientIp("192.0.2.99", "198.51.100.7, 130.176.0.1"));

            configurationService.setProperty("proxies.trusted.hops", 1);
            assertEquals("130.176.0.1",
                         clientInfoService.getClientIp("10.0.1.10", "203.0.113.1, 198.51.100.7, 130.176.0.1"));
        } finally {
            configurationService.setProperty("proxies.trusted.hops", null);
        }
    }

    @Test
    public void getClientIpWithTrustedProxyHopsFailsClosedOnTooFewEntries() {
        configurationService.setProperty("useProxies", true);
        try {
            configurationService.setProperty("proxies.trusted.hops", 3);
            clientInfoService = new ClientInfoServiceImpl(configurationService);

            // A path with fewer appends than configured must not trust the leftmost client-controlled entry
            assertEquals("10.0.1.10",
                         clientInfoService.getClientIp("10.0.1.10", "203.0.113.1, 198.51.100.7"));
        } finally {
            configurationService.setProperty("proxies.trusted.hops", null);
        }
    }

    @Test
    public void getClientIpWithTrustedProxyHopsIgnoresInvalidEntries() {
        configurationService.setProperty("useProxies", true);
        try {
            configurationService.setProperty("proxies.trusted.hops", 1);
            clientInfoService = new ClientInfoServiceImpl(configurationService);

            assertEquals("10.0.1.10", clientInfoService.getClientIp("10.0.1.10", "unknown"));
            assertEquals("10.0.1.10", clientInfoService.getClientIp("10.0.1.10", "198.51.100.7:443"));
            assertEquals("10.0.1.10", clientInfoService.getClientIp("10.0.1.10", "not-an-ip"));
        } finally {
            configurationService.setProperty("proxies.trusted.hops", null);
        }
    }

    @Test
    public void getClientIpWithTrustedProxyHopsWithoutUseProxies() {
        configurationService.setProperty("useProxies", false);
        try {
            configurationService.setProperty("proxies.trusted.hops", 2);
            clientInfoService = new ClientInfoServiceImpl(configurationService);

            assertEquals("10.0.1.10", clientInfoService.getClientIp("10.0.1.10", "198.51.100.7, 130.176.0.1"));
        } finally {
            configurationService.setProperty("proxies.trusted.hops", null);
        }
    }

    @Test
    public void getClientIpHeader() {
        configurationService.setProperty("useProxies", true);
        try {
            configurationService.setProperty("proxies.trusted.client_ip_header", null);
            assertNull("Not set by default",
                       new ClientInfoServiceImpl(configurationService).getClientIpHeader());

            configurationService.setProperty("proxies.trusted.client_ip_header", " CloudFront-Viewer-Address ");
            assertEquals("CloudFront-Viewer-Address",
                         new ClientInfoServiceImpl(configurationService).getClientIpHeader());

            // Not a header name, or a header which the client can write to
            configurationService.setProperty("proxies.trusted.client_ip_header", "Not a header");
            assertNull(new ClientInfoServiceImpl(configurationService).getClientIpHeader());
            configurationService.setProperty("proxies.trusted.client_ip_header", "x-forwarded-for");
            assertNull(new ClientInfoServiceImpl(configurationService).getClientIpHeader());

            // Nothing is read from a header when the proxies are not used
            configurationService.setProperty("proxies.trusted.client_ip_header", "CloudFront-Viewer-Address");
            configurationService.setProperty("useProxies", false);
            assertNull(new ClientInfoServiceImpl(configurationService).getClientIpHeader());
        } finally {
            configurationService.setProperty("useProxies", true);
            configurationService.setProperty("proxies.trusted.client_ip_header", null);
        }
    }

    @Test
    public void getClientIpWithClientIpHeaderIgnoresXForwardedFor() {
        configurationService.setProperty("useProxies", true);
        // Neither of them is used when the client address is read from a header
        configurationService.setProperty("proxies.trusted.ipranges", "10.0.1");
        try {
            configurationService.setProperty("proxies.trusted.hops", 2);
            configurationService.setProperty("proxies.trusted.client_ip_header", "CloudFront-Viewer-Address");
            clientInfoService = new ClientInfoServiceImpl(configurationService);

            // The filter put the address read from the header in the remote address: X-Forwarded-For is not read
            assertEquals("198.51.100.7",
                         clientInfoService.getClientIp("198.51.100.7", "203.0.113.1, 198.51.100.8, 130.176.0.1"));
            assertEquals("10.0.1.10", clientInfoService.getClientIp("10.0.1.10", "203.0.113.1, 130.176.0.1"));
            assertEquals("198.51.100.7", clientInfoService.getClientIp("198.51.100.7", null));
        } finally {
            configurationService.setProperty("proxies.trusted.ipranges", null);
            configurationService.setProperty("proxies.trusted.hops", null);
            configurationService.setProperty("proxies.trusted.client_ip_header", null);
        }
    }

    @Test
    public void getClientIpWithoutTrustedProxiesAndTrustedUI() {
        // Ensure proxies are on, but no trusted proxies defined & our UI is trusted
        configurationService.setProperty("useProxies", true);
        configurationService.setProperty("proxies.trusted.ipranges", "");
        configurationService.setProperty("proxies.trusted.include_ui_ip", true);

        // Set a URL for our UI, and a fake IP address associated with that url
        String fakeUI_URL = "https://mydspace.edu/";
        String fakeUI_IP  = "1.2.3.4";
        configurationService.setProperty("dspace.ui.url", fakeUI_URL);

        try (MockedStatic<Utils> mockedUtils = mockStatic(Utils.class)) {
            // Mock an IP address for mydspace.edu (have it return 1.2.3.4 as the IP address)
            mockedUtils.when(() -> Utils.getIPAddresses(fakeUI_URL))
                       .thenReturn(new String[]{fakeUI_IP});

            ClientInfoService clientInfoServiceMock = new ClientInfoServiceImpl(configurationService);

            // Define a fake X-FORWARDED-FOR value returned by our UI
            String xForwardedFor = "10.24.64.14";

            // Verify our UI is still a trusted proxy as its X-FORWARDED-FOR is accepted
            assertEquals("10.24.64.14",
                         clientInfoServiceMock.getClientIp(fakeUI_IP, xForwardedFor));

            // Verify if multiple X-FORWARDED-FOR values, the one NOT matching UI's IP is returned
            xForwardedFor = "1.2.3.4,10.24.64.14";

            assertEquals("10.24.64.14",
                         clientInfoServiceMock.getClientIp(fakeUI_IP, xForwardedFor));

            xForwardedFor = "10.24.64.14,1.2.3.4";

            assertEquals("10.24.64.14",
                         clientInfoServiceMock.getClientIp(fakeUI_IP, xForwardedFor));

            // Ensure X-Forwarded-For also ALWAYS trusted from localhost
            assertEquals("10.24.64.14",
                         clientInfoServiceMock.getClientIp("127.0.0.1", xForwardedFor));

        }
    }

    @Test
    public void getClientIpWithoutTrustedProxiesAndUntrustedUI() {
        // Ensure proxies are on, but no trusted proxies defined & our UI is trusted
        configurationService.setProperty("useProxies", true);
        configurationService.setProperty("proxies.trusted.ipranges", "");
        configurationService.setProperty("proxies.trusted.include_ui_ip", false);

        // Set a URL for our UI, and a fake IP address associated with that url
        String fakeUI_URL = "https://mydspace.edu/";
        String fakeUI_IP  = "1.2.3.4";
        configurationService.setProperty("dspace.ui.url", fakeUI_URL);

        try (MockedStatic<Utils> mockedUtils = mockStatic(Utils.class)) {
            // Mock an IP address for mydspace.edu (have it return 1.2.3.4 as the IP address)
            mockedUtils.when(() -> Utils.getIPAddresses(fakeUI_URL))
                       .thenReturn(new String[]{fakeUI_IP});

            ClientInfoService clientInfoServiceMock = new ClientInfoServiceImpl(configurationService);

            // Define a fake X-FORWARDED-FOR value returned by our UI
            String xForwardedFor = "10.24.64.14";

            // UI is not trusted, so it's IP address is returned
            assertEquals(fakeUI_IP,
                         clientInfoServiceMock.getClientIp(fakeUI_IP, xForwardedFor));

            // Ensure X-Forwarded-For also ALWAYS trusted from localhost
            assertEquals("10.24.64.14",
                         clientInfoServiceMock.getClientIp("127.0.0.1", xForwardedFor));
        }
    }

    @Test
    public void getClientIpWithoutUseProxies() {
        configurationService.setProperty("useProxies", false);
        configurationService.setProperty("proxies.trusted.ipranges", "");

        clientInfoService = new ClientInfoServiceImpl(configurationService);

        String remoteIp = "127.0.0.1";
        String xForwardedFor = "10.24.64.14";

        assertEquals("127.0.0.1",
                clientInfoService.getClientIp(remoteIp, xForwardedFor));

        assertEquals("127.0.0.1",
                clientInfoService.getClientIp(remoteIp, null));

        assertEquals("127.0.0.1",
                clientInfoService.getClientIp(remoteIp, ""));
    }

    @Test
    public void isUseProxiesEnabledTrue() {
        configurationService.setProperty("useProxies", true);

        clientInfoService = new ClientInfoServiceImpl(configurationService);

        assertTrue(clientInfoService.isUseProxiesEnabled());
    }

    @Test
    public void isUseProxiesEnabledFalse() {
        configurationService.setProperty("useProxies", false);

        clientInfoService = new ClientInfoServiceImpl(configurationService);

        assertFalse(clientInfoService.isUseProxiesEnabled());
    }

    @Test
    public void testIpAnonymization() {
        clientInfoService = new ClientInfoServiceImpl(configurationService);

        String remoteIp = "192.168.1.25";

        assertEquals("192.168.1.25", clientInfoService.getClientIp(remoteIp, null));

        try {

            configurationService.setProperty("client.ip-anonymization.parts", 1);

            assertEquals("192.168.1.0", clientInfoService.getClientIp(remoteIp, null));

            configurationService.setProperty("client.ip-anonymization.parts", 2);

            assertEquals("192.168.0.0", clientInfoService.getClientIp(remoteIp, null));

            configurationService.setProperty("client.ip-anonymization.parts", 3);

            assertEquals("192.0.0.0", clientInfoService.getClientIp(remoteIp, null));

            configurationService.setProperty("client.ip-anonymization.parts", 4);

            assertEquals("0.0.0.0", clientInfoService.getClientIp(remoteIp, null));

            configurationService.setProperty("client.ip-anonymization.parts", 5);

            assertEquals("192.168.1.25", clientInfoService.getClientIp(remoteIp, null));

        } finally {
            configurationService.setProperty("client.ip-anonymization.parts", 0);
        }

    }
}
