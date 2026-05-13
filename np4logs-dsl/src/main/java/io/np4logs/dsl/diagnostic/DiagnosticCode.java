package io.np4logs.dsl.diagnostic;

/**
 * Codes standardisés des diagnostics émis par le compilateur NP4Logs.
 * Préfixe : {@code E} pour erreurs, {@code W} pour warnings, {@code I} pour infos.
 * Format des messages : {@code NP4-E-001: ...}.
 */
public enum DiagnosticCode {
    // Erreurs compilateur
    E001_UNKNOWN_HEADER,
    E002_UNKNOWN_ACTION,
    E003_UNKNOWN_TABLE,
    E004_UNKNOWN_REGISTER,
    E005_TYPE_MISMATCH,
    E006_DUPLICATE_NAME,
    E007_PII_FIELD_UNPROTECTED,
    E008_NON_PORTABLE_CONSTRUCT,

    // Warnings compilateur
    W001_UNUSED_TABLE,
    W002_SHADOWED_RULE,
    W003_MISSING_TABLE_MISS,

    // Infos compilateur
    I001_IMPLICIT_PRIORITY,

    // Importer Sigma
    E_SIGMA_PARSE_ERROR,
    W_SIGMA_UNSUPPORTED_NOT,
    W_SIGMA_UNSUPPORTED_AGGREGATE,
    W_SIGMA_UNKNOWN_LOGSOURCE,
    W_SIGMA_CORRELATION_V2,
    W_SIGMA_COMPLEX_CONDITION
}
