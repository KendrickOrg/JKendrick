package jKendrick;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The Dependency Rule (Martin, Clean Architecture, ch. 22): the dependencies of the source code
 * point inward. The meta-model ({@code model}) is at the center; around it are the translation
 * ({@code dsl.semantics}) and the simulation; the parser, the charts and the user interface are
 * outside.
 */
class DependencyRuleTest {
    private static final String MODEL = "jKendrick.model..";
    private static final String SYNTAX_TREE = "jKendrick.dsl.ast..";
    private static final String PARSER = "jKendrick.dsl.parser..";
    private static final String GRAMMAR = "jKendrick.dsl.grammar..";
    private static final String TRANSLATION = "jKendrick.dsl.semantics..";
    private static final String SIMULATION = "jKendrick.simulation..";
    private static final String CHART = "jKendrick.chart..";
    private static final String USER_INTERFACE = "jKendrick.ui..";
    private static final String ENTRY_POINT = "jKendrick";

    private static JavaClasses classes;

    @BeforeAll
    static void importTheClasses() {
        classes =
                new ClassFileImporter()
                        .withImportOption(new ImportOption.DoNotIncludeTests())
                        .importPackages("jKendrick");
        // a class file version that ArchUnit cannot read would leave nothing to check
        assertTrue(classes.size() > 100, "only " + classes.size() + " classes imported");
    }

    @Test
    void theSyntaxTreeDependsOnNoOtherPackage() {
        noClasses()
                .that()
                .resideInAPackage(SYNTAX_TREE)
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        MODEL,
                        PARSER,
                        GRAMMAR,
                        TRANSLATION,
                        SIMULATION,
                        CHART,
                        USER_INTERFACE,
                        ENTRY_POINT,
                        "org.antlr..")
                .check(classes);
    }

    @Test
    void theModelDependsOnNeitherTheTranslationNorTheSimulation() {
        noClasses()
                .that()
                .resideInAPackage(MODEL)
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        PARSER,
                        GRAMMAR,
                        TRANSLATION,
                        SIMULATION,
                        CHART,
                        USER_INTERFACE,
                        ENTRY_POINT)
                .check(classes);
    }

    @Test
    void theTranslationDependsOnNeitherTheParserNorTheSimulation() {
        noClasses()
                .that()
                .resideInAPackage(TRANSLATION)
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        PARSER,
                        GRAMMAR,
                        SIMULATION,
                        CHART,
                        USER_INTERFACE,
                        ENTRY_POINT,
                        "org.antlr..")
                .check(classes);
    }

    @Test
    void theSimulationDependsOnNeitherTheParserNorTheTranslation() {
        noClasses()
                .that()
                .resideInAPackage(SIMULATION)
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        PARSER, GRAMMAR, TRANSLATION, CHART, USER_INTERFACE, ENTRY_POINT)
                .check(classes);
    }

    @Test
    void onlyTheParserUsesAntlr() {
        noClasses()
                .that()
                .resideOutsideOfPackages(PARSER, GRAMMAR)
                .should()
                .dependOnClassesThat()
                .resideInAPackage("org.antlr..")
                .check(classes);
    }

    @Test
    void onlyTheChartsTheUserInterfaceAndTheEntryPointDraw() {
        noClasses()
                .that()
                .resideOutsideOfPackages(CHART, USER_INTERFACE, ENTRY_POINT)
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage("org.knowm.xchart..", "java.awt..", "javax.swing..")
                .check(classes);
    }
}
