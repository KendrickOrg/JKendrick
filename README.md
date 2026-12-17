# JKendrick

JKendrick is a Java implementation of [Kendrick](https://github.com/KendrickOrg/kendrick/wiki), a
domain-specific language for epidemiological modeling in which a model is composed from independent
*concerns* (the disease dynamics, the host species, the spatial structure, a control policy...). It is
the reference implementation of the *new* Kendrick syntax used by the paper "A Formal Approach to
Separation of Concerns in Epidemiology Modeling": a script is parsed, given its meaning by building
the objects of the mathematical meta-model (concerns as automata, their tensor-sum composition, the
ground model of a scenario), and run deterministically (RK4 on the composed ODE system, produced
automatically) or stochastically (Gillespie's direct method, Anderson's next reaction method when a rate reads the
time, tau-leap, on the composed continuous-time Markov chain).

## Contents

- [Installation](#installation)
- [Usage](#usage)
  - [Writing a model](#writing-a-model)
  - [Running a script from the command line](#running-a-script-from-the-command-line)
  - [KendrickStudio, the graphical front end](#kendrickstudio-the-graphical-front-end)
  - [Using JKendrick from Java](#using-jkendrick-from-java)
- [The language](#the-language)
  - [Key concepts](#key-concepts)
  - [Grammar](#grammar)
  - [Meaning of names](#meaning-of-names)
  - [Simulation and Visualization](#simulation-and-visualization)
  - [Errors](#errors)
- [How it works](#how-it-works)
  - [Reading the code](#reading-the-code)
  - [Relation to stochastic automata networks](#relation-to-stochastic-automata-networks)
- [Tests](#tests)
- [Publications](#publications)
- [Acknowledgments](#acknowledgments)

## Installation

Requirements: a JDK 23 or later and Apache Maven 3.6 or later. Check with
`java -version` and `mvn -version`.

    git clone https://github.com/KendrickOrg/JKendrick.git
    cd JKendrick
    mvn package

`mvn package` generates the parser from the grammar (`antlr4-maven-plugin`), compiles, runs the tests
and produces two jars in `target/`:

- `jkendrick.jar`: a self-contained ("fat") jar including XChart and the ANTLR runtime, whose main
  class is the graphical front end; `java -jar target/jkendrick.jar` is all that is needed to use it;
- `JKendrick-0.2-SNAPSHOT.jar`: the classes alone, for use as a library with Maven.

`mvn package -DskipTests` skips the tests (about ten seconds). In IntelliJ IDEA or Eclipse, open the
project as a Maven project: the generated parser (`target/generated-sources/antlr4`, package
`jKendrick.dsl.grammar`) is picked up automatically; do not commit it.

The sources are laid out by google-java-format, in its AOSP variant (4-space indent, 100 columns),
through the Spotless plugin: the build fails on a file that is not formatted, and `mvn spotless:apply`
formats them all. `-Dspotless.check.skip=true` skips the check while experimenting; run
`mvn spotless:apply` before committing. Layout-only commits are listed in `.git-blame-ignore-revs`,
which GitHub reads; `git config blame.ignoreRevsFile .git-blame-ignore-revs` makes a local `git blame`
skip them too.

The dependencies are [XChart](https://knowm.org/open-source/xchart/) 3.8.8 (charts), the
[ANTLR 4](https://www.antlr.org/) 4.13.2 runtime (parsing), and JUnit 5 and
[ArchUnit](https://www.archunit.org/) 1.3.0 (tests only); Maven downloads them.

## Usage

### Writing a model

A script is a text file, conventionally `*.kendrick`, made of entities ended by a period. The
following script is `src/test/resources/models/Model1.kendrick`, an SEIRS model of influenza:

    KModel SEIRS
        attribute: #(status in (S E I R));
        parameters: #(beta lambda gamma mu sigma nu);
        lambda: #(beta*I/N);
        equations: #(
             S:t=mu*N - lambda*S - mu*S + nu*R.
             E:t=lambda*S - sigma*E - mu*E.
             I:t=sigma*E - gamma*I - mu*I.
             R:t=gamma*I - mu*R - nu*R.).

    Composition Influenza
        model: 'SEIRS'.

    Scenario Scr1
        on: 'Influenza';
        mu: 0.00137;
        beta: 0.5;
        gamma: 0.233;
        sigma: 0.67;
        nu: 0.00274;
        S: 49900;
        I: 100.

    Simulation InfluenzaSim
        solver: 'rungeKutta';
        scenario: 'Scr1';
        from: 0;
        to: 1500;
        step: 1.

    Visualization InfluenzaViz
        plot: 'diagram';
        for: 'InfluenzaSim';
        xLabel: 'Time (days)'.

A `KModel` is a concern: an attribute partitioning the population (here the infection `status`),
the parameters it introduces, and its dynamics, given as ODEs (`equations:`) or as transitions
between attribute values (`transitions: #(S -- lambda --> E. E -- sigma --> I. ...)`). A
`Composition` lists the concerns of the model, and may rename names a concern declares for this
composition (`model: 'Zone' renaming: #((1 z1) (2 z2))`, so that two concerns written independently
with the same values or parameter names compose unedited); a `Scenario` gives every parameter and initial
size a value; a `Simulation` says how to run it and a `Visualization` what to plot.

Separation of concerns shows when the model grows. `Model2.kendrick` adds a second concern,

    KModel MultiSpecies
        attribute: #(species in (humans birds)).

and the composition `model: 'SEIRS'; model: 'MultiSpecies'` yields the 8-compartment model
(S/E/I/R x humans/birds) automatically; the scenario then gives the species-dependent values with
indexed names: `mu_species: #(0.0000365 0.00137)`, a transmission matrix `beta_ki: #(#(0 0.025) #(0 0.5))`
over variables bound by `var: #((k in species) (i in species))`, and the force of infection
`lambda_k: #(sum_ (i in species) beta_ki*I_i/N_i)`. `Model3.kendrick` adds a `MetaPopulation` concern
(15 zones on a one-way ring, `topology: #(ring oneWay)`, and a `transitionRate:`) and `Model4.kendrick` an `Isolation` concern
given by transitions; none of the earlier concerns is modified. The four scripts are the models of the
paper; `kendrick models/SYNTAX.md` in the
[artifacts repository](https://github.com/KendrickOrg/Kendrick-separation-of-concerns-artifacts)
of the paper is the language reference.

### Running a script from the command line

    java -cp target/jkendrick.jar jKendrick.Kendrick model.kendrick [--csv out.csv] [--png out.png] [--show]

runs the script's `Simulation` entity and prints the model's size and the totals per status (and
species) at the end of the run:

    Influenza: 1 concerns, 4 compartments, 9 transitions
    1 run(s), t = 0.0 .. 1500.0
      S                          23422.4028
      E                            160.0782
      I                            458.5267
      R                          25958.9923

`--csv` writes the full trajectory of the first run (one column per compartment), `--png` draws the
script's `Visualization` entities (one PNG per entity, suffixed with the entity's name when there are
several) and `--show` opens them in windows. Without a `Visualization` entity, the chart shows one
curve per status.

### KendrickStudio, the graphical front end

    java -jar target/jkendrick.jar [model.kendrick]

opens KendrickStudio: a script editor on the left, the chart of the script's `Visualization` entity
on the right, a log below. *Open...* loads a script, *Run* (or Ctrl+Enter) runs it in the background
and shows the chart and the totals; errors are logged with their line and column and the caret is
moved to the first one. On the chart, drag a rectangle to zoom on a time interval and double-click
(or use the *Reset Zoom* button) to see the whole run again; `--show` on the command line opens the same chart. *Save* and *Save as...* write the script, *Save chart as PNG...* the chart.

### Using JKendrick from Java

    import jKendrick.Kendrick;
    import jKendrick.chart.ChartRenderer;
    import jKendrick.model.GroundModel;
    import jKendrick.simulation.*;

    Experiment experiment = Kendrick.load(Paths.get("model.kendrick")); // parse + build; or Kendrick.load(String)
    List<Trajectory> runs = Kendrick.run(experiment);                   // as the Simulation entity says
    Trajectory t = runs.get(0);
    Map<String, double[]> byStatus = t.aggregate("status");            // "S", "E", "I", "R" -> values at t.times
    GroundModel model = experiment.groundModel();                      // without its run settings
    double[] dy = model.derivatives(0, model.initialState());           // the composed ODE system, if needed

    // or choose the solver yourself
    Trajectory ode = new RungeKuttaSolver(4).solve(model, 0, 1500, 1).get(0);         // 4 substeps per step
    List<Trajectory> ssa = new GillespieSolver(20, 7L).solve(model, 0, 1500, 1);       // 20 runs, seed 7
    List<Trajectory> nrm = new NextReactionSolver(20, 7L).solve(model, 0, 1500, 1);    // same, for rates that read t
    XYChart chart = ChartRenderer.chart(Kendrick.visualizations(experiment).get(0), ssa);  // XChart
    ChartRenderer.savePng(chart, Paths.get("ssa.png"));

The library jar is `target/JKendrick-0.2-SNAPSHOT.jar`; `mvn install` puts it in the local Maven
repository as `fr.lip6:JKendrick:0.2-SNAPSHOT`.

## The language

### Key concepts

An epidemic ***model*** is a continuous-time Markov chain (CTMC), although it is typically described as
a set of ordinary differential equations (ODEs). A full epidemic model is a composition of
***concerns***: aspects of the model, each with its own states and transitions, such as the disease
dynamics (SIR, SEIRS...), a spatial or age structure, the host species or a control policy. The *core*
concern (SIR, SIS, SEIR...) introduces the epidemic status, and every epidemic model has one.
Mathematically, the concerns are the automata of a stochastic automata network, and the automaton of one
individual is their tensor sum: its compartments are the Cartesian product of the concerns' states, its
transitions are those of the concerns replicated over the other concerns' states, and its rates may
depend on the whole state.

A ***scenario*** gives a value to the parameters and an initial size to the compartments. The result is
a ***ground model***, which can be run by a ***solver*** in a ***simulation*** for a given duration and
time step. Since the models are CTMCs they can be run with Gillespie's algorithm (or Anderson's next
reaction method when a rate reads the time) or the faster tau-leap; their ODEs (the mean-field
equations) can also be solved numerically, with RK4.

### Grammar

The grammar is `src/main/antlr4/jKendrick/dsl/grammar/Kendrick.g4` (ANTLR 4). In one screen:

    script        : entity+ EOF
    entity        : 'KModel' ID clause (';' clause)* '.'
                  | 'Composition' ID modelRef (';' modelRef)* '.'
    modelRef      : 'model:' STRING ('renaming:' '#(' ('(' value value ')')+ ')')?
                  | 'Scenario' ID 'on:' STRING (';' assignment)* '.'
                  | 'Simulation' ID (KEYWORD literal) (';' KEYWORD literal)* '.'
                  | 'Visualization' ID (KEYWORD literal) (';' KEYWORD literal)* '.'
    clause        : 'attribute:' '#(' ID 'in' domain ')'
                  | 'parameters:' '#(' ID+ ')'
                  | 'equations:' '#(' equation ('.' equation)* '.'? ')'
                  | 'transitions:' '#(' transition ('.' transition)* '.'? ')'
                  | 'connectionMatrix:' '#(' ('#(' NUMBER+ ')')+ ')'
                  | 'topology:' '#(' ID ID? ')'                 -- ring | line | complete, oneWay | twoWay
                  | 'entry:' '#(' (ID | NUMBER) ')'             -- the value taken at entry into the population
                  | 'inherited'                                 -- the attribute is inherited on purpose (no warning)
                  | 'transitionRate:' '#(' expr ')'
                  | KEYWORD '#(' expr ')'                       -- default formula of a parameter
    domain        : '(' (ID | NUMBER)+ ')' | '(' 'range' NUMBER NUMBER ')'
    equation      : KEYWORD 't' '=' expr                        -- S:t = ...
    transition    : ID '--' expr '-->' ID
    assignment    : 'var:' '#(' ('(' ID 'in' ID ')')+ ')'
                  | KEYWORD (NUMBER | numberArray | '#(' expr ')')
    expr          : '-' expr | expr ('*'|'/') expr | expr ('+'|'-') expr
                  | 'sum_' '(' ID 'in' ID ')' expr              -- lowest precedence: the body extends to the right
                  | ID '(' expr (',' expr)* ')' | ID | 't' | NUMBER | '(' expr ')'
    KEYWORD       : [a-zA-Z][a-zA-Z0-9_]* ':'
    ID            : [a-zA-Z][a-zA-Z0-9_]*
    STRING        : '\'' ... '\''      COMMENT : '"' ... '"' (skipped)

The functions are `sin`, `cos`, `exp`, `log`, `sqrt`, `abs`, `min`, `max`, `pow`. `Empty` names the
outside of the population in transitions: `status -- mu --> Empty` (deaths from every status),
`Empty -- mu*N --> S` (births). A concern may only name its own parameters and attribute values (plus
`N` and `t`): dependencies between concerns belong to the scenario.

A spatial concern gives the graph of its zones either explicitly, as an adjacency matrix
(`connectionMatrix: #(#(0 1 0) #(0 0 1) #(1 0 0))`, row = origin, column = destination), or as a named
`topology:` over the values of its attribute, in their order: `ring` (each zone is linked to the next
one, the last to the first), `line` (each zone to the next one) or `complete` (every pair of zones).
A topology is two-way unless `oneWay` is given (`topology: #(ring oneWay)`; `twoWay` is accepted
for emphasis). Both are exclusive and both need a `transitionRate:`, the rate at which an individual
follows an arc: the concern's transitions are one per arc, replicated over the other concerns.

An inflow from the outside (`Empty -- mu*N --> S`, a birth or an immigration) has no source
compartment to be replicated from. By default an attribute is *inherited*: the inflow is replicated
over its values, each receiving newcomers in proportion to its own population, which is right for
species or zones. An attribute that is *acquired* during life (isolation, age, vaccination) declares
with `entry:` the value every newcomer takes, `entry: #(free)`, `entry: #(young)`: the whole inflow
then lands on that value and its rate is evaluated with the attribute summed out, so that `mu*N`
is mu times the whole population, isolated individuals included. Without it, the isolation concern
of Model 4 would create susceptible birds born isolated, and isolated for life. A concern with inflows that
combines with an attribute neither inherited nor given an entry value gets a warning (`ComposedModel.warnings`,
printed on stderr by the command line) that names the inflows and the attribute; `inherited` declares the
attribute inherited on purpose, as species and zones are in the models of the paper.

### Meaning of names

- A **parameter** name denotes its value in the scenario: a constant (`mu: 0.00137`), a table indexed by
  attributes (`mu_species: #(0.0000365 0.00137)`, one value per species, in the order of the attribute's
  values) or by bound variables (`beta_ki: #(#(0 0.025) #(0 0.5))` after `var: #((k in species) (i in species))`),
  or a formula (`lambda_pk: #(sum_ (i in species) beta_ki*I_ip/N_ip)`). An unindexed reference (`mu`) takes
  the indices from the compartment it is evaluated at; an indexed one (`beta_ki`) supplies them.
  A formula given in a concern (`lambda: #(beta*I/N)`) is a default the scenario may override.
- **`N`** and an **attribute value** (`S`, `I_ip`, `I_humans_free`) denote cardinalities: the number
  of individuals in the compartments they select. Unindexed, the name is localized to the current
  compartment (all other attributes fixed to its values; for `N`, the concern's own attribute is summed
  out, so `N` in SEIRS is the population of the current species and zone); indexed, it fixes only the
  attributes its indices mention and sums over the others. An index token is an attribute name (value
  taken from the current compartment), an attribute value (`free`, `1`) or a run of bound single-letter
  variables (`ip`).
- **`sum_ (i in a) e`** sums `e` over the values of attribute `a`; **`t`** is the time.
- An **initial cardinality** is assigned to a compartment name: `S: 49990` spreads 49 990 evenly over
  all the S compartments, `S_birds_1: 49990` gives it to one; the last assignment wins. An assignment
  that is spread over the values of an attribute with an `entry:` value gets a warning (`GroundModel.warnings`,
  printed on stderr), since individuals do not usually start in every acquired state: index it with the
  entry value (`S_species_free`) or with the attribute.

### Simulation and Visualization

`Simulation` takes `solver:` (`'rungeKutta'`, `'gillespie'`, `'nextReaction'` or `'tauLeap'`), `from:`,
`to:`, `step:` (the times at which the state is recorded), for the stochastic solvers `runs:` and
`seed:`, `substeps:` (RK4 sub-steps per step, or tau-leap leaps per step), and for the next reaction
solver `panels:` (starting Simpson panels per step for the rates that read the time, default 8) and
`quadratureStep:` (the largest width of a starting panel, default 0.125 time unit). The stochastic solvers need every
concern's dynamics as transitions: a concern given by ODEs provides them when every term of its
equations is a flow proportional to its source compartment (`-lambda*S` in `S` matched by `+lambda*S`
in `E` is `S -- lambda --> E`; an unmatched `-mu*S` is a death, an unmatched `+mu*N` a birth), which
are the hypotheses under which a deterministic model reads as a CTMC; other equations keep their ODE
reading and the stochastic solvers say so.

`gillespie` is the direct method: the propensities are held constant between two events, which is
exact when no rate reads `t`. A model with a rate that reads `t` is refused by it and directed to
`nextReaction`, Anderson's modified next reaction method (J. Chem. Phys. 127, 214107, 2007), which
drives every transition by its own unit-rate Poisson process and integrates its propensity between
events (adaptive Simpson's rule on starting panels of width `h = min(step / panels, quadratureStep)`,
each panel split three times whatever its estimates and then until two estimates agree to a relative
1e-9), so that a seasonal forcing such as `beta*(1+cos(t))` is simulated up to that quadrature error.
The rate is sampled every `h / 32` before any panel is accepted; a rate that varies between those
points is missed or overcounted (with the defaults, `1 - cos(512*pi*t)` integrates to 0, see
`QuadratureTest`, and `1 + cos(512*pi*t)` to 2, over [0, 1]). On rates that do
not read `t` the two methods give the same law. `tauLeap` holds the rates constant within a leap and drops the firings of a transition beyond
what its source compartment holds, so that the population is conserved.

What the stochastic solvers check: the initial state must be a vector of nonnegative integers (an
unindexed initial cardinality spread evenly over compartments may give fractions: index it), and a
run stops with an error naming the transition and the time when a propensity is negative, infinite
or undefined (a rate is evaluated only where its source compartment is nonempty, so a quotient by an
empty sub-population is not an error until an individual is there to move). They do not bound the
number of events, which is finite when the inflow rates grow at most linearly with the population.
Every solver, the deterministic one included, sets a negative inflow rate to zero, so a negative inflow
formula means no inflow. The deterministic solver checks none of the rest and propagates negative or
undefined per capita rates into the trajectory.

`Visualization` takes `plot: 'diagram'` (series against time, the only kind for now), `for:` (a
Simulation), `data:` (`#(I_species)`: one series per species, the infectious summed over the other
attributes; `#(I)`: the total; `#(I_species_zone)`: one per species and zone; `#(I_birds_zone)`: an
attribute value as index selects it, here the infectious birds, one series per zone; absent: one series per
status), `legendTitle:`, `legends:` (renames the series, in order), `xLabel:`, and optionally `yLabel:`
and `title:`. With several stochastic runs every run is drawn as a thin curve of its series' colour.

### Errors

Syntax errors are reported together as `file:line:column: message`. Semantic errors name the entity
and end with the position of the faulty assignment, transition, equation or entity:
`Scenario Sc: 'gamma' is neither a parameter nor a compartment of C (line 4, column 22)`.

## How it works

The pipeline is script -> AST -> meta-model objects -> trajectories, one package per stage:

- `jKendrick.dsl.parser.KendrickParserFacade` parses a script with the generated ANTLR parser into
  `jKendrick.dsl.ast.Ast` (`KModel`, `Composition`, `Scenario`, `Simulation`, `Visualization`,
  expressions, `Indexed` names such as `beta_ki` = base `beta`, indices `[ki]`). The AST is purely
  syntactic. Entities, equations, transitions, topologies and assignments record their position.
- `jKendrick.dsl.semantics.ModelBuilder` gives the AST its meaning by building the objects of
  `jKendrick.model`, which is how the paper defines the semantics of Kendrick: a `KModel` denotes a
  `Concern` (an `Attribute`, parameters, local transitions between attribute values or one equation per
  value); a `Composition` denotes a `ComposedModel`, the tensor sum of its concerns (`Compartment`s =
  Cartesian product of the attributes' values, in lexicographic order, `transitions()` = every local
  transition replicated over the other concerns' states); a `Scenario` denotes a `GroundModel`, with
  a `ParameterValue` (`Constant`, `Table` or `Formula`) per parameter and an initial state.
  `ModelBuilder.build` applies the rules of Appendix B of the paper, each in its own classes (see
  [Reading the code](#reading-the-code)). Most conditions that these classes check are methods whose
  names state them, such as `checkRingHasAtLeastTwoValues`, and which raise the error when the condition
  fails.
  The result is an `Experiment`: the ground model and its `RunSettings`.
- `jKendrick.model.Evaluator` is the interpreter of `Expression`s and fixes the meaning of names as
  described above; `RateCompiler` compiles each rate once into a closure over `(t, state)` that means
  exactly what `Evaluator` computes (tables become constants, cardinalities sums over precomputed
  compartment indices, `sum_` is unrolled, formulas are inlined) and records which compartments it
  reads. `GroundModel` exposes the compiled propensities, the dependency lists and `derivatives(t, state)`,
  the right-hand side of the composed ODE system.
- `jKendrick.simulation` holds the solvers (`RungeKuttaSolver`, `GillespieSolver` with incremental
  propensity updates, `NextReactionSolver` with one `TransitionClock` per transition and
  `Quadrature`, `TauLeapSolver`), `Trajectory` (times x compartments, `aggregate(...)`, `toCsv()`),
  `SimulationRunner` (reads the `Simulation` entity) and `VisualizationSpec` (reads a `Visualization`
  entity and extracts the series of a trajectory).
- `jKendrick.chart.ChartRenderer` draws the series of a `VisualizationSpec` with XChart.
- `jKendrick.Kendrick` is the command-line entry point and the API (`load`, `build`, `run`,
  `visualizations`); `jKendrick.ui.KendrickStudio` the Swing front end.

Model 3 of the paper (3 concerns, 120 compartments, 390 transitions, 825 000 individuals) runs 1500
days of Gillespie or of the next reaction method in about a minute (61 and 67 s on a laptop) and of RK4 in a
few tenths of a second.

### Reading the code

Each package starts with a page that says what it contains (`package-info.java`). To follow a script from
its text to its trajectories, read these three classes:

1. [`Kendrick`](src/main/java/jKendrick/Kendrick.java): `load`, then `run`;
2. [`ModelBuilder`](src/main/java/jKendrick/dsl/semantics/ModelBuilder.java): from the syntax tree to the mathematical objects;
3. [`Solver`](src/main/java/jKendrick/simulation/Solver.java) and the classes that implement it.

The definitions and propositions of Section 3 of the paper are in the package `jKendrick.model`:

| In the paper | In the code |
|---|---|
| Definition 1, model | [`Concern`](src/main/java/jKendrick/model/Concern.java): the values of its [`Attribute`](src/main/java/jKendrick/model/Attribute.java) are the compartments, its `parameters` the parameters, and its `transitions` the matrix Q, whose rates are [`Expression`](src/main/java/jKendrick/model/Expression.java)s. Two transitions between the same compartments stay two events; their rates add up. [`IndependenceCheck`](src/main/java/jKendrick/dsl/semantics/IndependenceCheck.java) verifies that the expressions name only the concern's own compartments and parameters, N and t. |
| Definition 1, binding and ground model | [`GroundModel`](src/main/java/jKendrick/model/GroundModel.java). The binding is the map `parameters` from names to [`ParameterValue`](src/main/java/jKendrick/model/ParameterValue.java)s (a constant, a table or a formula), and `parameter(name, c, t, state)` gives the value of a parameter at a compartment. The state n is an array, in the order of `ComposedModel.compartments`. |
| Definition 2, combination | [`ComposedModel`](src/main/java/jKendrick/model/ComposedModel.java): `compartments` is the product, and `transitions()` copies each transition of a concern over the states of the others. A `ComposedModel.Transition` records its owner, `concern`. |
| Definition 2, localization | [`Context`](src/main/java/jKendrick/model/Context.java) (the compartment `current` and the concern `owner`), read by [`Evaluator.constraints`](src/main/java/jKendrick/model/Evaluator.java). |
| Lemmas 1 and 2 | There is no binary operator: [`ComposedModel`](src/main/java/jKendrick/model/ComposedModel.java) takes the whole family of concerns, as rule B.3 does. A test of `ValidationSetTest` checks that another order only permutes the compartments. |
| Definition 3, open model | In [`Concern`](src/main/java/jKendrick/model/Concern.java), a `LocalTransition` without a source is an inflow, and one without a target an outflow. The entry set and the source map follow from `Attribute.entry`. When it is a value, the states are acquired: the entry set is this value, and its source is all the values. When it is null, the states are inherited: the entry set is all the values, and each is its own source. |
| Definition 4, combination of open models | [`ComposedModel.transitions`](src/main/java/jKendrick/model/ComposedModel.java) copies the outflows like any transition and places the newcomers (`isEntry`). The sub-population in which an inflow is read is given by `Context.summed`, the attributes summed out, which [`GroundModel.context`](src/main/java/jKendrick/model/GroundModel.java) fills. |
| Proposition 3 and Corollary 4, independence is preserved | Every `ComposedModel.Transition`, outflows and inflows included, refers to the `LocalTransition` of its concern, with its expression unchanged. |
| Proposition 5, the combined dynamics is derived | [`GroundModel.derivatives`](src/main/java/jKendrick/model/GroundModel.java) gives the mean-field equations, and `GroundModel.propensity` the total rate of an event, called its propensity in the code. Both are computed from the transitions and the bindings. |

The translation rules of Appendix B are in the package `jKendrick.dsl.semantics`. What they say about the
run is in the packages `jKendrick.model` and `jKendrick.simulation`:

| Rule | Translation | At run time |
|---|---|---|
| B.1, expressions | [`Kendrick.g4`](src/main/antlr4/jKendrick/dsl/grammar/Kendrick.g4) (syntax and precedence), `Ast.Indexed` (base and index tokens), [`ExpressionBuilder`](src/main/java/jKendrick/dsl/semantics/ExpressionBuilder.java) | [`Evaluator`](src/main/java/jKendrick/model/Evaluator.java) says what a name denotes and is the rule written plainly; [`RateCompiler`](src/main/java/jKendrick/model/RateCompiler.java) computes the rates for the solvers, and rejects an unknown function or name |
| B.2, concerns | [`ConcernBuilder`](src/main/java/jKendrick/dsl/semantics/ConcernBuilder.java), [`MatrixTransitions`](src/main/java/jKendrick/dsl/semantics/MatrixTransitions.java) (`connectionMatrix:`, `topology:`), [`FlowExtractor`](src/main/java/jKendrick/dsl/semantics/FlowExtractor.java) (equations in flow form), [`IndependenceCheck`](src/main/java/jKendrick/dsl/semantics/IndependenceCheck.java) | |
| B.3, composition | [`CompositionBuilder`](src/main/java/jKendrick/dsl/semantics/CompositionBuilder.java) (with `Concern.renamed` for `renaming:`), [`ComposedModel`](src/main/java/jKendrick/model/ComposedModel.java) (the namespace rule, the compartments, the transitions) | [`GroundModel`](src/main/java/jKendrick/model/GroundModel.java) (the equations and the total rates; a negative inflow rate is read as zero) |
| B.4, scenario | [`ScenarioBuilder`](src/main/java/jKendrick/dsl/semantics/ScenarioBuilder.java) (which also installs the default bindings, `Concern.parameterFormulas`), [`InitialStateBuilder`](src/main/java/jKendrick/dsl/semantics/InitialStateBuilder.java), [`FormulaCycleCheck`](src/main/java/jKendrick/dsl/semantics/FormulaCycleCheck.java) | [`ParameterValue`](src/main/java/jKendrick/model/ParameterValue.java) |
| B.5, simulation and visualization | [`RunSettingsBuilder`](src/main/java/jKendrick/dsl/semantics/RunSettingsBuilder.java) | [`SimulationRunner`](src/main/java/jKendrick/simulation/SimulationRunner.java), [`RungeKuttaSolver`](src/main/java/jKendrick/simulation/RungeKuttaSolver.java), [`StochasticSolver`](src/main/java/jKendrick/simulation/StochasticSolver.java) (admissibility), [`GillespieSolver`](src/main/java/jKendrick/simulation/GillespieSolver.java), [`NextReactionSolver`](src/main/java/jKendrick/simulation/NextReactionSolver.java) with [`Quadrature`](src/main/java/jKendrick/simulation/Quadrature.java), [`TauLeapSolver`](src/main/java/jKendrick/simulation/TauLeapSolver.java), [`VisualizationSpec`](src/main/java/jKendrick/simulation/VisualizationSpec.java) |

A concern whose equations are not in flow form is outside these definitions, as rule B.2 says. It keeps its
equations (`Concern.definedByOdesOnly`), only the Runge-Kutta solver accepts it, and
`GroundModel.derivatives` adds them to the others.

### Relation to stochastic automata networks

In the terms of Plateau's stochastic automata networks (SANs), a `Concern.LocalTransition` is a *local
event descriptor*: a transition of one automaton whose rate may be a function of the state of the others
(a functional rate), and `ComposedModel` is the *local part* of the SAN descriptor, the tensor sum of
the concerns' generators. One individual is the network of the concerns' automata: its state is its
tuple of attribute values. The population is many such individuals, and the state JKendrick simulates is
the vector of counts, i.e. the lumped chain of identical individuals, which is what makes populations of
10^5 tractable. What the language does not have yet are *synchronizing events*, by which one event
changes two attributes of an individual at once (hospitalisation at symptom onset: status and location;
isolation on a positive test; a birth directly into the infectious state). Such an event belongs to two
concerns, so it cannot be written in either without coupling them; the planned place for it is the
`Composition`, next to the functional rates of the `Scenario`, the only other place where concerns meet,
and the composed generator then becomes the full SAN descriptor (tensor sum plus Plateau's synchronizing
terms).

## Tests

`mvn test` runs the JUnit 5 tests: the parser on the four models (`KendrickParserFacadeTest`), the
semantic rules and their error messages (`ModelBuilderTest`), the agreement of the compiled rates
with the interpreter and the completeness of the dependency lists (`RateCompilerTest`), the composed
ODE systems against the hand-written MATLAB versions of the paper at 1500 days
(`GroundModelSimulationTest`; the MATLAB scripts are in the artifacts repository, `matlab models/M1..M4`,
and were run with Octave), the solvers (`SolversTest`: Gillespie runs are integer, conservative and
close to the ODE on average, tau-leap close to Gillespie, flow-form equations run stochastically;
`NextReactionSolverTest`: the next reaction solver on pure death processes with a constant, a linear,
an oscillating and a delayed hazard, whose survival is known exactly, the ensemble mean of 200 runs
within three standard errors of it and the variance too, against Gillespie on a constant rate, and on
arrivals at a constant rate, a Poisson process;
`AdmissibilityTest`: a negative or undefined rate stops the run, a fractional initial state is
refused, tau-leaping conserves the population when a leap overshoots; `ValidationSetTest`: the semantic
cases of the translation on derivatives and event systems at chosen states against hand-computed values:
a rate that differs by species, a force of infection summed over species by a scenario formula, births
over an inherited and into the entry value of an acquired attribute, two coincident transitions or
equation terms kept as two events, and a composition in the other order equal under the permutation of
the compartments), the namespace rule (`NameClashTest`: a composition in which a name belongs to two
concerns or two categories is rejected; `RenamingTest`: the `renaming:` clause composes two concerns
with the same values or the same parameter name, renames the concern's expressions and compartments,
and rejects an undeclared name, a renaming that still clashes and a reserved name), three defects found
by a referee in October 2026 (`SecondReviewTest`: the replicate runs of the stochastic solvers are seeded
independently, so that the probability that an SIR epidemic with beta = 2, gamma = 1, S = 99, I = 1 dies out
at its first event is 1/2.98 within three standard errors over 2000 runs, which consecutive seeds broke for
the next reaction method; `S:t = -beta*S*I/N` is read as flows; a concern cannot sum over another concern's
attribute) and the series extraction of `Visualization` (`VisualizationSpecTest`).

`SolverContractTest` runs the four solvers through what the interface `Solver` promises.
`DependencyRuleTest` checks, with ArchUnit, that the dependencies between the packages point inward: the
meta-model uses no other package, the simulation uses only the meta-model, and neither knows the language.

`GoldenTrajectoriesTest` is the safety net of changes that should not change behavior, such as
refactorings. It runs the four scripts of the paper (`src/test/resources/golden/Model1.st` to `Model4.st`,
copied from the artifacts repository) and compares their trajectories, at 36 times from day 0 to day 1500,
with the trajectories the paper reports (`generated/kendrick-trajectories` of the artifacts repository,
JKendrick v0.2.6), to 1e-9 of the largest value of each compartment: room for the rounding of reordered
floating-point operations, not for a change. It also pins, as exact counts, what the paper's trajectories
do not see: the draws of the three stochastic solvers on Model 1 (200 days, two runs with seed 42) and on
Model 4 (the first day for Gillespie's and the next reaction methods; 1500 days by tau-leaping with seed 1,
the first of the ten runs of Section 5.2 of the paper); the order of the 990 transitions of Model 4, which
decides which transition a draw selects; and a seasonal force of infection, which only the next reaction
method and the sub-steps of a step exercise (Model 1 over 30 days: next reaction, tau-leaping and Runge-Kutta
with four sub-steps). Two scripts that are not models of the paper cover the constructs that the four models
leave out: `Constructs.st` (renamed concerns, inflows and outflows, negated factors and terms, nested sums, a
two-way topology, a weighted connection matrix, entry values) and `OdesOnly.st` (equations that are not in
flow form). Their translation is pinned as text, and their trajectory as numbers. A last test checks that the
command line writes `Trajectory.toCsv()`, the format the artifacts read.

After a deliberate change of behavior, regenerate the references with
`mvn test -Dtest=GoldenTrajectoriesTest -Dgolden.update=true` (the run then fails, so that a forgotten switch
cannot turn the net off), review `git diff`, regenerate `generated/kendrick-trajectories` in the artifacts
repository, check that the paper's numbers still hold, and say in the commit why the references changed.

`GoldenMessagesTest` is the safety net of the error messages and warnings. Each script of
`src/test/resources/golden/errors/*.cases` makes JKendrick report an error, warnings, or nothing (when
a case checks that a warning is not given), and the test compares what it reports, word for word and with
its line and column when it has one, with the reference in the matching `.messages` file. Every case runs
under three locales and must report the same text. `GoldenMessagesCoverageTest` checks that every place
of the code that raises an error or a warning is reached by a case, or is listed with the reason: in a
`.unreachable` file when no script can reach it, or in a `.unchecked` file when its message is built from
a variable. Most unreachable places are in the interpreter `Evaluator.eval`, which running a script never
calls (the solvers use the compiled rates of `RateCompiler`; `RateCompilerTest` compares the two). After a
deliberate change of a message, regenerate the references with
`mvn test -Dtest=GoldenMessagesTest -Dgolden.update=true`, review `git diff --word-diff`, and say in the
commit why the messages changed.

The scripts of `tools/refactoring-proofs` check that a refactoring leaves the behavior unchanged,
beyond what the tests see. They need Python 3, git, the JDK and Maven, which they run offline.
`same_bytecode.py` builds two revisions and compares the bytecode of every class, with its string
constants. Line numbers and the names of local variables are not compared; other renames are declared
in a file (`renames-2a.txt` and `renames-2b.txt` list those of commits 30406bb and 980b2c7). A change of
layout or of a comment, or a declared rename, thus leaves no difference. A rewrite of the error messages
changes the bytecode, so `same_messages.py` checks it in the source. It reads each message at the base
revision and in the working tree as a sequence of literal pieces and expressions. A concatenation and
its template with `formatted` then compare equal, even for a message no script can reach. With
`--across`, it compares the messages of a folder whatever file each is in, for code moved between
classes. The first lines of each script say how to run it and what it does not see.

## Publications

See [Mikal Ziane's web page](https://perso.lip6.fr/Mikal.Ziane/). The Kendrick project (Pharo
implementation, wiki) is at https://github.com/KendrickOrg/kendrick.

## Acknowledgments

Earlier versions of JKendrick (2022-2025, alpha and pre-alpha; the 2022-2023 prototype is kept at
https://github.com/KendrickOrg/JKendrick-prototype-2023) were implemented with the help of
students of our group: Alya Ayinde, Sophie Depierre, A Yvan Guifo Fodjo and Willien Hu. The present version was written with the
assistance of Claude (Anthropic), under the direction of the authors, who checked and tested every
generated program.
