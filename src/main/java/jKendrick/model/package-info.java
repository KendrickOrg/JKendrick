/**
 * The mathematical objects of Section 3 of the paper, independent of the language.
 *
 * <ul>
 *   <li>{@link jKendrick.model.Concern} is an open model (Definitions 1 and 3): the automaton of
 *       one {@link jKendrick.model.Attribute}, whose rates are {@link jKendrick.model.Expression}s.
 *   <li>{@link jKendrick.model.ComposedModel} is the combination of concerns (Definitions 2 and 4).
 *   <li>{@link jKendrick.model.GroundModel} is a combination whose parameters have values ({@link
 *       jKendrick.model.ParameterValue}), with an initial state. It gives the rates of the events
 *       and the mean-field equations (Proposition 5).
 *   <li>{@link jKendrick.model.Evaluator} says what a name denotes in a {@link
 *       jKendrick.model.Context} and follows rule B.1 of Appendix B to the letter. {@link
 *       jKendrick.model.RateCompiler} uses the same reading of names and compiles the rates, for
 *       the solvers. The tests compare the two.
 * </ul>
 *
 * <p>This package uses no other package of JKendrick.
 */
package jKendrick.model;
