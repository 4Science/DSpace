/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.app.rest.filter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

/**
 * Request in which one header has a single given value, or is absent when the value is null. Used to change a
 * header before {@link org.apache.catalina.filters.RemoteIpFilter} reads it.
 */
class HeaderOverrideRequest extends HttpServletRequestWrapper {

    private final String headerName;

    private final String value;

    /**
     * @param request    the request to wrap
     * @param headerName the name of the header to override (case insensitive)
     * @param value      the value of the header, or null to remove it
     */
    HeaderOverrideRequest(HttpServletRequest request, String headerName, String value) {
        super(request);
        this.headerName = headerName;
        this.value = value;
    }

    @Override
    public String getHeader(String name) {
        return headerName.equalsIgnoreCase(name) ? value : super.getHeader(name);
    }

    @Override
    public Enumeration<String> getHeaders(String name) {
        if (headerName.equalsIgnoreCase(name)) {
            return value == null ? Collections.emptyEnumeration()
                                 : Collections.enumeration(Collections.singletonList(value));
        }
        return super.getHeaders(name);
    }

    @Override
    public Enumeration<String> getHeaderNames() {
        List<String> names = new ArrayList<>();
        for (Enumeration<String> e = super.getHeaderNames(); e.hasMoreElements(); ) {
            String name = e.nextElement();
            if (!headerName.equalsIgnoreCase(name)) {
                names.add(name);
            }
        }
        if (value != null) {
            names.add(headerName);
        }
        return Collections.enumeration(names);
    }
}
