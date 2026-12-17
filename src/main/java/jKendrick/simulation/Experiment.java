package jKendrick.simulation;

import jKendrick.model.GroundModel;

/** What a script denotes: a ground model, and how the script asks to run it. */
public record Experiment(GroundModel groundModel, RunSettings settings) {}
