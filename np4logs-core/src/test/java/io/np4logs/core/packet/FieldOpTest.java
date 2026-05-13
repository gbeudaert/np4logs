package io.np4logs.core.packet;

import io.np4logs.core.field.FieldPath;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FieldOpTest {

    @Test
    void exhaustiveSwitchOnAllVariants() {
        FieldPath fp = FieldPath.of("src_ip");

        FieldOp[] ops = {
            new FieldOp.HashField(fp, FieldOp.HashAlgo.BLAKE3),
            new FieldOp.RedactField(fp),
            new FieldOp.TruncateField(fp, 64),
            new FieldOp.GeoDrop(fp),
            new FieldOp.SetField(fp, "\"redacted\"")
        };

        for (FieldOp op : ops) {
            String result = switch (op) {
                case FieldOp.HashField h   -> "hash:" + h.algo();
                case FieldOp.RedactField r -> "redact";
                case FieldOp.TruncateField t -> "truncate:" + t.n();
                case FieldOp.GeoDrop g     -> "geodrop";
                case FieldOp.SetField s    -> "set:" + s.valueJson();
            };
            assertNotNull(result);
        }
    }
}
