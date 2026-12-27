package dev.minescreen.network;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** WEB only. The server validates references without DNS; clients check every resolved address. */
public record WebAccessPolicy(List<? extends String> domains, boolean allowHttp,
        boolean allowLocalhost, boolean allowPrivate, boolean allowMetadata) {
    private static final Pattern NUMERIC_LABEL = Pattern.compile("[0-9]+|0x[0-9a-f]+");
    private static final Pattern IPV4 = Pattern.compile("(?:[0-9]{1,3}\\.){3}[0-9]{1,3}");

    public boolean allowsReference(URI uri) {
        String host = uri.getHost();
        boolean http = "http".equalsIgnoreCase(uri.getScheme());
        if (host == null || uri.getRawUserInfo() != null || uri.getPort() > 65535
                || !http && !"https".equalsIgnoreCase(uri.getScheme())) return false;
        host = normalize(host);
        if (host.isEmpty()) return false;
        if (!domains.isEmpty()) {
            if (http && !allowHttp) return false;
            boolean matched = false;
            for (String entry : domains) {
                String domain = normalize(entry.trim());
                if (!domain.isEmpty() && (host.equals(domain) || host.endsWith("." + domain))) {
                    matched = true;
                    break;
                }
            }
            if (!matched) return false;
        }
        if (host.equals("localhost") || host.endsWith(".localhost")) {
            return allowLocalhost && (!http || allowHttp);
        }
        // Only parse unambiguous numeric literals here. Never resolve a player-supplied
        // domain on the server tick thread. Chromium also accepts abbreviated/octal IPv4.
        String last = host.substring(host.lastIndexOf('.') + 1);
        if (host.startsWith("[") || NUMERIC_LABEL.matcher(last).matches()) {
            if (host.contains("%")) return false;
            try {
                // URI has already validated bracketed IPv6. Parse dotted decimal directly
                // so invalid numeric input cannot fall through to the system resolver.
                if (host.startsWith("[")) return allowsAddress(uri, InetAddress.getByName(host));
                if (!IPV4.matcher(host).matches()) return false;
                String[] parts = host.split("\\.");
                byte[] bytes = new byte[4];
                for (int i = 0; i < parts.length; i++) {
                    if (parts[i].length() > 1 && parts[i].startsWith("0")) return false;
                    int octet = Integer.parseInt(parts[i]);
                    if (octet > 255) return false;
                    bytes[i] = (byte) octet;
                }
                return allowsAddress(uri, InetAddress.getByAddress(bytes));
            } catch (UnknownHostException invalid) {
                return false;
            }
        }
        return true;
    }

    /** An empty domain list never grants access to local services or metadata endpoints. */
    public boolean allowsAddress(URI uri, InetAddress address) {
        if (address.isMulticastAddress()) return false;
        boolean explicitProtocol = allowHttp || "https".equalsIgnoreCase(uri.getScheme());
        if (address.isLoopbackAddress() || address.isAnyLocalAddress()) {
            return explicitProtocol && allowLocalhost;
        }
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            int first = bytes[0] & 255;
            int second = bytes[1] & 255;
            if (first == 169 && second == 254 && (bytes[2] & 255) == 169 && (bytes[3] & 255) == 254) {
                return explicitProtocol && allowMetadata;
            }
            if (first == 0 || first >= 240 || first == 198 && (second == 18 || second == 19)) return false;
            if (first == 100 && second >= 64 && second <= 127) return explicitProtocol && allowPrivate;
        }
        if (address.isSiteLocalAddress() || address.isLinkLocalAddress()
                || bytes.length == 16 && (bytes[0] & 0xFE) == 0xFC) {
            return explicitProtocol && allowPrivate;
        }
        return true;
    }

    private static String normalize(String host) {
        String lower = host.toLowerCase(Locale.ROOT);
        return lower.endsWith(".") ? lower.substring(0, lower.length() - 1) : lower;
    }
}
