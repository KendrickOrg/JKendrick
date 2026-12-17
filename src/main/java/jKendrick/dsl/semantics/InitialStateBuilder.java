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
     * warnIfSpreadOverAcquiredStates).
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
        Attribute own = composed.attributeOfValue(assignment.target().base());
        Map<String, String> fixed = new LinkedHashMap<>();
        fixed.put(own.name(), assignment.target().base());
        List<Attribute> dimensions = new ArrayList<>();
        for (String token : assignment.target().indices()) {
            Attribute mentioned = mentionedAttribute(token, assignment);
            checkIsMentionedOnce(mentioned, fixed, dimensions, assignment);
            if (token.equals(mentioned.name())) {
                dimensions.add(mentioned);
            } else {
                fixed.put(mentioned.name(), token);
            }
        }
        checkShape(assignment.value(), dimensions, 0, assignment.target().toString());
        warnIfSpreadOverAcquiredStates(assignment, fixed, dimensions);
        spread(assignment.value(), dimensions, 0, fixed, assignment.target().toString());
    }

    /** The attribute that a token names or whose value it is. */
    private Attribute mentionedAttribute(String token, Ast.ValueAssignment assignment) {
        Attribute named = composed.attribute(token);
        Attribute mentioned = named != null ? named : composed.attributeOfValue(token);
        if (mentioned == null) {
            throw new SemanticException(
                    ("%s: %s: '%s' is neither an attribute nor a value "
                                    + "(variables are not allowed "
                                    + "in compartment assignments)")
                            .formatted(where, assignment.target(), token));
        }
        return mentioned;
    }

    /** An attribute is mentioned once: fixed by one of its values, or a dimension of the array. */
    private void checkIsMentionedOnce(
            Attribute mentioned,
            Map<String, String> fixed,
            List<Attribute> dimensions,
            Ast.ValueAssignment assignment) {
        if (fixed.containsKey(mentioned.name()) || dimensions.contains(mentioned)) {
            throw new SemanticException(
                    "%s: %s mentions %s twice"
                            .formatted(where, assignment.target(), mentioned.name()));
        }
    }

    /**
     * An initial size that neither fixes nor indexes an attribute with an entry value is spread
     * over all its values, newcomers' value included or not: the concern says its states are
     * acquired, so warn.
     */
    private void warnIfSpreadOverAcquiredStates(
            Ast.ValueAssignment assignment, Map<String, String> fixed, List<Attribute> dimensions) {
        for (Attribute attribute : composed.attributes) {
            if (attribute.entry() != null
                    && !fixed.containsKey(attribute.name())
                    && !dimensions.contains(attribute)
                    && nonzero(assignment.value())) {
                warnings.add(
                        ("%s: %s is spread evenly over the values of %s, "
                                        + "whose states are acquired (entry value %s): "
                                        + "index it with %s or with %s "
                                        + "to say where the initial population is")
                                .formatted(
                                        where,
                                        assignment.target(),
                                        attribute.name(),
                                        attribute.entry(),
                                        attribute.entry(),
                                        attribute.name()));
            }
        }
    }

    private static boolean nonzero(Ast.NumberArray value) {
        return switch (value) {
            case Ast.NumberArray.Scalar size -> size.value() != 0;
            case Ast.NumberArray.Nested array ->
                    array.elements().stream().anyMatch(InitialStateBuilder::nonzero);
        };
    }

    /**
     * Spreads sizes whose shape is checked: an array has one element per value of its dimension.
     */
    private void spread(
            Ast.NumberArray value,
            List<Attribute> dimensions,
            int depth,
            Map<String, String> constraints,
            String target) {
        switch (value) {
            case Ast.NumberArray.Nested array -> {
                Attribute dimension = dimensions.get(depth);
                for (int i = 0; i < dimension.values().size(); i++) {
                    Map<String, String> narrowed = new LinkedHashMap<>(constraints);
                    narrowed.put(dimension.name(), dimension.values().get(i));
                    spread(array.elements().get(i), dimensions, depth + 1, narrowed, target);
                }
            }
            case Ast.NumberArray.Scalar size -> {
                List<Compartment> designated = composed.matching(constraints);
                checkDesignatesACompartment(designated, target);
                double each = size.value() / designated.size();
                for (Compartment compartment : designated) {
                    state[composed.indexOf(compartment)] = each;
                }
            }
        }
    }

    private void checkDesignatesACompartment(List<Compartment> designated, String target) {
        if (designated.isEmpty()) {
            throw new SemanticException(
                    "%s: %s designates no compartment".formatted(where, target));
        }
    }

    /**
     * Checks that {@code value} has one nesting level per domain from {@code depth} on, with one
     * entry per value of the domain's attribute; {@code target} names the assignment in the
     * messages. Used for initial sizes and for the tables of parameters.
     */
    void checkShape(Ast.NumberArray value, List<Attribute> domains, int depth, String target) {
        if (depth == domains.size()) {
            if (value instanceof Ast.NumberArray.Nested) {
                throw new SemanticException(
                        "%s: %s: too many nesting levels for its indices".formatted(where, target));
            }
            return;
        }
        Attribute domain = domains.get(depth);
        if (!(value instanceof Ast.NumberArray.Nested array)) {
            throw new SemanticException(
                    "%s: %s: expected %s values for %s"
                            .formatted(where, target, domain.values().size(), domain.name()));
        }
        if (array.elements().size() != domain.values().size()) {
            throw new SemanticException(
                    "%s: %s: %s values given for the %s values of %s"
                            .formatted(
                                    where,
                                    target,
                                    array.elements().size(),
                                    domain.values().size(),
                                    domain.name()));
        }
        for (Ast.NumberArray element : array.elements()) {
            checkShape(element, domains, depth + 1, target);
        }
    }
}
