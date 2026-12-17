package jKendrick.dsl.parser;

import jKendrick.dsl.ast.Ast;
import jKendrick.dsl.grammar.KendrickBaseVisitor;
import jKendrick.dsl.grammar.KendrickLexer;
import jKendrick.dsl.grammar.KendrickParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.TerminalNode;

/**
 * Entry point of the Kendrick DSL front end: text in, {@link Ast.Script} out.
 *
 * <p>Syntax errors are collected and reported together in a {@link KendrickSyntaxException}. Beyond
 * the grammar, only a name that a {@code renaming:} clause renames twice is rejected here.
 */
public final class KendrickParserFacade {

    private KendrickParserFacade() {}

    public static Ast.Script parseFile(Path path) throws IOException {
        return parse(new String(Files.readAllBytes(path), StandardCharsets.UTF_8), path.toString());
    }

    public static Ast.Script parse(String source) {
        return parse(source, "<string>");
    }

    public static Ast.Script parse(String source, String sourceName) {
        CharStream input = CharStreams.fromString(source, sourceName);
        KendrickLexer lexer = new KendrickLexer(input);
        ErrorCollector errors = new ErrorCollector(sourceName);
        lexer.removeErrorListeners();
        lexer.addErrorListener(errors);
        KendrickParser parser = new KendrickParser(new CommonTokenStream(lexer));
        parser.removeErrorListeners();
        parser.addErrorListener(errors);
        KendrickParser.ScriptContext tree = parser.script();
        errors.throwIfAny();
        return new AstBuilder().visitScript(tree);
    }

    // ------------------------------------------------------------------ errors

    /** All syntax errors of one parse, with line and column. */
    public static final class KendrickSyntaxException extends RuntimeException {
        public final List<String> errors;

        KendrickSyntaxException(List<String> errors) {
            super(String.join("\n", errors));
            this.errors = errors;
        }
    }

    private static final class ErrorCollector extends BaseErrorListener {
        private final String sourceName;
        private final List<String> messages = new ArrayList<>();

        ErrorCollector(String sourceName) {
            this.sourceName = sourceName;
        }

        @Override
        public void syntaxError(
                Recognizer<?, ?> recognizer,
                Object offendingSymbol,
                int line,
                int charPositionInLine,
                String message,
                RecognitionException e) {
            messages.add(sourceName + ":" + line + ":" + (charPositionInLine + 1) + ": " + message);
        }

        void throwIfAny() {
            if (!messages.isEmpty()) {
                throw new KendrickSyntaxException(messages);
            }
        }
    }

    // ------------------------------------------------------------------ parse tree -> AST

    private static final class AstBuilder extends KendrickBaseVisitor<Object> {
        /** Where a node starts in the script (ANTLR columns are 0-based). */
        private static Ast.Position position(ParserRuleContext ctx) {
            Token start = ctx.getStart();
            return new Ast.Position(start.getLine(), start.getCharPositionInLine() + 1);
        }

        @Override
        public Ast.Script visitScript(KendrickParser.ScriptContext ctx) {
            List<Ast.Entity> entities = new ArrayList<>();
            for (KendrickParser.EntityContext entity : ctx.entity()) {
                entities.add((Ast.Entity) visit(entity));
            }
            return new Ast.Script(entities);
        }

        @Override
        public Object visitEntity(KendrickParser.EntityContext ctx) {
            return visit(ctx.getChild(0));
        }

        // ---- KModel

        @Override
        public Ast.KModel visitKmodel(KendrickParser.KmodelContext ctx) {
            Ast.Attribute attribute = null;
            List<String> parameters = new ArrayList<>();
            Map<String, Ast.Expr> formulas = new LinkedHashMap<>();
            List<Ast.Equation> equations = new ArrayList<>();
            List<Ast.Transition> transitions = new ArrayList<>();
            List<List<Double>> connectionMatrix = null;
            Ast.Topology topology = null;
            Ast.Expr transitionRate = null;
            String entry = null;
            boolean inherited = false;

            for (KendrickParser.ModelClauseContext clause : ctx.modelClause()) {
                switch (clause) {
                    case KendrickParser.AttributeClauseContext attributeClause ->
                            attribute = attribute(attributeClause);
                    case KendrickParser.ParametersClauseContext names ->
                            names.ID().stream().map(ParseTree::getText).forEach(parameters::add);
                    case KendrickParser.EquationsClauseContext system ->
                            system.equation().stream()
                                    .map(AstBuilder::equation)
                                    .forEach(equations::add);
                    case KendrickParser.TransitionsClauseContext list ->
                            list.transition().stream()
                                    .map(AstBuilder::transition)
                                    .forEach(transitions::add);
                    case KendrickParser.ConnectionMatrixClauseContext matrix ->
                            connectionMatrix =
                                    matrix.row().stream()
                                            .map(row -> numbers(row.NUMBER()))
                                            .toList();
                    case KendrickParser.TopologyClauseContext graph -> topology = topology(graph);
                    case KendrickParser.EntryClauseContext entryClause ->
                            entry = entryClause.entryValue.getText();
                    case KendrickParser.InheritedClauseContext _ -> inherited = true;
                    case KendrickParser.TransitionRateClauseContext rate ->
                            transitionRate = expression(rate.expr());
                    case KendrickParser.ParameterFormulaClauseContext formula ->
                            formulas.put(
                                    keywordName(formula.KEYWORD()), expression(formula.expr()));
                    default -> throw unknownAlternative(clause);
                }
            }
            return new Ast.KModel(
                    ctx.name.getText(),
                    attribute,
                    entry,
                    inherited,
                    parameters,
                    formulas,
                    equations,
                    transitions,
                    connectionMatrix,
                    topology,
                    transitionRate,
                    position(ctx));
        }

        private static Ast.Attribute attribute(KendrickParser.AttributeClauseContext ctx) {
            return new Ast.Attribute(ctx.attr.getText(), domainValues(ctx.domain()));
        }

        private static List<String> domainValues(KendrickParser.DomainContext domain) {
            return switch (domain) {
                case KendrickParser.EnumeratedDomainContext enumerated ->
                        enumerated.value().stream().map(ParserRuleContext::getText).toList();
                case KendrickParser.RangeDomainContext range ->
                        IntStream.rangeClosed(
                                        Integer.parseInt(range.lo.getText()),
                                        Integer.parseInt(range.hi.getText()))
                                .mapToObj(Integer::toString)
                                .toList();
                default -> throw unknownAlternative(domain);
            };
        }

        private static Ast.Equation equation(KendrickParser.EquationContext ctx) {
            String compartment = keywordName(ctx.KEYWORD());
            return new Ast.Equation(compartment, expression(ctx.expr()), position(ctx));
        }

        private static Ast.Transition transition(KendrickParser.TransitionContext ctx) {
            return new Ast.Transition(
                    ctx.from.getText(), expression(ctx.rate), ctx.to.getText(), position(ctx));
        }

        private static Ast.Topology topology(KendrickParser.TopologyClauseContext ctx) {
            String direction = ctx.direction == null ? null : ctx.direction.getText();
            return new Ast.Topology(ctx.kind.getText(), direction, position(ctx));
        }

        // ---- Composition

        @Override
        public Ast.Composition visitComposition(KendrickParser.CompositionContext ctx) {
            List<Ast.ModelRef> models = new ArrayList<>();
            for (KendrickParser.ModelRefContext modelRef : ctx.modelRef()) {
                Map<String, String> renaming = new LinkedHashMap<>();
                for (KendrickParser.RenamePairContext pair : modelRef.renamePair()) {
                    String from = pair.from.getText();
                    String to = pair.to.getText();
                    if (renaming.put(from, to) != null) {
                        String message =
                                "line %s: Composition %s: '%s' is renamed twice"
                                        .formatted(
                                                pair.getStart().getLine(),
                                                ctx.name.getText(),
                                                from);
                        throw new KendrickSyntaxException(List.of(message));
                    }
                }
                models.add(new Ast.ModelRef(unquote(modelRef.STRING().getText()), renaming));
            }
            return new Ast.Composition(ctx.name.getText(), models, position(ctx));
        }

        // ---- Scenario

        @Override
        public Ast.Scenario visitScenario(KendrickParser.ScenarioContext ctx) {
            List<Ast.Binding> bindings = new ArrayList<>();
            List<Ast.Assignment> assignments = new ArrayList<>();
            for (KendrickParser.AssignmentContext assignment : ctx.assignment()) {
                switch (assignment) {
                    case KendrickParser.VarAssignmentContext variables ->
                            variables.binding().stream()
                                    .map(AstBuilder::binding)
                                    .forEach(bindings::add);
                    case KendrickParser.ArrayAssignmentContext array ->
                            assignments.add(
                                    new Ast.ValueAssignment(
                                            target(array.KEYWORD()),
                                            numberArray(array.numberArray()),
                                            position(array)));
                    case KendrickParser.ScalarAssignmentContext number ->
                            assignments.add(
                                    new Ast.ValueAssignment(
                                            target(number.KEYWORD()),
                                            new Ast.NumberArray.Scalar(number(number.NUMBER())),
                                            position(number)));
                    case KendrickParser.FormulaAssignmentContext formula ->
                            assignments.add(
                                    new Ast.FormulaAssignment(
                                            target(formula.KEYWORD()),
                                            expression(formula.expr()),
                                            position(formula)));
                    default -> throw unknownAlternative(assignment);
                }
            }
            return new Ast.Scenario(
                    ctx.name.getText(),
                    unquote(ctx.target.getText()),
                    bindings,
                    assignments,
                    position(ctx));
        }

        private static Ast.Binding binding(KendrickParser.BindingContext ctx) {
            return new Ast.Binding(ctx.var.getText(), ctx.attr.getText());
        }

        private static Ast.Indexed target(TerminalNode keyword) {
            return Ast.Indexed.parse(keywordName(keyword));
        }

        private static Ast.NumberArray numberArray(KendrickParser.NumberArrayContext ctx) {
            List<Ast.NumberArray> elements = new ArrayList<>();
            for (TerminalNode number : ctx.NUMBER()) {
                elements.add(new Ast.NumberArray.Scalar(number(number)));
            }
            for (KendrickParser.NumberArrayContext nested : ctx.numberArray()) {
                elements.add(numberArray(nested));
            }
            return new Ast.NumberArray.Nested(elements);
        }

        // ---- Simulation / Visualization

        @Override
        public Ast.Simulation visitSimulation(KendrickParser.SimulationContext ctx) {
            return new Ast.Simulation(
                    ctx.name.getText(), keywordArguments(ctx.keywordArg()), position(ctx));
        }

        @Override
        public Ast.Visualization visitVisualization(KendrickParser.VisualizationContext ctx) {
            return new Ast.Visualization(
                    ctx.name.getText(), keywordArguments(ctx.keywordArg()), position(ctx));
        }

        private static Map<String, Ast.Literal> keywordArguments(
                List<KendrickParser.KeywordArgContext> arguments) {
            Map<String, Ast.Literal> byKeyword = new LinkedHashMap<>();
            for (KendrickParser.KeywordArgContext argument : arguments) {
                byKeyword.put(keywordName(argument.KEYWORD()), literal(argument.literal()));
            }
            return byKeyword;
        }

        private static Ast.Literal literal(KendrickParser.LiteralContext ctx) {
            if (ctx.NUMBER() != null) {
                return new Ast.Literal.Number(number(ctx.NUMBER()));
            }
            if (ctx.STRING() != null) {
                return new Ast.Literal.Text(unquote(ctx.STRING().getText()));
            }
            if (ctx.ID() != null) {
                return new Ast.Literal.Identifier(ctx.ID().getText());
            }
            return new Ast.Literal.Array(ctx.literal().stream().map(AstBuilder::literal).toList());
        }

        // ---- expressions

        private static Ast.Expr expression(KendrickParser.ExprContext ctx) {
            return switch (ctx) {
                case KendrickParser.NumberExprContext number ->
                        new Ast.Num(number(number.NUMBER()));
                case KendrickParser.NameExprContext name ->
                        new Ast.Name(Ast.Indexed.parse(name.getText()));
                case KendrickParser.TimeExprContext time -> // the time is the name t
                        new Ast.Name(Ast.Indexed.parse(time.getText()));
                case KendrickParser.ParenExprContext parentheses -> expression(parentheses.expr());
                case KendrickParser.NegExprContext negation ->
                        new Ast.Neg(expression(negation.expr()));
                case KendrickParser.MulExprContext product ->
                        binary(product.op, product.expr(0), product.expr(1));
                case KendrickParser.AddExprContext sum -> binary(sum.op, sum.expr(0), sum.expr(1));
                case KendrickParser.CallExprContext call ->
                        new Ast.Call(
                                call.func.getText(),
                                call.expr().stream().map(AstBuilder::expression).toList());
                case KendrickParser.SumExprContext sum ->
                        new Ast.Sum(sum.var.getText(), sum.attr.getText(), expression(sum.expr()));
                default -> throw unknownAlternative(ctx);
            };
        }

        private static Ast.Binary binary(
                Token operator, KendrickParser.ExprContext left, KendrickParser.ExprContext right) {
            return new Ast.Binary(
                    operator.getText().charAt(0), expression(left), expression(right));
        }

        /**
         * The classes that ANTLR generates for the alternatives of a rule are not sealed, so the
         * compiler cannot check that a {@code switch} covers them.
         */
        private static AssertionError unknownAlternative(ParserRuleContext ctx) {
            return new AssertionError("unknown alternative " + ctx.getClass().getSimpleName());
        }

        // ---- lexical helpers

        /** {@code "lambda_pk:"} -> {@code "lambda_pk"}. */
        private static String keywordName(TerminalNode keyword) {
            String text = keyword.getText();
            return text.substring(0, text.length() - 1);
        }

        private static double number(TerminalNode number) {
            return Double.parseDouble(number.getText());
        }

        private static List<Double> numbers(List<TerminalNode> numbers) {
            return numbers.stream().map(AstBuilder::number).toList();
        }

        /** {@code 'it''s'} -> {@code it's}. */
        private static String unquote(String quoted) {
            return quoted.substring(1, quoted.length() - 1).replace("''", "'");
        }
    }
}
