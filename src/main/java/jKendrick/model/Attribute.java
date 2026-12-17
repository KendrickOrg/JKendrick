package jKendrick.model;

import java.util.List;

/**
 * An attribute of the population, e.g. {@code status} with values {@code S E I R}.
 *
 * <p>In the mathematical meta-model an attribute is an equivalence relation on the population
 * ("having the same value of this attribute"); its values name the equivalence classes, i.e. the
 * states of the concern's automaton.
 *
 * @param entry the value taken by individuals entering the population (births, immigration), or
 *     null when the attribute is inherited: an inflow is then replicated over all the values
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
