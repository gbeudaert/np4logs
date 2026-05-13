package io.np4logs.core.types;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Objects;

/** Adresse IPv6 validée (RFC 5952). */
public record IpV6(String value) {

    public IpV6 {
        Objects.requireNonNull(value, "IpV6 value must not be null");
        if (!isValidIpV6(value)) throw new IllegalArgumentException("Invalid IPv6 address: " + value);
    }

    public static IpV6 parse(String s) {
        return new IpV6(s);
    }

    /** Returns the 16 bytes in network byte order. */
    public byte[] toBytes() {
        try {
            return InetAddress.getByName(value).getAddress();
        } catch (UnknownHostException e) {
            throw new IllegalStateException("Unexpected: invalid IP that passed validation", e);
        }
    }

    private static boolean isValidIpV6(String s) {
        try {
            InetAddress addr = InetAddress.getByName(s);
            return addr instanceof Inet6Address;
        } catch (UnknownHostException e) {
            return false;
        }
    }
}
