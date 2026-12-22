/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.util;

import java.net.Inet4Address;
import java.util.ArrayList;
import java.util.List;

import com.google.common.net.InetAddresses;
import org.apache.commons.lang3.StringUtils;

/**
 * Utility methods for parsing and validating IP addresses received in HTTP headers.
 *
 * @author Vincenzo Mecca (vins01-4science - vincenzo.mecca at 4science.com)
 */
public final class IpAddressUtils {

    private IpAddressUtils() {
    }

    /**
     * Parse the comma-separated X-Forwarded-For entries from one or more header values.
     *
     * @param headerValues the X-Forwarded-For header values
     * @return the non-blank entries, from the oldest (left) to the newest (right)
     */
    public static List<String> parseXForwardedFor(List<String> headerValues) {
        List<String> entries = new ArrayList<>();
        if (headerValues == null) {
            return entries;
        }
        for (String headerValue : headerValues) {
            if (StringUtils.isBlank(headerValue)) {
                continue;
            }
            for (String entry : StringUtils.split(headerValue, ',')) {
                if (StringUtils.isNotBlank(entry)) {
                    entries.add(entry.trim());
                }
            }
        }
        return entries;
    }

    /**
     * Get the client address from an X-Forwarded-For header, behind the given number of proxies: the proxy
     * connected to DSpace is the first hop (its entry is not in the header), so the client address is the entry at
     * position {@code hops - 1} from the right. The entries before it were written by the client and are ignored.
     * When there are fewer entries than hops, or the selected entry is not a valid IP address, the header is not
     * trusted and null is returned.
     *
     * @param xForwardedForValue the X-Forwarded-For header value
     * @param hops               the number of proxies in front of DSpace, at least 1
     * @return the client IP address from the header, or null when it cannot be trusted
     */
    public static String getClientAddressFromXForwardedFor(String xForwardedForValue, int hops) {
        List<String> headerValues = new ArrayList<>();
        headerValues.add(xForwardedForValue);
        return getClientAddressFromXForwardedFor(headerValues, hops);
    }

    /**
     * Get the client address from one or more X-Forwarded-For header values, behind the given number of proxies.
     * The entries are concatenated in the order they were received, and the address is selected by counting back
     * from the newest entry as in {@link #getClientAddressFromXForwardedFor(String, int)}.
     *
     * @param headerValues the X-Forwarded-For header values
     * @param hops         the number of proxies in front of DSpace, at least 1
     * @return the client IP address from the header, or null when it cannot be trusted
     */
    public static String getClientAddressFromXForwardedFor(List<String> headerValues, int hops) {
        if (hops < 1) {
            throw new IllegalArgumentException("The number of trusted proxy hops must be at least 1: " + hops);
        }
        List<String> entries = parseXForwardedFor(headerValues);
        if (entries.size() < hops) {
            return null;
        }
        String candidate = entries.get(entries.size() - hops);
        return isValidIpAddress(candidate) ? candidate : null;
    }

    /**
     * Whether the value is a valid IPv4 or IPv6 address. Host names, ports and bracketed IPv6 addresses are not
     * accepted.
     *
     * @param address the value to check
     * @return true when the value is a valid IP address
     */
    public static boolean isValidIpAddress(String address) {
        return address != null && InetAddresses.isInetAddress(address);
    }

    /**
     * Whether the value is a valid IPv4 address.
     *
     * @param address the value to check
     * @return true when the value is a valid IPv4 address
     */
    public static boolean isIpv4Address(String address) {
        return isValidIpAddress(address) && InetAddresses.forString(address) instanceof Inet4Address;
    }
}
