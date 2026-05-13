package io.np4logs.importer.sigma.parser;

/** Lancée lorsque le YAML Sigma est invalide ou manque un champ obligatoire. */
public class SigmaParseException extends RuntimeException {

    public SigmaParseException(String message) {
        super(message);
    }

    public SigmaParseException(String message, Throwable cause) {
        super(message, cause);
    }
}
