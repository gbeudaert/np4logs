package io.np4logs.dsl.ast;

import io.np4logs.dsl.ast.common.SourcePosition;

import java.util.Optional;

/**
 * Déclaration d'import dans un programme DSL.
 * <ul>
 *   <li>{@link SchemaImport} — import d'un header externe (OCSF, ECS, OTel).</li>
 *   <li>{@link SigmaImport} — import d'un fichier de règles Sigma YAML.</li>
 * </ul>
 */
public sealed interface ImportDecl permits
    ImportDecl.SchemaImport,
    ImportDecl.SigmaImport {

    record SchemaImport(String uri, Optional<String> alias, SourcePosition pos) implements ImportDecl {}
    record SigmaImport(String filePath, SourcePosition pos)                     implements ImportDecl {}
}
