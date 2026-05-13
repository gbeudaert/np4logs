package io.np4logs.core.packet;

import io.np4logs.core.enums.ConnectorType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class LogPacketTest {

    private static LogMeta sampleMeta() {
        SourceRef src = new SourceRef(UUID.randomUUID(), ConnectorType.REST, "rest:/api/v1/logs/in");
        return LogMeta.create(UUID.randomUUID(), UUID.randomUUID(), src, "ocsf.authentication");
    }

    @Test
    void factoryCreatesImmutableCopy() {
        Map<String, Object> original = new java.util.HashMap<>();
        original.put("src_ip", "1.2.3.4");
        LogPacket pkt = LogPacket.of(sampleMeta(), original);

        original.put("new_field", "x");
        assertTrue(pkt.header("new_field").isEmpty(), "headers must be a defensive copy");
    }

    @Test
    void headerPresentAndAbsent() {
        LogPacket pkt = LogPacket.of(sampleMeta(), Map.of("event_id", 4625));
        assertTrue(pkt.header("event_id").isPresent());
        assertTrue(pkt.header("nonexistent").isEmpty());
    }

    @Test
    void withTrailStepIsImmutable() {
        LogPacket pkt = LogPacket.of(sampleMeta(), Map.of());
        TrailStep step = new TrailStep(
            Instant.now(), "node-1", UUID.randomUUID(), "1.0.0",
            "emit_alert", java.util.List.of(),
            java.util.Optional.empty(), java.util.Optional.empty()
        );
        LogPacket pkt2 = pkt.withTrailStep(step);

        assertEquals(0, pkt.meta().trail().size(), "original packet must be unmodified");
        assertEquals(1, pkt2.meta().trail().size());
        assertSame(step, pkt2.meta().trail().getFirst());
    }
}
