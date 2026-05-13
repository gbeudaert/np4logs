package io.np4logs.core.packet;

import io.np4logs.core.field.FieldPath;

/**
 * Transformation appliquée à un champ de log, enregistrée dans le trail INT-log
 * pour garantir l'auditabilité RGPD/NIS2.
 */
public sealed interface FieldOp permits
    FieldOp.HashField,
    FieldOp.RedactField,
    FieldOp.TruncateField,
    FieldOp.GeoDrop,
    FieldOp.SetField {

    record HashField(FieldPath fieldPath, HashAlgo algo) implements FieldOp {}
    record RedactField(FieldPath fieldPath)              implements FieldOp {}
    record TruncateField(FieldPath fieldPath, int n)    implements FieldOp {}
    record GeoDrop(FieldPath fieldPath)                 implements FieldOp {}

    /**
     * {@code valueJson} contient la valeur sérialisée en JSON.
     * La désérialisation est à la charge du consommateur, pour éviter
     * une dépendance Jackson dans ce type.
     */
    record SetField(FieldPath fieldPath, String valueJson) implements FieldOp {}

    enum HashAlgo { BLAKE3, SHA256 }
}
