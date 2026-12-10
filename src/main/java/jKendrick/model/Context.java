package jKendrick.model;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Where an expression is evaluated: the ground model and its current state, the compartment the
 * expression is localised to (if any), the concern that owns the expression (if any) and the values
 * of the bound index variables.
 *
 * <ul>
 *   <li>{@code current} is the compartment whose equation or outgoing transition is being
 *       evaluated; unindexed names are localised to it ({@code S} means "the sibling of the current
 *       compartment with status S").
 *   <li>{@code owner} is the concern the expression belongs to; {@code N} in an owner's expression
 *       sums over the owner's attribute, the other attributes being those of {@code current}.
 *       Scenario formulas have no owner and must index their names.
 *   <li>{@code env} maps single-letter variables ({@code (k in species)}) to attribute values.
 * </ul>
 */
public final class Context {
    public final GroundModel ground;
    public final double t;
    public final double[] state;
    public final Compartment current;
    public final Concern owner;
    public final Map<String, String> env;

    /**
     * Attributes left free (summed over) when an unindexed cardinality name is localised to {@code
     * current}: for an inflow, the attributes with an entry value, so that {@code N} in a birth
     * rate is the whole population the newcomers are born from, whatever their entry value.
     */
    public final Set<String> free;

    public Context(
            GroundModel ground,
            double t,
            double[] state,
            Compartment current,
            Concern owner,
            Map<String, String> env) {
        this(ground, t, state, current, owner, env, Collections.emptySet());
    }

    public Context(
            GroundModel ground,
            double t,
            double[] state,
            Compartment current,
            Concern owner,
            Map<String, String> env,
            Set<String> free) {
        this.ground = ground;
        this.t = t;
        this.state = state;
        this.current = current;
        this.owner = owner;
        this.env = Collections.unmodifiableMap(new HashMap<>(env));
        this.free = Collections.unmodifiableSet(new HashSet<>(free));
    }

    public Context bind(String variable, String value) {
        Map<String, String> variableValues = new HashMap<>(env);
        variableValues.put(variable, value);
        return new Context(ground, t, state, current, owner, variableValues, free);
    }

    public Context withOwner(Concern newOwner) {
        return new Context(ground, t, state, current, newOwner, env, free);
    }

    public Context withEnv(Map<String, String> newVariableValues) {
        return new Context(ground, t, state, current, owner, newVariableValues, free);
    }
}
