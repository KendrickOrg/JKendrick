package jKendrick.dsl.semantics;

import jKendrick.dsl.ast.Ast;
import jKendrick.model.Attribute;
import jKendrick.model.Concern;
import jKendrick.model.Expression;
import java.util.ArrayList;
import java.util.List;

/**
 * Rule B.2 of the paper (Appendix B), for the clauses {@code connectionMatrix:} and {@code
 * topology:}. Either gives a matrix over the values of the attribute, in declaration order, and the
 * clause {@code transitionRate:} gives the rate that its entries multiply. A topology stands for
 * the adjacency matrix of a named graph, two-way unless {@code oneWay} is given.
 */
final class MatrixTransitions {
    private final Ast.KModel kmodel;

    /** The attribute of the concern, or null. */
    private final Attribute attribute;

    /** The prefix of the messages. */
    private final String where;

    /**
     * The transitions of the clause {@code connectionMatrix:} or {@code topology:}, in the order of
     * the rows: from a value to another, the {@code transitionRate:} times the entry of the matrix.
     * There are none without these clauses.
     *
     * @param attribute the attribute of the concern, or null
     * @param where the prefix of the messages
     */
    static List<Concern.LocalTransition> transitions(
            Ast.KModel kmodel, Attribute attribute, String where) {
        if (kmodel.connectionMatrix() == null && kmodel.topology() == null) {
            return List.of();
        }
        return new MatrixTransitions(kmodel, attribute, where).build();
    }

    private MatrixTransitions(Ast.KModel kmodel, Attribute attribute, String where) {
        this.kmodel = kmodel;
        this.attribute = attribute;
        this.where = where;
    }

    private List<Concern.LocalTransition> build() {
        double[][] matrix = matrix();
        checkHasTransitionRate();
        checkHasOneRowAndOneColumnPerValue(matrix);
        Expression transitionRate = ExpressionBuilder.expression(kmodel.transitionRate());
        List<Concern.LocalTransition> transitions = new ArrayList<>();
        for (int i = 0; i < matrix.length; i++) {
            for (int j = 0; j < matrix.length; j++) {
                if (matrix[i][j] != 0) {
                    transitions.add(
                            new Concern.LocalTransition(
                                    attribute.values().get(i),
                                    weighted(matrix[i][j], transitionRate),
                                    attribute.values().get(j)));
                }
            }
        }
        return transitions;
    }

    private static Expression weighted(double weight, Expression rate) {
        return weight == 1 ? rate : new Expression.Binary('*', new Expression.Number(weight), rate);
    }

    /** The connection matrix, or the adjacency matrix of the topology. */
    private double[][] matrix() {
        if (kmodel.topology() == null) {
            checkMatrixHasAttribute();
            return toArray(kmodel.connectionMatrix());
        }
        checkHasNoConnectionMatrix(kmodel.topology());
        checkTopologyHasAttribute(kmodel.topology());
        checkDirectionIsKnown(kmodel.topology());
        double[][] matrix = oneWayMatrix(kmodel.topology());
        if (!kmodel.topology().oneWay()) {
            addReverseEdges(matrix);
        }
        return matrix;
    }

    private static double[][] toArray(List<List<Double>> rows) {
        return rows.stream()
                .map(row -> row.stream().mapToDouble(Double::doubleValue).toArray())
                .toArray(double[][]::new);
    }

    /**
     * The adjacency matrix of the graph that {@code topology: #(kind [direction])} names over the
     * values of the attribute in declaration order, 1 to n, when it is one-way:
     *
     * <ul>
     *   <li>{@code ring}: 1 -> 2 -> ... -> n -> 1;
     *   <li>{@code line}: 1 -> 2 -> ... -> n;
     *   <li>{@code complete}: every pair.
     * </ul>
     */
    private double[][] oneWayMatrix(Ast.Topology topology) {
        int size = attribute.values().size();
        double[][] matrix = new double[size][size];
        switch (topology.kind()) {
            case "ring" -> {
                checkRingHasAtLeastTwoValues(topology);
                for (int i = 0; i < size; i++) {
                    matrix[i][(i + 1) % size] = 1;
                }
            }
            case "line" -> {
                for (int i = 0; i + 1 < size; i++) {
                    matrix[i][i + 1] = 1;
                }
            }
            case "complete" -> {
                for (int i = 0; i < size; i++) {
                    for (int j = 0; j < size; j++) {
                        if (i != j) {
                            matrix[i][j] = 1;
                        }
                    }
                }
            }
            default ->
                    throw new SemanticException(
                                    "%s: unknown topology '%s' (ring, line, complete)"
                                            .formatted(where, topology.kind()))
                            .at(topology);
        }
        return matrix;
    }

    private static void addReverseEdges(double[][] matrix) {
        for (int i = 0; i < matrix.length; i++) {
            for (int j = 0; j < matrix.length; j++) {
                if (matrix[i][j] == 1) {
                    matrix[j][i] = 1;
                }
            }
        }
    }

    private void checkHasNoConnectionMatrix(Ast.Topology topology) {
        if (kmodel.connectionMatrix() != null) {
            throw new SemanticException(
                            "%s: connectionMatrix and topology are exclusive".formatted(where))
                    .at(topology);
        }
    }

    private void checkTopologyHasAttribute(Ast.Topology topology) {
        if (attribute == null) {
            throw new SemanticException("%s: topology without attribute".formatted(where))
                    .at(topology);
        }
    }

    private void checkDirectionIsKnown(Ast.Topology topology) {
        if (topology.direction() != null
                && !topology.direction().equals("oneWay")
                && !topology.direction().equals("twoWay")) {
            throw new SemanticException(
                            "%s: topology direction must be oneWay or twoWay, not %s"
                                    .formatted(where, topology.direction()))
                    .at(topology);
        }
    }

    private void checkRingHasAtLeastTwoValues(Ast.Topology topology) {
        if (attribute.values().size() < 2) {
            throw new SemanticException("%s: a ring needs at least two values".formatted(where))
                    .at(topology);
        }
    }

    private void checkMatrixHasAttribute() {
        if (attribute == null) {
            throw new SemanticException("%s: connectionMatrix without attribute".formatted(where));
        }
    }

    private void checkHasTransitionRate() {
        if (kmodel.transitionRate() == null) {
            String clause = kmodel.topology() != null ? "topology" : "connectionMatrix";
            throw new SemanticException("%s: %s needs a transitionRate".formatted(where, clause));
        }
    }

    private void checkHasOneRowAndOneColumnPerValue(double[][] matrix) {
        int size = attribute.values().size();
        if (matrix.length != size) {
            throw new SemanticException(
                    "%s: connectionMatrix has %s rows for %s values"
                            .formatted(where, matrix.length, size));
        }
        for (int i = 0; i < size; i++) {
            if (matrix[i].length != size) {
                throw new SemanticException(
                        "%s: connectionMatrix row %s has %s entries for %s values"
                                .formatted(where, i + 1, matrix[i].length, size));
            }
        }
    }
}
