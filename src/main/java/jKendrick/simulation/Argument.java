package jKendrick.simulation;

import jKendrick.model.IndexedName;
import java.util.List;
import java.util.Optional;

/** The value of an argument of a {@code Simulation} or {@code Visualization} entity. */
public sealed interface Argument {

    /** A number, as in {@code to: 1500}. */
    record Number(double value) implements Argument {}

    /** A text between quotes, as in {@code solver: 'gillespie'}. */
    record Text(String value) implements Argument {}

    /**
     * A name, as in {@code data: #(I_species)}. Both components are kept because the split drops
     * the trailing underscores: {@code S_} has the base {@code S} and no index token.
     *
     * @param text the name as written in the script
     * @param indexedName the name split into its base and its index tokens
     */
    record Name(String text, IndexedName indexedName) implements Argument {}

    /** An array, as in {@code legends: #('humans' 'birds')}. */
    record Array(List<Argument> elements) implements Argument {
        public Array {
            elements = List.copyOf(elements);
        }
    }

    /**
     * The string that the argument gives where one is expected: a text or a name gives one, a
     * number or an array does not.
     */
    default Optional<String> asString() {
        return switch (this) {
            case Text text -> Optional.of(text.value());
            case Name name -> Optional.of(name.text());
            case Number _, Array _ -> Optional.empty();
        };
    }
}
