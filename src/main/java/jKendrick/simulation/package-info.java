/**
 * Running a ground model, and choosing what to show of the result (rule B.5 of Appendix B of the
 * paper).
 *
 * <p>A {@link jKendrick.simulation.Solver} turns a ground model into {@link
 * jKendrick.simulation.Trajectory} objects. {@link jKendrick.simulation.RungeKuttaSolver}
 * integrates the mean-field equations. {@link jKendrick.simulation.GillespieSolver}, {@link
 * jKendrick.simulation.NextReactionSolver} and {@link jKendrick.simulation.TauLeapSolver} simulate
 * the Markov chain. {@link jKendrick.simulation.SimulationRunner} and {@link
 * jKendrick.simulation.VisualizationSpec} read and check the settings that the script gives.
 *
 * <p>This package uses {@link jKendrick.model} only: it does not know the language.
 */
package jKendrick.simulation;
