package io.np4logs.dsl.ast.action.stmt;

import io.np4logs.core.field.FieldPath;
import io.np4logs.dsl.ast.common.SourcePosition;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Statement du corps d'une action DSL.
 * {@code expr} est toujours une {@link String} en Phase 1 (expression DSL non évaluée).
 * Le type-checker (Phase 2) assigne les types aux expressions.
 *
 * <p>Correspondance avec la grammaire DSL :
 * <ul>
 *   <li>{@link EmitAlert} — {@code emit_alert { ... }}</li>
 *   <li>{@link Mirror} — {@code mirror(sink_name)}</li>
 *   <li>{@link Drop} — {@code drop()}</li>
 *   <li>{@link Set} — {@code set(field, expr)}</li>
 *   <li>{@link Hash} — {@code hash(field [, salt])}</li>
 *   <li>{@link Redact} — {@code redact(field)}</li>
 *   <li>{@link Truncate} — {@code truncate(field, n)}</li>
 *   <li>{@link GeoDrop} — {@code geo_drop(field)}</li>
 *   <li>{@link RegisterUpdate} — {@code register_update(name, expr)}</li>
 *   <li>{@link ExternCall} — {@code extern_call(func, args...)}</li>
 * </ul>
 */
public sealed interface Stmt permits
    Stmt.EmitAlert,
    Stmt.Mirror,
    Stmt.Drop,
    Stmt.Set,
    Stmt.Hash,
    Stmt.Redact,
    Stmt.Truncate,
    Stmt.GeoDrop,
    Stmt.RegisterUpdate,
    Stmt.ExternCall {

    record EmitAlert(Map<String, String> fields, SourcePosition pos) implements Stmt {
        public EmitAlert { fields = Map.copyOf(fields); }
    }
    record Mirror(String sinkName, SourcePosition pos)                           implements Stmt {}
    record Drop(SourcePosition pos)                                              implements Stmt {}
    record Set(FieldPath target, String expr, SourcePosition pos)               implements Stmt {}
    record Hash(FieldPath target, Optional<String> salt, SourcePosition pos)    implements Stmt {}
    record Redact(FieldPath target, SourcePosition pos)                         implements Stmt {}
    record Truncate(FieldPath target, int maxChars, SourcePosition pos)         implements Stmt {}
    record GeoDrop(FieldPath target, SourcePosition pos)                        implements Stmt {}
    record RegisterUpdate(String registerName, String expr, SourcePosition pos) implements Stmt {}
    record ExternCall(String funcName, List<String> args, SourcePosition pos) implements Stmt {
        public ExternCall { args = List.copyOf(args); }
    }
}
