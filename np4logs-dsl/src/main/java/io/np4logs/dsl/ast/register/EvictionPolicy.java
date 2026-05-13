package io.np4logs.dsl.ast.register;

/** Politique d'éviction d'un register DSL lorsque {@code maxEntries} est atteint. */
public enum EvictionPolicy { LRU, FIFO }
