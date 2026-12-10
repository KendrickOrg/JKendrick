package jKendrick.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The composition of concerns by the tensor sum.
 *
 * <p>The state space is the Cartesian product of the concerns' attribute values (the compartments),
 * ordered lexicographically with the concerns in composition order, as in the pseudo-commutativity
 * proof of the tensor sum. The transitions of the composed automaton are those of each concern,
 * replicated for every combination of the other concerns' states ({@link #transitions()}); their
 * rates keep the concern's expression, which becomes a functional rate once the scenario gives it
 * heterogeneous values.
 */
public final class ComposedModel {
    public final String name;
    public final List<Concern> concerns;
    public final List<Attribute> attributes;
    public final List<Compartment> compartments;

    /** Warnings about the composition that are not errors: see {@link #inflowWarnings()}. */
    public final List<String> warnings;

    private final Map<Compartment, Integer> index = new HashMap<>();
    private final Map<String, Attribute> attributeByName = new LinkedHashMap<>();
    private final Map<String, Attribute> attributeByValue = new HashMap<>();
    private final Map<String, Concern> concernByAttribute = new HashMap<>();
    private final Map<String, Concern> concernByParameter = new HashMap<>();

    public ComposedModel(String name, List<Concern> concerns) {
        this.name = name;
        this.concerns = Collections.unmodifiableList(new ArrayList<>(concerns));
        List<Attribute> concernAttributes = new ArrayList<>();
        // One namespace: an attribute name, an attribute value and a parameter name are distinct
        // from each other across all the concerns, and from the reserved N and t. Otherwise a name
        // of one concern would capture, in the expressions of another, a name that the other owns
        // (a parameter I of a concern would be read where SEIRS writes beta*I/N), which the
        // independence of concerns forbids.
        Map<String, String> declared = new HashMap<>();
        declared.put("N", "the reserved name N (the population)");
        declared.put("t", "the reserved name t (the time)");
        for (Concern concern : concerns) {
            if (concern.attribute != null) {
                if (attributeByName.containsKey(concern.attribute.name)) {
                    throw new IllegalArgumentException(
                            "attribute " + concern.attribute.name + " is declared by two concerns");
                }
                declare(declared, concern.attribute.name, "the attribute of " + concern.name);
                concernAttributes.add(concern.attribute);
                attributeByName.put(concern.attribute.name, concern.attribute);
                concernByAttribute.put(concern.attribute.name, concern);
                for (String value : concern.attribute.values) {
                    if (attributeByValue.containsKey(value)) {
                        throw new IllegalArgumentException(
                                "value "
                                        + value
                                        + " belongs to attributes "
                                        + attributeByValue.get(value).name
                                        + " and "
                                        + concern.attribute.name);
                    }
                    declare(
                            declared,
                            value,
                            "a value of the attribute "
                                    + concern.attribute.name
                                    + " of "
                                    + concern.name);
                    attributeByValue.put(value, concern.attribute);
                }
            }
            for (String parameter : concern.parameters) {
                Concern other = concernByParameter.putIfAbsent(parameter, concern);
                if (other != null) {
                    throw new IllegalArgumentException(
                            "parameter "
                                    + parameter
                                    + " is declared by both "
                                    + other.name
                                    + " and "
                                    + concern.name
                                    + ": a parameter belongs to one concern; bind the two to the"
                                    + " same value in the scenario");
                }
                declare(declared, parameter, "a parameter of " + concern.name);
            }
        }
        this.attributes = Collections.unmodifiableList(concernAttributes);
        List<Compartment> allCompartments = new ArrayList<>();
        product(0, new LinkedHashMap<>(), allCompartments);
        this.compartments = Collections.unmodifiableList(allCompartments);
        for (int i = 0; i < allCompartments.size(); i++) {
            index.put(allCompartments.get(i), i);
        }
        this.warnings = Collections.unmodifiableList(inflowWarnings());
    }

    /**
     * One warning per concern with an inflow (a birth from the outside) and per other concern whose
     * attribute is neither inherited nor given an entry value: the inflow would then be replicated
     * over the values of that attribute, which is right for species or zones and wrong for a status
     * acquired during life. A concern that declares its attribute {@code inherited}, or gives it
     * {@code entry:}, is silent.
     */
    private List<String> inflowWarnings() {
        List<String> result = new ArrayList<>();
        for (Concern concern : concerns) {
            if (concern.attribute == null) {
                continue;
            }
            List<String> inflows = new ArrayList<>();
            for (Concern.LocalTransition local : concern.transitions) {
                if (local.isBirth()) {
                    inflows.add(local.toString());
                }
            }
            if (inflows.isEmpty()) {
                continue;
            }
            for (Concern other : concerns) {
                if (other == concern || other.attribute == null) {
                    continue;
                }
                if (other.attribute.entry != null || other.attribute.inherited) {
                    continue;
                }
                result.add(
                        "the inflows of "
                                + concern.name
                                + " ("
                                + String.join(", ", inflows)
                                + ") are replicated over the values of "
                                + other.attribute.name
                                + ", which "
                                + other.name
                                + " declares neither inherited nor with an entry value:"
                                + " declare inherited in "
                                + other.name
                                + " if its values are inherited, or entry: #(value) in "
                                + other.name
                                + " if they are"
                                + " acquired during life");
            }
        }
        return result;
    }

    /**
     * Registers a declared name, rejecting one already declared in another category or by another
     * concern.
     */
    private static void declare(Map<String, String> declared, String name, String what) {
        String before = declared.putIfAbsent(name, what);
        if (before != null) {
            throw new IllegalArgumentException(
                    "name "
                            + name
                            + " is "
                            + what
                            + " and "
                            + before
                            + ": a name belongs to one concern and one category (attribute, value"
                            + " or parameter), and N and t are reserved");
        }
    }

    private void product(int depth, Map<String, String> current, List<Compartment> out) {
        if (depth == attributes.size()) {
            out.add(new Compartment(current));
            return;
        }
        Attribute attribute = attributes.get(depth);
        for (String value : attribute.values) {
            current.put(attribute.name, value);
            product(depth + 1, current, out);
        }
        current.remove(attribute.name);
    }

    public int indexOf(Compartment c) {
        Integer position = index.get(c);
        if (position == null) {
            throw new IllegalArgumentException("unknown compartment " + c);
        }
        return position;
    }

    public Attribute attribute(String name) {
        return attributeByName.get(name);
    }

    /** The attribute one of whose values is {@code value}, or null. */
    public Attribute attributeOfValue(String value) {
        return attributeByValue.get(value);
    }

    public Concern concernOfAttribute(String attribute) {
        return concernByAttribute.get(attribute);
    }

    /** The concern declaring the parameter, or null when no concern declares it. */
    public Concern concernOfParameter(String parameter) {
        return concernByParameter.get(parameter);
    }

    public boolean isParameter(String name) {
        return concernByParameter.containsKey(name);
    }

    /** The compartments whose values agree with {@code constraints} (attribute -> value). */
    public List<Compartment> matching(Map<String, String> constraints) {
        List<Compartment> result = new ArrayList<>();
        outer:
        for (Compartment c : compartments) {
            for (Map.Entry<String, String> constraint : constraints.entrySet()) {
                if (!constraint.getValue().equals(c.get(constraint.getKey()))) {
                    continue outer;
                }
            }
            result.add(c);
        }
        return result;
    }

    /**
     * The transitions of the composed automaton: every local transition of a concern, for every
     * compartment whose value of the concern's attribute is the transition's source.
     */
    public List<Transition> transitions() {
        List<Transition> result = new ArrayList<>();
        for (Concern concern : concerns) {
            if (concern.attribute == null) {
                continue;
            }
            for (Concern.LocalTransition local : concern.transitions) {
                String attributeName = concern.attribute.name;
                for (Compartment c : compartments) {
                    if (local.isBirth()) {
                        if (local.target.equals(c.get(attributeName))
                                && isEntry(c, attributeName)) {
                            result.add(new Transition(concern, local, null, c));
                        }
                    } else if (local.source.equals(c.get(attributeName))) {
                        result.add(
                                new Transition(
                                        concern,
                                        local,
                                        c,
                                        local.isDeath()
                                                ? null
                                                : c.with(attributeName, local.target)));
                    }
                }
            }
        }
        return result;
    }

    /**
     * Whether {@code c} may receive an inflow of the concern owning attribute {@code own}: for
     * every other attribute with an entry value, {@code c} has that value. Attributes without an
     * entry value are inherited and the inflow is replicated over their values.
     */
    boolean isEntry(Compartment c, String own) {
        for (Attribute attribute : attributes) {
            if (!attribute.name.equals(own)
                    && attribute.entry != null
                    && !attribute.entry.equals(c.get(attribute.name))) {
                return false;
            }
        }
        return true;
    }

    /** The names of the attributes with an entry value, other than {@code own}. */
    public Set<String> entryAttributes(String own) {
        Set<String> names = new java.util.LinkedHashSet<>();
        for (Attribute attribute : attributes) {
            if (!attribute.name.equals(own) && attribute.entry != null) {
                names.add(attribute.name);
            }
        }
        return names;
    }

    /**
     * A transition of the composed model, between two compartments differing on one attribute, or
     * between a compartment and the outside (birth: {@code source} null, absolute rate; death:
     * {@code target} null).
     */
    public static final class Transition {
        public final Concern concern;
        public final Concern.LocalTransition local;
        public final Compartment source;
        public final Compartment target;

        Transition(
                Concern concern,
                Concern.LocalTransition local,
                Compartment source,
                Compartment target) {
            this.concern = concern;
            this.local = local;
            this.source = source;
            this.target = target;
        }

        public boolean isBirth() {
            return source == null;
        }

        public boolean isDeath() {
            return target == null;
        }

        /** The compartment the rate is evaluated at: the source, or the target for a birth. */
        public Compartment site() {
            return source != null ? source : target;
        }

        @Override
        public String toString() {
            return (source == null ? "outside" : source.toString())
                    + " --> "
                    + (target == null ? "outside" : target.toString())
                    + " ("
                    + concern.name
                    + ")";
        }
    }
}
