package jKendrick.dsl.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jKendrick.dsl.ast.Ast;
import jKendrick.dsl.ast.Ast.NumberArray.Nested;
import jKendrick.dsl.ast.Ast.NumberArray.Scalar;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Parses the scripts of the four models of the paper and checks the shape of the resulting AST. The
 * scripts are copies of {@code kendrick models/Model*.st} in the artifacts repository
 * (KendrickOrg/Kendrick-separation-of-concerns-artifacts).
 */
class KendrickParserFacadeTest {

    private static Ast.Script model(int number) throws IOException {
        String path = "/models/Model" + number + ".kendrick";
        try (InputStream stream = KendrickParserFacadeTest.class.getResourceAsStream(path)) {
            assertNotNull(stream, "missing test resource " + path);
            return KendrickParserFacade.parse(
                    new String(stream.readAllBytes(), StandardCharsets.UTF_8), path);
        }
    }

    @Test
    void model1_isOneConcernWithFourEquations() throws IOException {
        Ast.Script script = model(1);
        List<Ast.KModel> concerns = script.entitiesOf(Ast.KModel.class);
        assertEquals(1, concerns.size());
        Ast.KModel seirs = concerns.get(0);
        assertEquals("SEIRS", seirs.name());
        assertEquals("status", seirs.attribute().name());
        assertEquals(List.of("S", "E", "I", "R"), seirs.attribute().values());
        assertEquals(List.of("beta", "lambda", "gamma", "mu", "sigma", "nu"), seirs.parameters());
        assertEquals(4, seirs.equations().size());
        assertEquals("S", seirs.equations().get(0).compartment());
        assertTrue(seirs.parameterFormulas().containsKey("lambda"));

        Ast.Scenario scenario = script.entitiesOf(Ast.Scenario.class).get(0);
        assertEquals("Influenza", scenario.composition());
        assertTrue(scenario.bindings().isEmpty());
        assertEquals(7, scenario.assignments().size());
        Ast.ValueAssignment beta = (Ast.ValueAssignment) scenario.assignments().get(1);
        assertEquals("beta", beta.target().base());
        assertEquals(new Scalar(0.5), beta.value());

        Ast.Simulation simulation = script.entitiesOf(Ast.Simulation.class).get(0);
        assertEquals(new Ast.Literal.Text("rungeKutta"), simulation.arguments().get("solver"));
        assertEquals(new Ast.Literal.Number(1500), simulation.arguments().get("to"));
    }

    @Test
    void model3_hasRangeAttributeConnectionMatrixAndBoundVariables() throws IOException {
        Ast.Script script = model(3);
        List<Ast.KModel> concerns = script.entitiesOf(Ast.KModel.class);
        assertEquals(
                List.of("SEIRS", "MultiSpecies", "MetaPopulation"),
                List.of(concerns.get(0).name(), concerns.get(1).name(), concerns.get(2).name()));

        Ast.KModel meta = concerns.get(2);
        assertEquals(15, meta.attribute().values().size());
        assertEquals(List.of("1", "2", "3"), meta.attribute().values().subList(0, 3));
        assertNull(meta.connectionMatrix());
        assertEquals("ring", meta.topology().kind());
        assertEquals("oneWay", meta.topology().direction());
        assertTrue(meta.topology().oneWay());
        assertNotNull(meta.transitionRate());
        assertNull(concerns.get(1).topology());

        assertEquals(
                List.of("SEIRS", "MultiSpecies", "MetaPopulation"),
                script.entitiesOf(Ast.Composition.class).get(0).models().stream()
                        .map(Ast.ModelRef::model)
                        .toList());

        Ast.Scenario scenario = script.entitiesOf(Ast.Scenario.class).get(0);
        assertEquals(3, scenario.bindings().size());
        assertEquals("k", scenario.bindings().get(0).variable());
        assertEquals("species", scenario.bindings().get(0).attribute());
        assertEquals("zone", scenario.bindings().get(2).attribute());

        Ast.ValueAssignment beta = find(scenario, "beta");
        assertEquals(List.of("ki"), beta.target().indices());
        assertEquals(table(row(0, 0.025), row(0, 0.5)), beta.value());
    }

    @Test
    void model3_lambdaIsASumOverSpeciesOfAWholeProduct() throws IOException {
        Ast.Scenario scenario = model(3).entitiesOf(Ast.Scenario.class).get(0);
        Ast.FormulaAssignment lambda = null;
        for (Ast.Assignment assignment : scenario.assignments()) {
            if (assignment.target().base().equals("lambda")) {
                lambda = (Ast.FormulaAssignment) assignment;
            }
        }
        assertNotNull(lambda);
        assertEquals(List.of("pk"), lambda.target().indices());

        // sum_ (i in species) beta_ki * I_ip / N_ip  ==  SUM_i ( (beta_ki * I_ip) / N_ip )
        assertTrue(lambda.formula() instanceof Ast.Sum);
        Ast.Sum sum = (Ast.Sum) lambda.formula();
        assertEquals("i", sum.variable());
        assertEquals("species", sum.attribute());
        assertTrue(sum.body() instanceof Ast.Binary);
        Ast.Binary quotient = (Ast.Binary) sum.body();
        assertEquals('/', quotient.operator());
        assertEquals("N", ((Ast.Name) quotient.right()).name().base());
        assertEquals(List.of("ip"), ((Ast.Name) quotient.right()).name().indices());
    }

    @Test
    void model4_hasTransitionsAndMixedIndices() throws IOException {
        Ast.Script script = model(4);
        Ast.KModel isolation = script.entitiesOf(Ast.KModel.class).get(3);
        assertEquals("Isolation", isolation.name());
        assertEquals(2, isolation.transitions().size());
        assertEquals("free", isolation.transitions().get(0).source());
        assertEquals("isolated", isolation.transitions().get(0).target());
        assertEquals("delta", ((Ast.Name) isolation.transitions().get(0).rate()).name().base());

        Ast.Scenario scenario = script.entitiesOf(Ast.Scenario.class).get(0);
        Ast.ValueAssignment rho = find(scenario, "rho");
        assertEquals(List.of("species", "isolation"), rho.target().indices());
        assertEquals(table(row(0.03, 0), row(0.1, 0)), rho.value());

        // I_ip_free : variables and an attribute value in the same name
        Ast.FormulaAssignment lambda = null;
        for (Ast.Assignment assignment : scenario.assignments()) {
            if (assignment.target().base().equals("lambda")) {
                lambda = (Ast.FormulaAssignment) assignment;
            }
        }
        Ast.Binary quotient = (Ast.Binary) ((Ast.Sum) lambda.formula()).body();
        Ast.Name iFree = (Ast.Name) ((Ast.Binary) quotient.left()).right();
        assertEquals("I", iFree.name().base());
        assertEquals(List.of("ip", "free"), iFree.name().indices());

        Ast.ValueAssignment init = find(scenario, "S_birds_1_free");
        assertEquals(new Scalar(49900), init.value());
    }

    @Test
    void syntaxErrorsAreReportedWithPosition() {
        KendrickParserFacade.KendrickSyntaxException e =
                assertThrows(
                        KendrickParserFacade.KendrickSyntaxException.class,
                        () ->
                                KendrickParserFacade.parse(
                                        "KModel X attribute: #(status in (S I)) parameters: #(a).",
                                        "bad"));
        assertEquals(1, e.errors.size());
        assertTrue(e.errors.get(0).startsWith("bad:1:40:"), e.errors.get(0));
    }

    private static Ast.NumberArray table(Ast.NumberArray... rows) {
        return new Nested(List.of(rows));
    }

    private static Ast.NumberArray row(double... numbers) {
        List<Ast.NumberArray> elements = new ArrayList<>();
        for (double number : numbers) {
            elements.add(new Scalar(number));
        }
        return new Nested(elements);
    }

    private static Ast.ValueAssignment find(Ast.Scenario scenario, String target) {
        for (Ast.Assignment assignment : scenario.assignments()) {
            if (assignment.target().toString().equals(target)
                    || assignment.target().base().equals(target)) {
                return (Ast.ValueAssignment) assignment;
            }
        }
        throw new AssertionError("no assignment " + target);
    }
}
