package jKendrick.dsl.semantics;

import jKendrick.model.IndexedName;
import jKendrick.model.ParameterValue;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Checks the last condition of rule B.4 of the paper (Appendix B): the formulas of the ground
 * model, the default formulas of the concerns included, do not depend on each other circularly.
 * Otherwise the evaluation of a formula would not terminate.
 */
final class FormulaCycleCheck {
    /** For each parameter given a formula, the parameters given a formula that it names. */
    private final Map<String, List<String>> dependencies;

    /** The prefix of the messages. */
    private final String where;

    /** The parameters being visited, each depending on the next. */
    private final List<String> path = new ArrayList<>();

    /** The parameters already found to be on no cycle. */
    private final Set<String> done = new HashSet<>();

    static void checkNoCycle(Map<String, ParameterValue> parameters, String where) {
        FormulaCycleCheck check = new FormulaCycleCheck(dependencies(parameters), where);
        for (String parameter : check.dependencies.keySet()) {
            check.visit(parameter);
        }
    }

    private FormulaCycleCheck(Map<String, List<String>> dependencies, String where) {
        this.dependencies = dependencies;
        this.where = where;
    }

    /** A formula that names its own parameter depends on itself, which is a cycle too. */
    private static Map<String, List<String>> dependencies(Map<String, ParameterValue> parameters) {
        Map<String, List<String>> dependencies = new LinkedHashMap<>();
        for (Map.Entry<String, ParameterValue> parameter : parameters.entrySet()) {
            if (!(parameter.getValue() instanceof ParameterValue.Formula formula)) {
                continue;
            }
            List<String> dependsOn = new ArrayList<>();
            for (IndexedName name : formula.expression().names()) {
                if (parameters.get(name.base()) instanceof ParameterValue.Formula
                        && !dependsOn.contains(name.base())) {
                    dependsOn.add(name.base());
                }
            }
            dependencies.put(parameter.getKey(), dependsOn);
        }
        return dependencies;
    }

    /** Visits the formulas that a parameter depends on, depth first. */
    private void visit(String parameter) {
        if (done.contains(parameter)) {
            return;
        }
        int start = path.indexOf(parameter);
        if (start >= 0) {
            List<String> cycle = new ArrayList<>(path.subList(start, path.size()));
            cycle.add(parameter);
            throw new SemanticException(
                    "%s: the formulas of %s depend on each other (%s)"
                            .formatted(
                                    where,
                                    String.join(", ", path.subList(start, path.size())),
                                    String.join(" -> ", cycle)));
        }
        path.add(parameter);
        for (String dependency : dependencies.get(parameter)) {
            visit(dependency);
        }
        path.remove(path.size() - 1);
        done.add(parameter);
    }
}
