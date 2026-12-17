package jKendrick.dsl.semantics;

import jKendrick.model.Concern;
import jKendrick.model.Expression;
import jKendrick.model.IndexedName;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Checks the independence of a concern, rule B.2 of the paper (Appendix B). In the default
 * formulas, transition rates and equations of a concern, every sum ranges over the concern's own
 * attribute, and every name has for base one of its own parameters, one of its own values, {@code
 * N} or {@code t}. No name has an index token, since heterogeneities belong to scenarios. The check
 * is the condition under which a concern denotes a model whose expressions name only its own
 * compartments and parameters.
 */
final class IndependenceCheck {

    private IndependenceCheck() {}

    /** A concern's expressions may only name its own parameters and values, N and t. */
    static void checkIndependence(Concern concern, String where) {
        Set<String> allowed = new HashSet<>(concern.parameters);
        if (concern.attribute != null) {
            allowed.addAll(concern.attribute.values);
        }
        allowed.add("N");
        allowed.add("t");
        List<Expression> expressions = new ArrayList<>(concern.equations.values());
        expressions.addAll(concern.parameterFormulas.values());
        for (Concern.LocalTransition local : concern.transitions) {
            expressions.add(local.rate);
        }
        for (Expression expression : expressions) {
            for (String attribute : expression.summedAttributes()) {
                if (concern.attribute == null || !concern.attribute.name.equals(attribute)) {
                    throw new SemanticException(
                            ("%s sums over '%s', which is not its attribute: "
                                            + "a concern must not depend on another one")
                                    .formatted(where, attribute));
                }
            }
            for (IndexedName name : expression.names()) {
                if (!allowed.contains(name.base())) {
                    throw new SemanticException(
                            ("%s uses '%s', which it does not declare: "
                                            + "a concern must not depend on another one")
                                    .formatted(where, name.base()));
                }
                if (name.hasIndices()) {
                    throw new SemanticException(
                            "%s uses the indexed name '%s': heterogeneities belong to scenarios"
                                    .formatted(where, name));
                }
            }
        }
    }
}
