package io.np4logs.importer.sigma.model;

import java.util.List;

/** Expression booléenne de la clause {@code condition} d'une règle Sigma. */
public sealed interface SigmaCondition permits
    SigmaCondition.SelectionRef,
    SigmaCondition.And,
    SigmaCondition.Or,
    SigmaCondition.Not,
    SigmaCondition.Count,
    SigmaCondition.AllOf,
    SigmaCondition.OneOf {

    record SelectionRef(String name)                                   implements SigmaCondition {}
    record And(List<SigmaCondition> operands) implements SigmaCondition {
        public And { operands = List.copyOf(operands); }
    }
    record Or(List<SigmaCondition> operands) implements SigmaCondition {
        public Or { operands = List.copyOf(operands); }
    }
    record Not(SigmaCondition operand)                                 implements SigmaCondition {}
    record Count(String selectionName, String groupBy, int threshold)  implements SigmaCondition {}
    record AllOf(String selectionPattern)                              implements SigmaCondition {}
    record OneOf(String selectionPattern)                              implements SigmaCondition {}
}
