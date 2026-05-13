package io.np4logs.dsl.ast.action;

import io.np4logs.dsl.ast.common.SourcePosition;
import io.np4logs.dsl.ast.header.FieldType;

/** Paramètre formel d'une action DSL. */
public record ParamDecl(String name, FieldType type, SourcePosition position) {}
