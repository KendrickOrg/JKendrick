package jKendrick.model;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The context in which an expression is evaluated: the context (c, J, rho, F, n, t) of rule B.1 of
 * the paper, together with the ground model that gives the parameters their values.
 *
 * <ul>
 *   <li>{@code current} is c, the compartment at which the expression is evaluated (the source of a
 *       transition, the compartment an inflow enters, the compartment of an equation), or null;
 *       unindexed names are localized to it ({@code S} means "the sibling of the current
 *       compartment with status S").
 *   <li>{@code owner} is J, the concern the expression belongs to, or null; {@code N} in an owner's
 *       expression sums over the owner's attribute, the other attributes being fixed to those of
 *       {@code current}, except those of F, summed out for an inflow. Scenario formulas have no
 *       owner and must index their names.
 *   <li>{@code variableValues} is rho: it maps single-letter variables ({@code (k in species)}) to
 *       attribute values.
 *   <li>{@code summed} is F, the attributes summed out (empty except for an inflow).
 *   <li>{@code state} is n, the cardinalities of the compartments, and {@code t} is t, the time;
 *       the state is null (and t is 0) in a context passed to {@link RateCompiler}, whose compiled
 *       expressions receive them at each evaluation.
 *   <li>{@code groundModel} is the ground model whose parameters, compartments and attributes the
 *       expression names.
 * </ul>
 */
public final class Context {
    public final GroundModel groundModel;
    public final double t;
    public final double[] state;
    public final Compartment current;
    public final Concern owner;
    public final Map<String, String> variableValues;

    /**
     * Attributes summed out (F in rule B.1) when an unindexed cardinality name is localized to
     * {@code current}: for an inflow, the attributes with an entry value, so that {@code N} in a
     * birth rate is the whole population the newcomers are born from, whatever their entry value.
     */
    public final Set<String> summed;

    public Context(
            GroundModel groundModel,
            double t,
            double[] state,
            Compartment current,
            Concern owner,
            Map<String, String> variableValues) {
        this(groundModel, t, state, current, owner, variableValues, Collections.emptySet());
    }

    public Context(
            GroundModel groundModel,
            double t,
            double[] state,
            Compartment current,
            Concern owner,
            Map<String, String> variableValues,
            Set<String> summed) {
        this.groundModel = groundModel;
        this.t = t;
        this.state = state;
        this.current = current;
        this.owner = owner;
        this.variableValues = Collections.unmodifiableMap(new HashMap<>(variableValues));
        this.summed = Collections.unmodifiableSet(new HashSet<>(summed));
    }

    public Context bind(String variable, String value) {
        Map<String, String> variableValues = new HashMap<>(this.variableValues);
        variableValues.put(variable, value);
        return new Context(groundModel, t, state, current, owner, variableValues, summed);
    }

    public Context withOwner(Concern newOwner) {
        return new Context(groundModel, t, state, current, newOwner, variableValues, summed);
    }

    public Context withVariableValues(Map<String, String> newVariableValues) {
        return new Context(groundModel, t, state, current, owner, newVariableValues, summed);
    }
}
