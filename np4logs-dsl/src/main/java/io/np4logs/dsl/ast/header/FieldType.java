package io.np4logs.dsl.ast.header;

import java.util.List;

/**
 * Type d'un champ déclaré dans un {@code header} DSL.
 * Correspond à la production {@code type} de la grammaire ANTLR NP4LogsDsl.
 *
 * <table>
 * <caption>Correspondance types DSL / Java</caption>
 * <tr><th>Variant DSL</th><th>Java natif</th></tr>
 * <tr><td>timestamp</td><td>{@link java.time.Instant}</td></tr>
 * <tr><td>ipv4</td><td>{@code io.np4logs.core.types.IpV4}</td></tr>
 * <tr><td>ipv6</td><td>{@code io.np4logs.core.types.IpV6}</td></tr>
 * <tr><td>counter</td><td>{@code long}</td></tr>
 * <tr><td>string(n)</td><td>{@link String} (max n chars)</td></tr>
 * <tr><td>bool</td><td>{@code boolean}</td></tr>
 * <tr><td>int</td><td>{@code long}</td></tr>
 * <tr><td>float</td><td>{@code double}</td></tr>
 * <tr><td>enum{A,B}</td><td>{@link Enum}</td></tr>
 * <tr><td>record{fields}</td><td>Map structurée</td></tr>
 * <tr><td>list&lt;T&gt;</td><td>{@link List}</td></tr>
 * </table>
 */
public sealed interface FieldType permits
    FieldType.Timestamp,
    FieldType.IpV4,
    FieldType.IpV6,
    FieldType.Counter,
    FieldType.Str,
    FieldType.Bool,
    FieldType.Int,
    FieldType.Float,
    FieldType.Enum,
    FieldType.Record,
    FieldType.ListType {

    record Timestamp()                         implements FieldType {}
    record IpV4()                              implements FieldType {}
    record IpV6()                              implements FieldType {}
    record Counter()                           implements FieldType {}
    record Str(int maxLength)                  implements FieldType {}
    record Bool()                              implements FieldType {}
    record Int()                               implements FieldType {}
    record Float()                             implements FieldType {}
    record Enum(List<String> values) implements FieldType {
        public Enum { values = List.copyOf(values); }
    }
    record Record(List<FieldDecl> fields) implements FieldType {
        public Record { fields = List.copyOf(fields); }
    }
    record ListType(FieldType elementType)     implements FieldType {}
}
