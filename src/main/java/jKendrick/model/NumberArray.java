package jKendrick.model;

import java.util.List;

/**
 * The numbers of a table ({@link ParameterValue.Table}): a scalar, or an array whose elements are
 * themselves scalars or arrays. The table has one level of nesting per index.
 */
public sealed interface NumberArray {

    /** A single number. */
    record Scalar(double value) implements NumberArray {}

    /** An array, with one element per value of the attribute that indexes it. */
    record Nested(List<NumberArray> elements) implements NumberArray {
        public Nested {
            elements = List.copyOf(elements);
        }
    }
}
