/**
 * From the syntax tree to the mathematical objects that the script denotes: the translation rules
 * of Appendix B of the paper, applied by {@link jKendrick.dsl.semantics.ModelBuilder}. The classes
 * of a rule check the conditions that the script alone decides. The namespace rule (B.3) is checked
 * by {@link jKendrick.model.ComposedModel}. The functions (B.1), the names that the formulas of the
 * scenario use (B.1) and most conditions of B.5 are checked when the model is run.
 *
 * <ul>
 *   <li>B.1, expressions: {@link jKendrick.dsl.semantics.ExpressionBuilder};
 *   <li>B.2, concerns: {@link jKendrick.dsl.semantics.ConcernBuilder}, with {@link
 *       jKendrick.dsl.semantics.MatrixTransitions}, {@link jKendrick.dsl.semantics.FlowExtractor}
 *       and {@link jKendrick.dsl.semantics.IndependenceCheck};
 *   <li>B.3, composition: {@link jKendrick.dsl.semantics.CompositionBuilder};
 *   <li>B.4, scenario: {@link jKendrick.dsl.semantics.ScenarioBuilder}, with {@link
 *       jKendrick.dsl.semantics.InitialStateBuilder} and {@link
 *       jKendrick.dsl.semantics.FormulaCycleCheck};
 *   <li>B.5, simulation and visualization: {@link jKendrick.dsl.semantics.RunSettingsBuilder}.
 * </ul>
 *
 * <p>What a name denotes, how concerns combine and how a model is run are in the packages {@link
 * jKendrick.model} and {@link jKendrick.simulation}.
 */
package jKendrick.dsl.semantics;
