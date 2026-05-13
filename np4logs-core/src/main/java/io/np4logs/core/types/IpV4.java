package io.np4logs.core.types;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Objects;

/** Adresse IPv4 validée (notation pointée décimale). */
public record IpV4(String value) {

    public IpV4 {
        Objects.requireNonNull(value, "IpV4 value must not be null");
        if (!isValidIpV4(value)) throw new IllegalArgumentException("Invalid IPv4 address: " + value);
    }

    public static IpV4 parse(String s) {
        return new IpV4(s);
    }

    /** Returns the four octets in network byte order. */
    public byte[] toBytes() {
        try {
            return InetAddress.getByName(value).getAddress();
        } catch (UnknownHostException e) {
            throw new IllegalStateException("Unexpected: invalid IP that passed validation", e);
        }
    }

    private static boolean isValidIpV4(String s) {
        String[] parts = s.split("\\.", -1);
        if (parts.length != 4) return false;
        for (String part : parts) {
            try {
                int n = Integer.parseInt(part);
                if (n < 0 || n > 255) return false;
            } catch (NumberFormatException e) {
                return false;
            }
        }
        return true;
    }
}
