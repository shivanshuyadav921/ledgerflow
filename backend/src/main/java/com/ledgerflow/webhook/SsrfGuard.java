package com.ledgerflow.webhook;

import com.ledgerflow.shared.ErrorCode;
import com.ledgerflow.shared.LedgerflowException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;

@Component
public class SsrfGuard {

    private final boolean allowLoopback;

    public SsrfGuard(@Value("${ledgerflow.webhooks.allow-loopback:false}") boolean allowLoopback) {
        this.allowLoopback = allowLoopback;
    }

    public URI validateUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR, "Webhook URL is required", false);
        }
        URI uri;
        try {
            uri = URI.create(rawUrl.trim());
        } catch (Exception e) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR, "Invalid webhook URL", false);
        }

        String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase() : "";
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR, "Webhook URL must include host", false);
        }

        if (!"https".equals(scheme)) {
            if (!("http".equals(scheme) && allowLoopback && isLoopbackHost(host))) {
                throw new LedgerflowException(ErrorCode.VALIDATION_ERROR,
                        "Webhook URL must use HTTPS", false);
            }
        }

        validateResolvedAddresses(host);
        return uri;
    }

    public void validateResolvedAddresses(String host) {
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            if (addresses.length == 0) {
                throw new LedgerflowException(ErrorCode.VALIDATION_ERROR, "Webhook host did not resolve", false);
            }
            for (InetAddress addr : addresses) {
                if (isBlockedAddress(addr)) {
                    throw new LedgerflowException(ErrorCode.VALIDATION_ERROR,
                            "Webhook target IP is blocked by SSRF policy", false);
                }
            }
        } catch (LedgerflowException e) {
            throw e;
        } catch (Exception e) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR,
                    "Unable to resolve webhook host: " + host, false);
        }
    }

    private boolean isBlockedAddress(InetAddress addr) {
        if (addr.isLoopbackAddress()) {
            return !allowLoopback;
        }
        if (addr.isAnyLocalAddress() || addr.isLinkLocalAddress()
                || addr.isSiteLocalAddress() || addr.isMulticastAddress()) {
            return true;
        }
        byte[] raw = addr.getAddress();
        if (raw.length == 4) {
            int b0 = raw[0] & 0xFF;
            int b1 = raw[1] & 0xFF;
            // 169.254.0.0/16 (cloud metadata)
            if (b0 == 169 && b1 == 254) return true;
            // 100.64.0.0/10 CGNAT
            if (b0 == 100 && b1 >= 64 && b1 <= 127) return true;
        }
        if (addr instanceof Inet6Address) {
            int firstByte = raw[0] & 0xFF;
            // fc00::/7 Unique Local Addresses
            if ((firstByte & 0xFE) == 0xFC) return true;
        }
        return false;
    }

    private boolean isLoopbackHost(String host) {
        return "localhost".equalsIgnoreCase(host)
                || "127.0.0.1".equals(host)
                || "::1".equals(host)
                || "webhook-receiver".equalsIgnoreCase(host);
    }
}
