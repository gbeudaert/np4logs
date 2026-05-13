package io.np4logs.dsl.ast.table;

import io.np4logs.dsl.ast.sink.SinkRef;

/**
 * Action par défaut déclenchée lorsqu'aucune règle ne matche dans une table
 * (équivalent du table-miss OpenFlow).
 *
 * <ul>
 *   <li>{@link Drop} — le log est supprimé silencieusement.</li>
 *   <li>{@link Forward} — le log est routé vers un sink.</li>
 *   <li>{@link Escalate} — le log est remonté au contrôleur (V2).</li>
 * </ul>
 */
public sealed interface TableMissAction permits
    TableMissAction.Drop,
    TableMissAction.Forward,
    TableMissAction.Escalate {

    record Drop()                 implements TableMissAction {}
    record Forward(SinkRef sink)  implements TableMissAction {}
    record Escalate()             implements TableMissAction {}
}
