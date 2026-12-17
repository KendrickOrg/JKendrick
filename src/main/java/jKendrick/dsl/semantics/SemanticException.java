package jKendrick.dsl.semantics;

import jKendrick.dsl.ast.Ast;

/**
 * A script that parses but does not denote a model: unknown names, wrong shapes, dependencies
 * between concerns...
 */
public final class SemanticException extends RuntimeException {
    public SemanticException(String message) {
        super(message);
    }

    /** The same error, located at the node, unless the message is already located. */
    public SemanticException at(Ast.Node node) {
        if (getMessage().contains("(line ")) {
            return this;
        }
        Ast.Position position = node.position();
        return new SemanticException(
                "%s (line %s, column %s)"
                        .formatted(getMessage(), position.line(), position.column()));
    }
}
