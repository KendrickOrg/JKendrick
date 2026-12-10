# Changelog

## Unreleased (v0.3.0)

The readability plan: the code is rewritten for human readers, without changing what it computes.
The golden tests of `GoldenTrajectoriesTest` pin the results of Models 1 to 4 and of the stochastic
solvers; the command line, the language and the output files are unchanged.

### Changes to the Java API

- `GroundModel.model` is now `GroundModel.composed`.
- `Trajectory.model` is now `Trajectory.groundModel`.
- The fields `from` and `to` of `Concern.LocalTransition`, `ComposedModel.Transition` and
  `Ast.Transition` are now `source` and `target`.
- `Context`: the fields `env`, `free` and `ground` are now `variableValues`, `summed` and
  `groundModel` (rho, F and the ground model of rule B.1), and `withEnv` is now
  `withVariableValues`.
- `Ast.Binary.op` is now `operator`; `ParameterValue.Formula.expr` is now `expression`.
- The nested class `Compiled.Const` is now `Compiled.Constant`.

### Other changes

- The sources are laid out by google-java-format (AOSP variant), checked by Spotless at compile time.
- Local variables, parameters, fields and methods use the paper's vocabulary (state, ground model,
  composed model, context, source and target...).
