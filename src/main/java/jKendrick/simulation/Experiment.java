package jKendrick.simulation;

import jKendrick.model.GroundModel;

/**
 * What a script denotes: a ground model, and how the script asks to run it. The paper has no name
 * for the two together: its Scenario denotes the ground model (rule B.4 of Appendix B), and rule
 * B.5 says how the model is run.
 */
public record Experiment(GroundModel groundModel, RunSettings settings) {}
