package dev.minescreen.network;

import java.net.InetAddress;
import java.net.UnknownHostException;

/** Strict IPv4/IPv6 literal parsing that never performs a hostname DNS lookup. */
public final class IpLiteral {
    private IpLiteral() {
    }

    public static InetAddress parse(String value) {
        if (value == null || value.isBlank()) return null;
        if (value.indexOf(':') >= 0) return parseIpv6(value);
        String[] parts = value.split("\\.", -1);
        if (parts.length != 4) return null;
        byte[] address = new byte[4];
        for (int index = 0; index < parts.length; index++) {
            String part = parts[index];
            if (part.isEmpty() || part.length() > 3) return null;
            int octet = 0;
            for (int character = 0; character < part.length(); character++) {
                char digit = part.charAt(character);
                if (digit < '0' || digit > '9') return null;
                octet = octet * 10 + digit - '0';
            }
            if (octet > 255) return null;
            address[index] = (byte) octet;
        }
        try {
            return InetAddress.getByAddress(address);
        } catch (UnknownHostException impossible) {
            return null;
        }
    }

    private static InetAddress parseIpv6(String value) {
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            boolean hexadecimal = character >= '0' && character <= '9'
                    || character >= 'a' && character <= 'f'
                    || character >= 'A' && character <= 'F';
            if (!hexadecimal && character != ':' && character != '.') return null;
        }
        try {
            // A colon cannot occur in a DNS hostname. After the grammar check this JDK call is
            // strictly a numeric IPv6 parser, including IPv4-mapped literals.
            return InetAddress.getByName(value);
        } catch (UnknownHostException exception) {
            return null;
        }
    }
}
