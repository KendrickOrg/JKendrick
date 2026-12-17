package jKendrick.model;

import java.util.List;

/**
 * A name of an expression: a base and its index tokens (rule B.1 of the paper, Appendix B). The
 * name {@code I_ip_free} has base {@code I} and tokens {@code ip} and {@code free}. What a token
 * denotes (an attribute, a value or a run of variables) depends on the ground model, so {@link
 * Evaluator} decides it.
 */
public record IndexedName(String base, List<String> indices) {
    public IndexedName {
        indices = List.copyOf(indices);
    }

    public boolean hasIndices() {
        return !indices.isEmpty();
    }

    /** The name with its underscores, except trailing ones, which the split drops. */
    @Override
    public String toString() {
        StringBuilder text = new StringBuilder(base);
        for (String index : indices) {
            text.append('_').append(index);
        }
        return text.toString();
    }
}
