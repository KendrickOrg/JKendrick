package jKendrick.model;

import jKendrick.dsl.ast.Ast;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A ground model: a composed model whose parameters all have a value and whose compartments all
 * have an initial cardinality, i.e. a scenario, ready to be simulated.
 *
 * <p>{@link #derivatives(double, double[])} computes the right-hand side of the ODEs of the
 * composed model, which is what the tensor sum produces automatically from the concerns: the
 * inflows and outflows of every transition of the composed automaton (including births and deaths),
 * plus, for a concern whose equations could not be read as flows, its localized equation at each
 * compartment.
 */
public final class GroundModel {
    public final String name;

    /** The composition this scenario binds: the combined model of Definition 2 (rule B.3). */
    public final ComposedModel composed;

    public final Map<String, ParameterValue> parameters;

    /** Bound variables of the scenario: variable -> attribute. */
    public final Map<String, String> variables;

    private final double[] initialState;
    private final List<ComposedModel.Transition> transitions;

    /** Arguments of the Simulation entity (solver, from, to, step...), or empty. */
    public final Map<String, Ast.Literal> simulation;

    /**
     * Arguments of the Visualization entities, by entity name (plot, data, legends...), or empty.
     */
    public final Map<String, Map<String, Ast.Literal>> visualizations;

    /** Warnings that are not errors: those of the composition, then those of the scenario. */
    public final List<String> warnings;

    public GroundModel(
            String name,
            ComposedModel composed,
            Map<String, ParameterValue> parameters,
            Map<String, String> variables,
            double[] initialState,
            Map<String, Ast.Literal> simulation) {
        this(
                name,
                composed,
                parameters,
                variables,
                initialState,
                simulation,
                Collections.emptyMap());
    }

    public GroundModel(
            String name,
            ComposedModel composed,
            Map<String, ParameterValue> parameters,
            Map<String, String> variables,
            double[] initialState,
            Map<String, Ast.Literal> simulation,
            Map<String, Map<String, Ast.Literal>> visualizations) {
        this(
                name,
                composed,
                parameters,
                variables,
                initialState,
                simulation,
                visualizations,
                Collections.emptyList());
    }

    public GroundModel(
            String name,
            ComposedModel composed,
            Map<String, ParameterValue> parameters,
            Map<String, String> variables,
            double[] initialState,
            Map<String, Ast.Literal> simulation,
            Map<String, Map<String, Ast.Literal>> visualizations,
            List<String> scenarioWarnings) {
        this.name = name;
        List<String> allWarnings = new ArrayList<>(composed.warnings);
        allWarnings.addAll(scenarioWarnings);
        this.warnings = Collections.unmodifiableList(allWarnings);
        this.composed = composed;
        this.parameters = Collections.unmodifiableMap(new LinkedHashMap<>(parameters));
        this.variables = Collections.unmodifiableMap(new LinkedHashMap<>(variables));
        this.initialState = initialState.clone();
        this.transitions = composed.transitions();
        this.simulation = Collections.unmodifiableMap(new LinkedHashMap<>(simulation));
        Map<String, Map<String, Ast.Literal>> byEntity = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, Ast.Literal>> entity : visualizations.entrySet()) {
            byEntity.put(
                    entity.getKey(),
                    Collections.unmodifiableMap(new LinkedHashMap<>(entity.getValue())));
        }
        this.visualizations = Collections.unmodifiableMap(byEntity);
    }

    public double[] initialState() {
        return initialState.clone();
    }

    public double initialCardinality(Compartment c) {
        return initialState[composed.indexOf(c)];
    }

    public int dimension() {
        return initialState.length;
    }

    public List<ComposedModel.Transition> transitions() {
        return transitions;
    }

    /** The attribute a bound variable ranges over, or null. */
    public String attributeOfVariable(String variable) {
        return variables.get(variable);
    }

    /** A context for evaluating an expression of {@code owner} localized to {@code current}. */
    public Context context(double t, double[] state, Compartment current, Concern owner) {
        return new Context(this, t, state, current, owner, new HashMap<>());
    }

    /**
     * The context of a transition's rate: at its source, or at its target for an inflow, where the
     * attributes with an entry value are summed out of the cardinalities (the newcomers are born
     * from the whole population, not from the entry compartments only).
     */
    public Context context(double t, double[] state, ComposedModel.Transition transition) {
        if (!transition.isBirth()) {
            return context(t, state, transition.source, transition.concern);
        }
        return new Context(
                this,
                t,
                state,
                transition.target,
                transition.concern,
                new HashMap<>(),
                composed.entryAttributes(transition.concern.attribute.name));
    }

    /** Value of a parameter at a compartment (declared indices resolved from the compartment). */
    public double parameter(String name, Compartment c, double t, double[] state) {
        ParameterValue value = parameters.get(name);
        if (value == null) {
            throw new IllegalStateException("parameter %s has no value".formatted(name));
        }
        return value.at(
                Collections.emptyList(), context(t, state, c, composed.concernOfParameter(name)));
    }

    /**
     * Rate of a transition of the composed automaton in the given state: per capita of the source
     * compartment, or absolute for a birth. Evaluated by the interpreter; the solvers use the
     * compiled rates ({@link #propensity(int, double, double[])}).
     */
    public double rate(ComposedModel.Transition transition, double t, double[] state) {
        return Evaluator.eval(transition.local.rate, context(t, state, transition));
    }

    /**
     * Propensity of a transition: rate times the source cardinality, or the rate itself for a
     * birth.
     */
    public double propensity(ComposedModel.Transition transition, double t, double[] state) {
        return propensity(rate(transition, t, state), transition, state);
    }

    private double propensity(double rate, ComposedModel.Transition transition, double[] state) {
        if (transition.isBirth()) {
            return Math.max(0, rate);
        }
        double n = state[composed.indexOf(transition.source)];
        return n > 0 ? rate * n : 0;
    }

    // ------------------------------------------------------------------ compiled rates

    private Compiled[] compiledRates;
    private int[] sources;
    private int[] targets;
    private Compiled[] compiledOdes;
    private int[] odeTargets;

    /** For each compartment, the transitions whose propensity depends on its cardinality. */
    private int[][] dependents;

    /** The transitions whose rate depends on the time. */
    private int[] timeDependent;

    /**
     * Compiles the rates of the transitions and the right-hand sides of the ODE-only concerns,
     * once.
     */
    private synchronized void compile() {
        if (compiledRates != null) {
            return;
        }
        Compiled[] rates = new Compiled[transitions.size()];
        int[] sourceOf = new int[rates.length];
        int[] targetOf = new int[rates.length];
        List<List<Integer>> dependentsOf = new ArrayList<>();
        for (int c = 0; c < composed.compartments.size(); c++) {
            dependentsOf.add(new ArrayList<>());
        }
        List<Integer> timed = new ArrayList<>();
        for (int i = 0; i < rates.length; i++) {
            ComposedModel.Transition transition = transitions.get(i);
            RateCompiler.Reads reads = new RateCompiler.Reads();
            rates[i] =
                    RateCompiler.compile(
                            transition.local.rate, context(0, null, transition), reads);
            sourceOf[i] = transition.source == null ? -1 : composed.indexOf(transition.source);
            targetOf[i] = transition.target == null ? -1 : composed.indexOf(transition.target);
            if (sourceOf[i] >= 0) {
                reads.state.add(sourceOf[i]); // the propensity is rate x source cardinality
            }
            for (int c : reads.state) {
                dependentsOf.get(c).add(i);
            }
            if (reads.time) {
                timed.add(i);
            }
        }
        dependents = new int[dependentsOf.size()][];
        for (int c = 0; c < dependentsOf.size(); c++) {
            dependents[c] = dependentsOf.get(c).stream().mapToInt(Integer::intValue).toArray();
        }
        timeDependent = timed.stream().mapToInt(Integer::intValue).toArray();
        List<Compiled> odes = new ArrayList<>();
        List<Integer> odeCompartments = new ArrayList<>();
        for (Concern concern : composed.concerns) {
            if (!concern.definedByOdesOnly()) {
                continue;
            }
            for (Compartment c : composed.compartments) {
                Expression rhs = concern.equations.get(c.get(concern.attribute.name));
                if (rhs == null) {
                    continue; // no equation for this value: the concern leaves it unchanged
                }
                odes.add(RateCompiler.compile(rhs, context(0, null, c, concern)));
                odeCompartments.add(composed.indexOf(c));
            }
        }
        compiledOdes = odes.toArray(new Compiled[0]);
        odeTargets = new int[odeCompartments.size()];
        for (int i = 0; i < odeTargets.length; i++) {
            odeTargets[i] = odeCompartments.get(i);
        }
        sources = sourceOf;
        targets = targetOf;
        compiledRates = rates; // last, as the flag
    }

    /** Propensity of the i-th transition of {@link #transitions()}, from its compiled rate. */
    public double propensity(int i, double t, double[] state) {
        if (compiledRates == null) {
            compile();
        }
        double rate = compiledRates[i].eval(t, state);
        int source = sources[i];
        if (source < 0) {
            return Math.max(0, rate);
        }
        double n = state[source];
        return n > 0 ? rate * n : 0;
    }

    /**
     * Propensities of all transitions, written into the array {@code propensities} (of length
     * {@code transitions().size()}).
     */
    public void propensities(double t, double[] state, double[] propensities) {
        if (compiledRates == null) {
            compile();
        }
        for (int i = 0; i < propensities.length; i++) {
            propensities[i] = propensity(i, t, state);
        }
    }

    /**
     * The transitions whose propensity may change when the cardinality of compartment {@code c}
     * changes.
     */
    public int[] dependents(int c) {
        if (compiledRates == null) {
            compile();
        }
        return dependents[c];
    }

    /** The transitions whose rate reads the time (their propensity changes between events). */
    public int[] timeDependent() {
        if (compiledRates == null) {
            compile();
        }
        return timeDependent;
    }

    /** Index of the source compartment of the i-th transition, or -1 for a birth. */
    public int source(int i) {
        if (compiledRates == null) {
            compile();
        }
        return sources[i];
    }

    /** Index of the target compartment of the i-th transition, or -1 for a death. */
    public int target(int i) {
        if (compiledRates == null) {
            compile();
        }
        return targets[i];
    }

    /** d(state)/dt for the composed model. */
    public double[] derivatives(double t, double[] state) {
        if (compiledRates == null) {
            compile();
        }
        double[] derivatives = new double[state.length];
        for (int i = 0; i < compiledOdes.length; i++) {
            derivatives[odeTargets[i]] += compiledOdes[i].eval(t, state);
        }
        for (int i = 0; i < compiledRates.length; i++) {
            double flow = propensity(i, t, state);
            if (sources[i] >= 0) {
                derivatives[sources[i]] -= flow;
            }
            if (targets[i] >= 0) {
                derivatives[targets[i]] += flow;
            }
        }
        return derivatives;
    }
}
