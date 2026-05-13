package io.np4logs.dsl.ast.table;

/** Type de correspondance d'une clé dans une table match-action, inspiré de P4/OpenFlow. */
public enum MatchKind { EXACT, TERNARY, LPM, REGEX }
