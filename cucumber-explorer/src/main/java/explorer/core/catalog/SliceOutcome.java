package explorer.core.catalog;

/**
 * Typed algebraic outcome of synthesizing an in-memory Gherkin {@code Slice}.
 */
public sealed interface SliceOutcome permits BuiltSlice, SliceRejection {}
