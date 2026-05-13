package io.np4logs.dsl.ast;

import java.util.Optional;

/** Métadonnées ATT&CK MITRE associées à un programme DSL. */
public record MitreMeta(Optional<String> tactic, Optional<String> technique) {}
