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
        checkHasOneComposition(compositions);
        return compositions.get(0);
    }

    private static void checkHasOneComposition(List<Ast.Composition> compositions) {
        if (compositions.size() != 1) {
            throw new SemanticException(
                    "a script must contain exactly one Composition, found %s"
                            .formatted(compositions.size()));
        }
    }

    /**
     * The ComposedModel of the concerns that the Composition names, taken from {@code concerns} by
     * KModel name, each renamed by its {@code renaming:} clause.
     */
    static ComposedModel compose(Ast.Composition composition, Map<String, Concern> concerns) {
        List<Concern> members = new ArrayList<>();
        Set<String> composedNames = new HashSet<>();
        for (Ast.ModelRef modelRef : composition.models()) {
            String name = modelRef.model();
            checkIsAKnownConcern(name, concerns, composition);
            checkIsComposedOnce(name, composedNames, composition);
            composedNames.add(name);
            Concern concern = concerns.get(name);
            for (Map.Entry<String, String> pair : modelRef.renaming().entrySet()) {
                checkIsADeclaredName(pair.getKey(), concern, composition);
                checkIsNotAReservedName(pair.getValue(), pair.getKey(), composition);
            }
            members.add(concern.renamed(modelRef.renaming()));
        }
        try {
            return new ComposedModel(composition.name(), members);
        } catch (IllegalArgumentException e) {
            throw new SemanticException(
                            "Composition %s: %s".formatted(composition.name(), e.getMessage()))
                    .at(composition);
        }
    }

    private static void checkIsAKnownConcern(
            String name, Map<String, Concern> concerns, Ast.Composition composition) {
        if (!concerns.containsKey(name)) {
            throw new SemanticException(
                            "Composition %s: unknown KModel '%s'"
                                    .formatted(composition.name(), name))
                    .at(composition);
        }
    }

    private static void checkIsComposedOnce(
            String name, Set<String> composedNames, Ast.Composition composition) {
        if (composedNames.contains(name)) {
            throw new SemanticException(
                            "Composition %s: %s is composed twice"
                                    .formatted(composition.name(), name))
                    .at(composition);
        }
    }

    private static void checkIsADeclaredName(
            String renamed, Concern concern, Ast.Composition composition) {
        Set<String> declared = concern.declaredNames();
        if (!declared.contains(renamed)) {
            throw new SemanticException(
                            ("Composition %s: %s declares no '%s' to rename "
                                            + "(its names are %s)")
                                    .formatted(
                                            composition.name(), concern.name(), renamed, declared))
                    .at(composition);
        }
    }

    private static void checkIsNotAReservedName(
            String newName, String renamed, Ast.Composition composition) {
        if (newName.equals("N") || newName.equals("t")) {
            throw new SemanticException(
                            "Composition %s: '%s' cannot be renamed to the reserved name %s"
                                    .formatted(composition.name(), renamed, newName))
                    .at(composition);
        }
    }
}
