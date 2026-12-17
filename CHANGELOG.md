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
- `ChartRenderer` is now in the package `jKendrick.chart` (it was in `jKendrick.simulation`).
- `Solver.isStochastic()`, which nothing used, is removed.
- `GroundModel` no longer carries the arguments of the Simulations and Visualizations: its fields
  `simulation` and `visualizations` are removed, and it has one constructor. `Kendrick.load`,
  `Kendrick.build` and `ModelBuilder.build` now return an `Experiment`, which holds the
  `groundModel()` and its `settings()` (`RunSettings`). `Kendrick.run`, `Kendrick.visualizations`
  and `SimulationRunner.run` take the `Experiment`. To update a program, pass the result of `load`
  to them, and use its `groundModel()` elsewhere.
- `SimulationRunner.Settings.of` and `VisualizationSpec.of` take the new type `Argument` instead of
  `Ast.Literal`, and `VisualizationSpec.data` is a list of `IndexedName`s.
- The meta-model has its own expressions: `jKendrick.model` gains the sealed types `Expression`
  (`Number`, `Name`, `Binary`, `Negation`, `Call` and `Sum`) and `NumberArray` (`Scalar` and
  `Nested`), and the record `IndexedName`. `Concern`, `Concern.LocalTransition`,
  `ParameterValue.Table`, `ParameterValue.Formula`, `Evaluator`, `RateCompiler` and `FlowExtractor`
  use them instead of `Ast.Expr`, `Ast.NumberArray` and `Ast.Indexed`. The translation converts the
  expressions of the syntax tree into them.
- `Ast.Expr` is now sealed. `Ast.ExprVisitor`, `Ast.Expr.accept` and `Ast.Indexed.hasIndices` are
  removed: code that walks an expression uses a `switch` on its type.
- The nodes of the syntax tree are now records: read `kmodel.name()` instead of `kmodel.name`. A node
  receives its `Position` when it is built, instead of `line`, `column` and `at(line, column)`.
  `Ast.NumberArray` (`Scalar`, `Nested`) and `Ast.Literal` (`Number`, `Text`, `Identifier`, `Array`)
  are sealed, without `isScalar` and `rank`. The models of a `Composition` and their renamings are one
  list of `Ast.ModelRef`s. `KModel.connectionMatrix` is a list of rows. The factories
  `Ast.Literal.number`, `string`, `identifier` and `array` are removed.
- The values of the meta-model are now records too: `Attribute`, `Compartment`, `Concern`,
  `Concern.LocalTransition`, `ComposedModel.Transition`, `Context`, `Compiled.Constant`, and the
  `IndexSpec`, `Constant`, `Table` and `Formula` of `ParameterValue`, which is sealed. Read
  `attribute.name()` instead of `attribute.name`. Two of them are equal when their components are equal;
  the state of a `Context` is an array, which is compared by identity. The constructors of `Attribute`
  with two and three arguments, which nothing used, and the class `ParameterValue.Resolution` are removed.
- `SimulationRunner.Settings` and `VisualizationSpec` are now records. The field `Settings.solver` is now
  `solverName()`; `Settings.solver()` still gives the solver.
- The constructors of `SimulationRunner.Settings`, `VisualizationSpec` and `ComposedModel.Transition` are
  now public. Those of the first two do not check their arguments: use `of`, which does.
- The new records refuse null in their lists, and `Context` in its maps. `Attribute.indexOf(null)` and
  `SemanticException.at(null)` now throw a `NullPointerException`.

### Other changes

- The sources are laid out by google-java-format (AOSP variant), checked by Spotless at compile time.
- Local variables, parameters, fields and methods use the paper's vocabulary (state, ground model,
  composed model, context, source and target...).
