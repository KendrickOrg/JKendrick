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
import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.tree.TerminalNode;

/**
 * Entry point of the Kendrick DSL front end: text in, {@link Ast.Script} out.
 *
 * <p>Syntax errors are collected and reported together in a {@link KendrickSyntaxException};
 * nothing is checked beyond the grammar here.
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
        /** Records where a node starts in the script (ANTLR columns are 0-based). */
        @SuppressWarnings("unchecked")
        private static <N extends Ast.Node> N at(
                N node, org.antlr.v4.runtime.ParserRuleContext ctx) {
            return (N)
                    node.at(ctx.getStart().getLine(), ctx.getStart().getCharPositionInLine() + 1);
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
            double[][] matrix = null;
            Ast.Topology topology = null;
            Ast.Expr transitionRate = null;
            String entry = null;
            boolean inherited = false;

            for (KendrickParser.ModelClauseContext clause : ctx.modelClause()) {
                if (clause instanceof KendrickParser.AttributeClauseContext) {
                    KendrickParser.AttributeClauseContext attributeClause =
                            (KendrickParser.AttributeClauseContext) clause;
                    attribute =
                            new Ast.Attribute(
                                    attributeClause.attr.getText(),
                                    domainValues(attributeClause.domain()));
                } else if (clause instanceof KendrickParser.ParametersClauseContext) {
                    for (TerminalNode parameter :
                            ((KendrickParser.ParametersClauseContext) clause).ID()) {
                        parameters.add(parameter.getText());
                    }
                } else if (clause instanceof KendrickParser.EquationsClauseContext) {
                    for (KendrickParser.EquationContext equation :
                            ((KendrickParser.EquationsClauseContext) clause).equation()) {
                        equations.add(
                                at(
                                        new Ast.Equation(
                                                keywordName(equation.compartment.getText()),
                                                expression(equation.expr())),
                                        equation));
                    }
                } else if (clause instanceof KendrickParser.TransitionsClauseContext) {
                    for (KendrickParser.TransitionContext transition :
                            ((KendrickParser.TransitionsClauseContext) clause).transition()) {
                        transitions.add(
                                at(
                                        new Ast.Transition(
                                                transition.from.getText(),
                                                expression(transition.rate),
                                                transition.to.getText()),
                                        transition));
                    }
                } else if (clause instanceof KendrickParser.ConnectionMatrixClauseContext) {
                    List<KendrickParser.RowContext> rows =
                            ((KendrickParser.ConnectionMatrixClauseContext) clause).row();
                    matrix = new double[rows.size()][];
                    for (int i = 0; i < rows.size(); i++) {
                        List<TerminalNode> numbers = rows.get(i).NUMBER();
                        matrix[i] = new double[numbers.size()];
                        for (int j = 0; j < numbers.size(); j++) {
                            matrix[i][j] = Double.parseDouble(numbers.get(j).getText());
                        }
                    }
                } else if (clause instanceof KendrickParser.TopologyClauseContext) {
                    KendrickParser.TopologyClauseContext topologyClause =
                            (KendrickParser.TopologyClauseContext) clause;
                    topology =
                            at(
                                    new Ast.Topology(
                                            topologyClause.kind.getText(),
                                            topologyClause.direction == null
                                                    ? null
                                                    : topologyClause.direction.getText()),
                                    topologyClause);
                } else if (clause instanceof KendrickParser.EntryClauseContext) {
                    entry = ((KendrickParser.EntryClauseContext) clause).entryValue.getText();
                } else if (clause instanceof KendrickParser.InheritedClauseContext) {
                    inherited = true;
                } else if (clause instanceof KendrickParser.TransitionRateClauseContext) {
                    transitionRate =
                            expression(
                                    ((KendrickParser.TransitionRateClauseContext) clause).expr());
                } else if (clause instanceof KendrickParser.ParameterFormulaClauseContext) {
                    KendrickParser.ParameterFormulaClauseContext formulaClause =
                            (KendrickParser.ParameterFormulaClauseContext) clause;
                    formulas.put(
                            keywordName(formulaClause.KEYWORD().getText()),
                            expression(formulaClause.expr()));
                }
            }
            return at(
                    new Ast.KModel(
                            ctx.name.getText(),
                            attribute,
                            parameters,
                            formulas,
                            equations,
                            transitions,
                            matrix,
                            topology,
                            transitionRate,
                            entry,
                            inherited),
                    ctx);
        }

        private static List<String> domainValues(KendrickParser.DomainContext domain) {
            List<String> values = new ArrayList<>();
            if (domain instanceof KendrickParser.EnumeratedDomainContext) {
                for (KendrickParser.ValueContext value :
                        ((KendrickParser.EnumeratedDomainContext) domain).value()) {
                    values.add(value.getText());
                }
            } else {
                KendrickParser.RangeDomainContext range =
                        (KendrickParser.RangeDomainContext) domain;
                int first = Integer.parseInt(range.lo.getText());
                int last = Integer.parseInt(range.hi.getText());
                for (int i = first; i <= last; i++) {
                    values.add(Integer.toString(i));
                }
            }
            return values;
        }

        // ---- Composition

        @Override
        public Ast.Composition visitComposition(KendrickParser.CompositionContext ctx) {
            List<String> models = new ArrayList<>();
            List<Map<String, String>> renamings = new ArrayList<>();
            for (KendrickParser.ModelRefContext modelRef : ctx.modelRef()) {
                models.add(string(modelRef.STRING()));
                Map<String, String> renaming = new LinkedHashMap<>();
                for (KendrickParser.RenamePairContext pair : modelRef.renamePair()) {
                    String from = pair.from.getText();
                    String to = pair.to.getText();
                    if (renaming.put(from, to) != null) {
                        throw new KendrickSyntaxException(
                                List.of(
                                        "line "
                                                + pair.getStart().getLine()
                                                + ": Composition "
                                                + ctx.name.getText()
                                                + ": '"
                                                + from
                                                + "' is renamed twice"));
                    }
                }
                renamings.add(renaming);
            }
            return at(new Ast.Composition(ctx.name.getText(), models, renamings), ctx);
        }

        // ---- Scenario

        @Override
        public Ast.Scenario visitScenario(KendrickParser.ScenarioContext ctx) {
            List<Ast.Binding> bindings = new ArrayList<>();
            List<Ast.Assignment> assignments = new ArrayList<>();
            for (KendrickParser.AssignmentContext assignment : ctx.assignment()) {
                if (assignment instanceof KendrickParser.VarAssignmentContext) {
                    for (KendrickParser.BindingContext binding :
                            ((KendrickParser.VarAssignmentContext) assignment).binding()) {
                        bindings.add(
                                new Ast.Binding(binding.var.getText(), binding.attr.getText()));
                    }
                } else if (assignment instanceof KendrickParser.ArrayAssignmentContext) {
                    KendrickParser.ArrayAssignmentContext arrayAssignment =
                            (KendrickParser.ArrayAssignmentContext) assignment;
                    assignments.add(
                            at(
                                    new Ast.ValueAssignment(
                                            target(arrayAssignment.KEYWORD()),
                                            numberArray(arrayAssignment.numberArray())),
                                    arrayAssignment));
                } else if (assignment instanceof KendrickParser.ScalarAssignmentContext) {
                    KendrickParser.ScalarAssignmentContext scalarAssignment =
                            (KendrickParser.ScalarAssignmentContext) assignment;
                    assignments.add(
                            at(
                                    new Ast.ValueAssignment(
                                            target(scalarAssignment.KEYWORD()),
                                            new Ast.NumberArray(
                                                    Double.parseDouble(
                                                            scalarAssignment.NUMBER().getText()))),
                                    scalarAssignment));
                } else {
                    KendrickParser.FormulaAssignmentContext formulaAssignment =
                            (KendrickParser.FormulaAssignmentContext) assignment;
                    assignments.add(
                            at(
                                    new Ast.FormulaAssignment(
                                            target(formulaAssignment.KEYWORD()),
                                            expression(formulaAssignment.expr())),
                                    formulaAssignment));
                }
            }
            return at(
                    new Ast.Scenario(
                            ctx.name.getText(),
                            unquote(ctx.target.getText()),
                            bindings,
                            assignments),
                    ctx);
        }

        private static Ast.Indexed target(TerminalNode keyword) {
            return Ast.Indexed.parse(keywordName(keyword.getText()));
        }

        private static Ast.NumberArray numberArray(KendrickParser.NumberArrayContext ctx) {
            List<Ast.NumberArray> elements = new ArrayList<>();
            if (!ctx.NUMBER().isEmpty()) {
                for (TerminalNode number : ctx.NUMBER()) {
                    elements.add(new Ast.NumberArray(Double.parseDouble(number.getText())));
                }
            } else {
                for (KendrickParser.NumberArrayContext nested : ctx.numberArray()) {
                    elements.add(numberArray(nested));
                }
            }
            return new Ast.NumberArray(elements);
        }

        // ---- Simulation / Visualization

        @Override
        public Ast.Simulation visitSimulation(KendrickParser.SimulationContext ctx) {
            return at(
                    new Ast.Simulation(ctx.name.getText(), keywordArguments(ctx.keywordArg())),
                    ctx);
        }

        @Override
        public Ast.Visualization visitVisualization(KendrickParser.VisualizationContext ctx) {
            return at(
                    new Ast.Visualization(ctx.name.getText(), keywordArguments(ctx.keywordArg())),
                    ctx);
        }

        private static Map<String, Ast.Literal> keywordArguments(
                List<KendrickParser.KeywordArgContext> arguments) {
            Map<String, Ast.Literal> byKeyword = new LinkedHashMap<>();
            for (KendrickParser.KeywordArgContext argument : arguments) {
                byKeyword.put(
                        keywordName(argument.KEYWORD().getText()), literal(argument.literal()));
            }
            return byKeyword;
        }

        private static Ast.Literal literal(KendrickParser.LiteralContext ctx) {
            if (ctx.NUMBER() != null) {
                return Ast.Literal.number(Double.parseDouble(ctx.NUMBER().getText()));
            }
            if (ctx.STRING() != null) {
                return Ast.Literal.string(string(ctx.STRING()));
            }
            if (ctx.ID() != null) {
                return Ast.Literal.identifier(ctx.ID().getText());
            }
            List<Ast.Literal> elements = new ArrayList<>();
            for (KendrickParser.LiteralContext nested : ctx.literal()) {
                elements.add(literal(nested));
            }
            return Ast.Literal.array(elements);
        }

        // ---- expressions

        private static Ast.Expr expression(KendrickParser.ExprContext ctx) {
            if (ctx instanceof KendrickParser.NumberExprContext) {
                return new Ast.Num(Double.parseDouble(ctx.getText()));
            }
            if (ctx instanceof KendrickParser.NameExprContext
                    || ctx instanceof KendrickParser.TimeExprContext) {
                return new Ast.Name(Ast.Indexed.parse(ctx.getText())); // the time is the name t
            }
            if (ctx instanceof KendrickParser.ParenExprContext) {
                return expression(((KendrickParser.ParenExprContext) ctx).expr());
            }
            if (ctx instanceof KendrickParser.NegExprContext) {
                return new Ast.Neg(expression(((KendrickParser.NegExprContext) ctx).expr()));
            }
            if (ctx instanceof KendrickParser.MulExprContext) {
                KendrickParser.MulExprContext multiplicative = (KendrickParser.MulExprContext) ctx;
                return new Ast.Binary(
                        multiplicative.op.getText().charAt(0),
                        expression(multiplicative.expr(0)),
                        expression(multiplicative.expr(1)));
            }
            if (ctx instanceof KendrickParser.AddExprContext) {
                KendrickParser.AddExprContext additive = (KendrickParser.AddExprContext) ctx;
                return new Ast.Binary(
                        additive.op.getText().charAt(0),
                        expression(additive.expr(0)),
                        expression(additive.expr(1)));
            }
            if (ctx instanceof KendrickParser.CallExprContext) {
                KendrickParser.CallExprContext call = (KendrickParser.CallExprContext) ctx;
                List<Ast.Expr> arguments = new ArrayList<>();
                for (KendrickParser.ExprContext argument : call.expr()) {
                    arguments.add(expression(argument));
                }
                return new Ast.Call(call.func.getText(), arguments);
            }
            KendrickParser.SumExprContext sum = (KendrickParser.SumExprContext) ctx;
            return new Ast.Sum(sum.var.getText(), sum.attr.getText(), expression(sum.expr()));
        }

        // ---- lexical helpers

        /** {@code "lambda_pk:"} -> {@code "lambda_pk"}. */
        private static String keywordName(String keyword) {
            return keyword.substring(0, keyword.length() - 1);
        }

        /** {@code 'it''s'} -> {@code it's}. */
        private static String string(TerminalNode node) {
            return unquote(node.getText());
        }

        private static String unquote(String quoted) {
            return quoted.substring(1, quoted.length() - 1).replace("''", "'");
        }
    }
}
