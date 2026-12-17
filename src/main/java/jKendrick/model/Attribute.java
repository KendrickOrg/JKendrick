package jKendrick.model;

import java.util.List;

/**
 * An attribute of the population, e.g. {@code status} with values {@code S E I R}.
 *
 * <p>Its values are the compartments of the concern that declares it, the states of its automaton
 * (Definition 1 of the paper): every individual has exactly one of them at any time, and a
 * compartment may be empty.
 *
 * @param values the values, in the order of their declaration
 * @param entry the entry state of Definition 3 of the paper: the value of the individuals that the
 *     inflows of the other concerns bring, or null when the attribute is inherited (an inflow is
 *     then replicated over all the values)
 * @param inherited whether the attribute is declared {@code inherited}: the inherited default is
 *     then intended, and no warning is given
 */
public record Attribute(String name, List<String> values, String entry, boolean inherited) {
    public Attribute {
        values = List.copyOf(values);
    }

    public int indexOf(String value) {
        return values.indexOf(value);
    }

    @Override
    public String toString() {
        return name + " in " + values;
    }
}
