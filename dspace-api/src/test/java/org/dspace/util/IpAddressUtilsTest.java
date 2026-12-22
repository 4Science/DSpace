/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

/**
 * Unit tests for {@link IpAddressUtils}.
 *
 * @author Vincenzo Mecca (vins01-4science - vincenzo.mecca at 4science.com)
 */
public class IpAddressUtilsTest {

    @Test
    public void parseXForwardedForSplitsTrimsAndDropsBlankEntries() {
        assertEquals(Arrays.asList("203.0.113.1", "198.51.100.7", "130.176.0.1"),
                     IpAddressUtils.parseXForwardedFor(Arrays.asList("203.0.113.1, 198.51.100.7",
                                                                     " , 130.176.0.1, ")));
    }

    @Test
    public void parseXForwardedForHandlesMissingValues() {
        assertTrue(IpAddressUtils.parseXForwardedFor(null).isEmpty());
        assertTrue(IpAddressUtils.parseXForwardedFor(Collections.singletonList(null)).isEmpty());
    }

    @Test
    public void selectsClientAddressCountingBackFromTheNewestEntry() {
        String header = "203.0.113.1, 198.51.100.7, 130.176.0.1";

        assertEquals("130.176.0.1", IpAddressUtils.getClientAddressFromXForwardedFor(header, 1));
        assertEquals("198.51.100.7", IpAddressUtils.getClientAddressFromXForwardedFor(header, 2));
        assertEquals("203.0.113.1", IpAddressUtils.getClientAddressFromXForwardedFor(header, 3));
        assertEquals("198.51.100.7", IpAddressUtils.getClientAddressFromXForwardedFor(
                Arrays.asList("203.0.113.1, 198.51.100.7", "130.176.0.1"), 2));
    }

    @Test
    public void rejectsHeaderWithFewerEntriesThanHops() {
        assertNull(IpAddressUtils.getClientAddressFromXForwardedFor("130.176.0.1", 2));
        assertNull(IpAddressUtils.getClientAddressFromXForwardedFor("203.0.113.1, 198.51.100.7", 3));
        assertNull(IpAddressUtils.getClientAddressFromXForwardedFor((String) null, 1));
        assertNull(IpAddressUtils.getClientAddressFromXForwardedFor(" , ", 1));
    }

    @Test
    public void rejectsSelectedEntryWhenItIsNotAValidIpAddress() {
        assertNull(IpAddressUtils.getClientAddressFromXForwardedFor("unknown", 1));
        assertNull(IpAddressUtils.getClientAddressFromXForwardedFor("198.51.100.7:443", 1));
        assertNull(IpAddressUtils.getClientAddressFromXForwardedFor("[2001:db8::1]", 1));
        assertNull(IpAddressUtils.getClientAddressFromXForwardedFor("not-an-ip", 1));
        assertNull(IpAddressUtils.getClientAddressFromXForwardedFor(
                "203.0.113.1, unknown, 130.176.0.1", 2));
    }

    @Test
    public void validatesOnlyStrictIpAddresses() {
        assertTrue(IpAddressUtils.isValidIpAddress("198.51.100.7"));
        assertTrue(IpAddressUtils.isValidIpAddress("2001:db8::1"));
        assertTrue(IpAddressUtils.isValidIpAddress("::1"));
        assertFalse(IpAddressUtils.isValidIpAddress(null));
        assertFalse(IpAddressUtils.isValidIpAddress(""));
        assertFalse(IpAddressUtils.isValidIpAddress("localhost"));
        assertFalse(IpAddressUtils.isValidIpAddress("198.51.100.7:443"));
        assertFalse(IpAddressUtils.isValidIpAddress("[2001:db8::1]"));
        assertFalse(IpAddressUtils.isValidIpAddress("203.0.113.1, 198.51.100.7"));
    }

    @Test
    public void detectsIpv4Addresses() {
        assertTrue(IpAddressUtils.isIpv4Address("198.51.100.7"));
        assertFalse(IpAddressUtils.isIpv4Address("2001:db8::1"));
        assertFalse(IpAddressUtils.isIpv4Address("::1"));
        assertFalse(IpAddressUtils.isIpv4Address("localhost"));
        assertFalse(IpAddressUtils.isIpv4Address(null));
    }

    @Test
    public void readsClientAddressFromCdnHeader() {
        // CloudFront-Viewer-Address: address and source port
        assertEquals("198.51.100.10", IpAddressUtils.getClientAddressFromHeader(
                Collections.singletonList("198.51.100.10:46532")));
        // CF-Connecting-IP, True-Client-IP, Fastly-Client-IP: address only
        assertEquals("198.51.100.10", IpAddressUtils.getClientAddressFromHeader(
                Collections.singletonList(" 198.51.100.10 ")));
        assertEquals("2001:db8::1", IpAddressUtils.getClientAddressFromHeader(
                Collections.singletonList("2001:db8::1")));
        assertEquals("2001:db8::1", IpAddressUtils.getClientAddressFromHeader(
                Collections.singletonList("[2001:db8::1]")));
        assertEquals("2001:db8::1", IpAddressUtils.getClientAddressFromHeader(
                Collections.singletonList("[2001:db8::1]:46532")));
        assertEquals("::1", IpAddressUtils.getClientAddressFromHeader(Collections.singletonList("[::1]:80")));
    }

    @Test
    public void rejectsInvalidCdnHeader() {
        assertNull(IpAddressUtils.getClientAddressFromHeader(null));
        assertNull(IpAddressUtils.getClientAddressFromHeader(Collections.emptyList()));
        assertNull(IpAddressUtils.getClientAddressFromHeader(Collections.singletonList(null)));
        assertNull(IpAddressUtils.getClientAddressFromHeader(Collections.singletonList(" ")));
        // A list of addresses is the X-Forwarded-For format, not a CDN header
        assertNull(IpAddressUtils.getClientAddressFromHeader(
                Collections.singletonList("203.0.113.1, 198.51.100.10")));
        // More than one header line
        assertNull(IpAddressUtils.getClientAddressFromHeader(Arrays.asList("198.51.100.10", "203.0.113.1")));
        // Not an address, or an address with an invalid port
        assertNull(IpAddressUtils.getClientAddressFromHeader(Collections.singletonList("unknown")));
        assertNull(IpAddressUtils.getClientAddressFromHeader(Collections.singletonList("localhost:80")));
        assertNull(IpAddressUtils.getClientAddressFromHeader(Collections.singletonList("198.51.100.10:")));
        assertNull(IpAddressUtils.getClientAddressFromHeader(Collections.singletonList("198.51.100.10:99999")));
        assertNull(IpAddressUtils.getClientAddressFromHeader(Collections.singletonList("198.51.100.10:80a")));
        assertNull(IpAddressUtils.getClientAddressFromHeader(Collections.singletonList("198.51.100.10:80:90")));
        assertNull(IpAddressUtils.getClientAddressFromHeader(Collections.singletonList("[2001:db8::1")));
        assertNull(IpAddressUtils.getClientAddressFromHeader(Collections.singletonList("[2001:db8::1]x")));
        assertNull(IpAddressUtils.getClientAddressFromHeader(Collections.singletonList("[198.51.100.10]:80")));
        assertNull(IpAddressUtils.getClientAddressFromHeader(Collections.singletonList("[example.org]:80")));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsNonPositiveHops() {
        IpAddressUtils.getClientAddressFromXForwardedFor("198.51.100.7", 0);
    }
}
