package jKendrick.dsl.semantics;

import jKendrick.dsl.ast.Ast;
import jKendrick.model.Attribute;
import jKendrick.model.Compartment;
import jKendrick.model.ComposedModel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Rule B.4 of the paper (Appendix B), for the compartments: an assignment to a value of an
 * attribute sets initial sizes. Its index tokens are attribute names, which are the dimensions of
 * the array, or values, which fix their attribute. The array must have the shape of the dimensions.
 * The number at each position is spread evenly over the compartments that the position designates,
 * replacing their previous value. An assignment that neither fixes nor indexes an attribute with an
 * entry value is spread over that attribute's values, with a warning unless every size it gives is
 * zero. Compartments never assigned start at zero.
 *
 * <p>{@link ScenarioBuilder} also checks the shape of the table of a parameter with {@link
 * #checkShape}.
 */
final class InitialStateBuilder {
    private final ComposedModel composed;
    private final String where;
    private final double[] state;

    /**
     * Initial sizes spread over the values of an attribute that has an entry value (see
     * assignCompartment).
     */
    private final List<String> warnings = new ArrayList<>();

    /** {@code where} is the prefix of the messages, {@code Scenario <name>}. */
    InitialStateBuilder(ComposedModel composed, String where) {
        this.composed = composed;
        this.where = where;
        this.state = new double[composed.compartments.size()];
    }

    /** The initial state: one size per compartment, in the order of the composition. */
    double[] state() {
        return state;
    }

    /** One warning per assignment spread over an attribute with an entry value, in order. */
    List<String> warnings() {
        return warnings;
    }

    /** Applies one assignment to a value: its sizes replace those of the compartments it covers. */
    void assignCompartment(Ast.ValueAssignment assignment) {
        Attribute own = composed.attributeOfValue(assignment.target.base);
        Map<String, String> fixed = new LinkedHashMap<>();
        fixed.put(own.name, assignment.target.base);
        List<Attribute> dimensions = new ArrayList<>();
        for (String token : assignment.target.indices) {
            Attribute byName = composed.attribute(token);
            Attribute byValue = composed.attributeOfValue(token);
            if (byName != null) {
                if (fixed.containsKey(token) || dimensions.contains(byName)) {
                    throw new SemanticException(
                            "%s: %s mentions %s twice".formatted(where, assignment.target, token));
                }
                dimensions.add(byName);
            } else if (byValue != null) {
                if (fixed.containsKey(byValue.name) || dimensions.contains(byValue)) {
                    throw new SemanticException(
                            "%s: %s mentions %s twice"
                                    .formatted(where, assignment.target, byValue.name));
                }
                fixed.put(byValue.name, token);
            } else {
                throw new SemanticException(
                        ("%s: %s: '%s' is neither an attribute nor a value "
                                        + "(variables are not allowed "
                                        + "in compartment assignments)")
                                .formatted(where, assignment.target, token));
            }
        }
        checkShape(assignment.value, dimensions, 0, assignment.target.toString());
        // an initial size that neither fixes nor indexes an attribute with an entry value is
        // spread over all its values, newcomers' value included or not: the concern says its
        // states are acquired, so warn
        for (Attribute attribute : composed.attributes) {
            if (attribute.entry != null
                    && !fixed.containsKey(attribute.name)
                    && !dimensions.contains(attribute)
                    && nonzero(assignment.value)) {
                warnings.add(
                        ("%s: %s is spread evenly over the values of %s, "
                                        + "whose states are acquired (entry value %s): "
                                        + "index it with %s or with %s "
                                        + "to say where the initial population is")
                                .formatted(
                                        where,
                                        assignment.target,
                                        attribute.name,
                                        attribute.entry,
                                        attribute.entry,
                                        attribute.name));
            }
        }
        spread(assignment.value, dimensions, 0, fixed, assignment.target.toString());
    }

    private static boolean nonzero(Ast.NumberArray value) {
        if (value.isScalar()) {
            return value.scalar != 0;
        }
        for (Ast.NumberArray element : value.elements) {
            if (nonzero(element)) {
                return true;
            }
        }
        return false;
    }

    private void spread(
            Ast.NumberArray value,
            List<Attribute> dimensions,
            int depth,
            Map<String, String> constraints,
            String target) {
        if (depth < dimensions.size()) {
            Attribute dimension = dimensions.get(depth);
            for (int i = 0; i < dimension.values.size(); i++) {
                Map<String, String> narrowed = new LinkedHashMap<>(constraints);
                narrowed.put(dimension.name, dimension.values.get(i));
                spread(value.elements.get(i), dimensions, depth + 1, narrowed, target);
            }
            return;
        }
        List<Compartment> designated = composed.matching(constraints);
        if (designated.isEmpty()) {
            throw new SemanticException(
                    "%s: %s designates no compartment".formatted(where, target));
        }
        double each = value.scalar / designated.size();
        for (Compartment compartment : designated) {
            state[composed.indexOf(compartment)] = each;
        }
    }

    /**
     * Checks that {@code value} has one nesting level per domain from {@code depth} on, with one
     * entry per value of the domain's attribute; {@code target} names the assignment in the
     * messages. Used for initial sizes and for the tables of parameters.
     */
    void checkShape(Ast.NumberArray value, List<Attribute> domains, int depth, String target) {
        if (depth == domains.size()) {
            if (!value.isScalar()) {
                throw new SemanticException(
                        "%s: %s: too many nesting levels for its indices".formatted(where, target));
            }
            return;
        }
        Attribute domain = domains.get(depth);
        if (value.isScalar()) {
            throw new SemanticException(
                    "%s: %s: expected %s values for %s"
                            .formatted(where, target, domain.values.size(), domain.name));
        }
        if (value.elements.size() != domain.values.size()) {
            throw new SemanticException(
                    "%s: %s: %s values given for the %s values of %s"
                            .formatted(
                                    where,
                                    target,
                                    value.elements.size(),
                                    domain.values.size(),
                                    domain.name));
        }
        for (Ast.NumberArray element : value.elements) {
            checkShape(element, domains, depth + 1, target);
        }
    }
}
