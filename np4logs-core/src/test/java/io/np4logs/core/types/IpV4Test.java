package io.np4logs.core.types;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class IpV4Test {

    @Test
    void validAddresses() {
        assertDoesNotThrow(() -> IpV4.parse("192.168.1.1"));
        assertDoesNotThrow(() -> IpV4.parse("0.0.0.0"));
        assertDoesNotThrow(() -> IpV4.parse("255.255.255.255"));
    }

    @Test
    void invalidAddressThrows() {
        assertThrows(IllegalArgumentException.class, () -> IpV4.parse("256.0.0.1"));
        assertThrows(IllegalArgumentException.class, () -> IpV4.parse("192.168.1"));
        assertThrows(IllegalArgumentException.class, () -> IpV4.parse("::1"));
        assertThrows(IllegalArgumentException.class, () -> IpV4.parse("not-an-ip"));
    }

    @Test
    void nullThrows() {
        assertThrows(NullPointerException.class, () -> IpV4.parse(null));
    }

    @Test
    void toBytes() {
        byte[] bytes = IpV4.parse("1.2.3.4").toBytes();
        assertArrayEquals(new byte[]{1, 2, 3, 4}, bytes);
    }
}
