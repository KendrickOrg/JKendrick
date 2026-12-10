package jKendrick.dsl.semantics;

import jKendrick.dsl.ast.Ast;
import jKendrick.model.ComposedModel;
import jKendrick.model.Concern;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Rule B.3 of the paper (Appendix B): the {@code Composition} denotes the combination of its
 * concerns, a {@link ComposedModel}. A script has exactly one Composition, and each concern appears
 * in it at most once. A {@code renaming:} clause maps names that the concern declares to the names
 * they take in this composition; it cannot rename a name that the concern does not declare, or
 * rename to {@code N} or {@code t}. The namespace rule is checked by {@link ComposedModel}, and its
 * error is reported as an error of the Composition.
 */
final class CompositionBuilder {

    private CompositionBuilder() {}

    /** The Composition of a script, which must have exactly one. */
    static Ast.Composition composition(Ast.Script script) {
        List<Ast.Composition> compositions = script.entitiesOf(Ast.Composition.class);
        if (compositions.size() != 1) {
            throw new SemanticException(
                    "a script must contain exactly one Composition, found %s"
                            .formatted(compositions.size()));
        }
        return compositions.get(0);
    }

    /**
     * The ComposedModel of the concerns that the Composition names, taken from {@code concerns} by
     * KModel name, each renamed by its {@code renaming:} clause.
     */
    static ComposedModel compose(Ast.Composition composition, Map<String, Concern> concerns) {
        List<Concern> members = new ArrayList<>();
        Set<String> composedNames = new HashSet<>();
        for (int i = 0; i < composition.models.size(); i++) {
            String name = composition.models.get(i);
            Concern concern = concerns.get(name);
            if (concern == null) {
                throw new SemanticException(
                                "Composition %s: unknown KModel '%s'"
                                        .formatted(composition.name, name))
                        .at(composition);
            }
            if (!composedNames.add(name)) {
                throw new SemanticException(
                                "Composition %s: %s is composed twice"
                                        .formatted(composition.name, name))
                        .at(composition);
            }
            // renaming: the concern is composed under other names for some of the names it declares
            Map<String, String> renaming = composition.renamings.get(i);
            Set<String> declared = concern.declaredNames();
            for (Map.Entry<String, String> pair : renaming.entrySet()) {
                if (!declared.contains(pair.getKey())) {
                    throw new SemanticException(
                                    ("Composition %s: %s declares no '%s' to rename "
                                                    + "(its names are %s)")
                                            .formatted(
                                                    composition.name,
                                                    name,
                                                    pair.getKey(),
                                                    declared))
                            .at(composition);
                }
                if (pair.getValue().equals("N") || pair.getValue().equals("t")) {
                    throw new SemanticException(
                                    "Composition %s: '%s' cannot be renamed to the reserved name %s"
                                            .formatted(
                                                    composition.name,
                                                    pair.getKey(),
                                                    pair.getValue()))
                            .at(composition);
                }
            }
            members.add(concern.renamed(renaming));
        }
        ComposedModel composed;
        try {
            composed = new ComposedModel(composition.name, members);
        } catch (IllegalArgumentException e) {
            throw new SemanticException(
                            "Composition %s: %s".formatted(composition.name, e.getMessage()))
                    .at(composition);
        }
        return composed;
    }
}
