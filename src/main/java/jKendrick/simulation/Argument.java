package jKendrick.simulation;

import jKendrick.model.IndexedName;
import java.util.List;

/** The value of an argument of a {@code Simulation} or {@code Visualization} entity. */
public sealed interface Argument {

    /** A number, as in {@code to: 1500}. */
    record Number(double value) implements Argument {}

    /** A text between quotes, as in {@code solver: 'gillespie'}. */
    record Text(String value) implements Argument {}

    /**
     * A name, as in {@code data: #(I_species)}.
     *
     * @param text the name as written in the script
     * @param name the same name, split into its base and its index tokens
     */
    record Name(String text, IndexedName name) implements Argument {}

    /** An array, as in {@code legends: #('humans' 'birds')}. */
    record Array(List<Argument> elements) implements Argument {
        public Array {
            elements = List.copyOf(elements);
        }
    }

    /** The characters of a text or of a name, or null for a number or an array. */
    default String characters() {
        return switch (this) {
            case Text text -> text.value();
            case Name name -> name.text();
            case Number _, Array _ -> null;
        };
    }
}
