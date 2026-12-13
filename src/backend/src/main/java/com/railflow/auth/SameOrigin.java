package com.railflow.auth;

import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;

public final class SameOrigin {
    private SameOrigin() {}

    public static void require(HttpServletRequest request) {
        String header = request.getHeader("Origin");
        if (header != null) {
            try {
                URI origin = URI.create(header);
                if (request.getScheme().equalsIgnoreCase(origin.getScheme())
                        && request.getServerName().equalsIgnoreCase(origin.getHost())
                        && origin.getRawUserInfo() == null && origin.getRawPath().isEmpty()
                        && origin.getRawQuery() == null && origin.getRawFragment() == null) {
                    int port = origin.getPort();
                    if (port == -1) port = request.isSecure() ? 443 : 80;
                    if (request.getServerPort() == port) return;
                }
            } catch (IllegalArgumentException ignored) {
                // A malformed Origin is denied like any other untrusted origin.
            }
        }
        throw new ApiException(ErrorCode.FORBIDDEN);
    }
}
