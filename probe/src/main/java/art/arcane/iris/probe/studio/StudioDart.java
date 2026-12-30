/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.probe.studio;

import art.arcane.iris.generation.cave.CavePillarShape;
import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.BlockTree;
import com.sun.source.tree.CaseLabelTree;
import com.sun.source.tree.CaseTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.ConstantCaseLabelTree;
import com.sun.source.tree.DefaultCaseLabelTree;
import com.sun.source.tree.ExpressionStatementTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.ForLoopTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.IfTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.StatementTree;
import com.sun.source.tree.SwitchExpressionTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.SimpleTreeVisitor;
import com.sun.source.util.TreePath;
import com.sun.source.util.Trees;

import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import java.io.File;
import java.io.IOException;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Rewrites Java classes that only calculate as Dart, so Studio draws with the arithmetic of Iris instead of a copy.
 * Anything it has no rule for stops the export.
 *
 * <p>Java's {@code long} becomes the {@code Long} of Studio, because a browser has no 64-bit integers.
 */
final class StudioDart {
    private final Trees trees;
    private final Elements elements;
    private final StringBuilder out = new StringBuilder();

    private StudioDart(JavacTask task) {
        this.trees = Trees.instance(task);
        this.elements = task.getElements();
    }

    /** Every class of one Java file, its nested ones after it. */
    static String of(String java) {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        StringWriter messages = new StringWriter();
        JavaFileObject file = new SimpleJavaFileObject(URI.create("string:///Source.java"), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return java;
            }

            @Override
            public boolean isNameCompatible(String simpleName, Kind kind) {
                return true;
            }
        };
        JavacTask task = (JavacTask) compiler.getTask(messages, null, null,
                List.of("-proc:none", "-classpath", core()), null, List.of(file));
        try {
            CompilationUnitTree unit = task.parse().iterator().next();
            task.analyze();
            StudioDart dart = new StudioDart(task);
            for (Tree type : unit.getTypeDecls()) {
                dart.write(new TreePath(new TreePath(unit), type));
            }
            return dart.out.toString();
        } catch (IOException failure) {
            throw new IllegalStateException(messages.toString(), failure);
        }
    }

    private void write(TreePath type) {
        if (!out.isEmpty()) {
            out.append('\n');
        }
        new Writer(type.getParentPath()).text(type.getLeaf());
        for (Tree member : ((ClassTree) type.getLeaf()).getMembers()) {
            if (member instanceof ClassTree) {
                write(new TreePath(type, member));
            }
        }
    }

    static String of(Class<? extends Enum<?>> choices) {
        return "enum " + choices.getSimpleName() + " {\n" + List.of(choices.getEnumConstants()).stream()
                .map(choice -> "  " + choice.name()).collect(Collectors.joining(",\n")) + ";\n}\n";
    }

    /** The number constants of a class, also the private ones, under the names Iris gives them. All of them where no name is asked for. */
    static String constants(Class<?> owner, String... names) {
        List<String> wanted = List.of(names);
        StringBuilder made = new StringBuilder("abstract final class " + owner.getSimpleName() + " {\n");
        for (Field field : owner.getDeclaredFields()) {
            Class<?> type = field.getType();
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers()) && (type == int.class || type == double.class)
                    && (wanted.isEmpty() || wanted.contains(field.getName()))) {
                field.setAccessible(true);
                try {
                    made.append("  static const ").append(type).append(' ').append(field.getName()).append(" = ").append(field.get(null)).append(";\n");
                } catch (IllegalAccessException failure) {
                    throw new IllegalStateException(failure);
                }
            }
        }
        return made.append("}\n").toString();
    }

    private static String core() {
        try {
            return new File(CavePillarShape.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getPath()
                    + File.pathSeparator + System.getProperty("java.class.path");
        } catch (URISyntaxException failure) {
            throw new IllegalStateException(failure);
        }
    }

    /** Answers an expression as text and writes everything else out. */
    private final class Writer extends SimpleTreeVisitor<String, Void> {
        private TreePath path;
        private int depth = 1;
        /** A class without a constructor holds settings: its fields are open and given by name. */
        private boolean settings;
        private TypeMirror returned;

        private Writer(TreePath path) {
            this.path = path;
        }

        private String text(Tree tree) {
            TreePath parent = path;
            path = new TreePath(parent, tree);
            try {
                return tree.accept(this, null);
            } finally {
                path = parent;
            }
        }

        @Override
        protected String defaultAction(Tree tree, Void ignored) {
            throw refused(tree);
        }

        @Override
        public String visitClass(ClassTree type, Void ignored) {
            Element element = trees.getElement(path);
            boolean record = element.getKind() == ElementKind.RECORD;
            List<VariableTree> constants = new ArrayList<>();
            List<VariableTree> fields = new ArrayList<>();
            List<MethodTree> methods = new ArrayList<>();
            boolean made = false;
            for (Tree member : type.getMembers()) {
                if (member instanceof VariableTree field) {
                    (field.getModifiers().getFlags().contains(Modifier.STATIC) ? constants : fields).add(field);
                } else if (member instanceof MethodTree method) {
                    if (elements.getOrigin(elementOf(method)) == Elements.Origin.EXPLICIT) {
                        methods.add(method);
                        made |= method.getReturnType() == null;
                    }
                }
            }
            settings = !record && !made && !fields.isEmpty();
            String owner = name(element.asType()) + (settings ? "Rule" : "");
            out.append("final class ").append(owner).append(" {\n");
            for (VariableTree constant : constants) {
                line("static const " + type(typeOf(constant)) + ' ' + name(elementOf(constant)) + " = " + bare(as(constant.getInitializer(), typeOf(constant))) + ';');
            }
            if (record || settings) {
                for (VariableTree field : fields) {
                    line("final " + type(typeOf(field)) + ' ' + field.getName() + ';');
                }
                line("const " + owner + "({" + fields.stream().map(field -> record ? "required this." + field.getName()
                        : "this." + field.getName() + " = " + as(field.getInitializer(), typeOf(field))).collect(Collectors.joining(", ")) + "});");
            } else {
                for (VariableTree field : fields) {
                    TypeMirror kind = typeOf(field);
                    boolean number = kind.getKind() == TypeKind.DOUBLE || kind.getKind() == TypeKind.INT;
                    line((number ? "" : "late ") + type(kind) + ' ' + name(elementOf(field)) + (number ? " = 0;" : ";"));
                }
            }
            for (MethodTree method : methods) {
                out.append('\n');
                text(method);
            }
            out.append("}\n");
            return "";
        }

        @Override
        public String visitMethod(MethodTree method, Void ignored) {
            ExecutableElement element = (ExecutableElement) trees.getElement(path);
            boolean constructor = element.getKind() == ElementKind.CONSTRUCTOR;
            returned = element.getReturnType();
            String parameters = method.getParameters().stream()
                    .map(parameter -> type(typeOf(parameter)) + ' ' + parameter.getName()).collect(Collectors.joining(", "));
            line((element.getModifiers().contains(Modifier.STATIC) ? "static " : "")
                    + (constructor ? name(element.getEnclosingElement().asType()) : type(returned) + ' ' + name(element))
                    + '(' + parameters + ") {");
            body(method.getBody());
            line("}");
            return "";
        }

        private void body(StatementTree statement) {
            depth++;
            if (statement instanceof BlockTree block) {
                block.getStatements().stream().filter(inner -> !inner.toString().startsWith("super(")).forEach(this::text);
            } else {
                text(statement);
            }
            depth--;
        }

        @Override
        public String visitVariable(VariableTree variable, Void ignored) {
            line(declaration(variable) + ';');
            return "";
        }

        private String declaration(VariableTree variable) {
            return type(typeOf(variable)) + ' ' + variable.getName() + " = " + bare(as(variable.getInitializer(), typeOf(variable)));
        }

        @Override
        public String visitExpressionStatement(ExpressionStatementTree statement, Void ignored) {
            line(text(statement.getExpression()) + ';');
            return "";
        }

        @Override
        public String visitReturn(ReturnTree statement, Void ignored) {
            line("return " + bare(as(statement.getExpression(), returned)) + ';');
            return "";
        }

        @Override
        public String visitIf(IfTree statement, Void ignored) {
            line("if " + text(statement.getCondition()) + " {");
            body(statement.getThenStatement());
            StatementTree other = statement.getElseStatement();
            if (other != null) {
                line("} else {");
                body(other);
            }
            line("}");
            return "";
        }

        @Override
        public String visitForLoop(ForLoopTree loop, Void ignored) {
            String start = loop.getInitializer().stream().map(made -> declaration((VariableTree) made)).collect(Collectors.joining(", "));
            String step = loop.getUpdate().stream().map(update -> text(update.getExpression())).collect(Collectors.joining(", "));
            line("for (" + start + "; " + bare(text(loop.getCondition())) + "; " + step + ") {");
            body(loop.getStatement());
            line("}");
            return "";
        }

        /** The expression as a value of another type, for the conversions Java makes by itself. */
        private String as(ExpressionTree expression, TypeMirror wanted) {
            return converted(text(expression), typeOf(expression).getKind(), wanted.getKind());
        }

        private static String converted(String text, TypeKind from, TypeKind to) {
            if (from == to || (from != TypeKind.INT && from != TypeKind.LONG)) {
                return text;
            }
            return switch (to) {
                case DOUBLE -> text.matches("-?\\d+") ? text + ".0" : receiver(text) + ".toDouble()";
                case LONG -> "Long.of(" + bare(text) + ')';
                default -> text;
            };
        }

        /** The text as something a method can be called on. */
        private static String receiver(String text) {
            return text.matches("[\\w.]+(\\([^()]*\\)|\\[[^\\[\\]]*])?") && !text.matches("\\d.*") || isWrapped(text) ? text : '(' + text + ')';
        }

        private static String bare(String text) {
            return isWrapped(text) ? text.substring(1, text.length() - 1) : text;
        }

        private static boolean isWrapped(String text) {
            if (!text.startsWith("(")) {
                return false;
            }
            int open = 0;
            for (int at = 0; at < text.length(); at++) {
                open += text.charAt(at) == '(' ? 1 : text.charAt(at) == ')' ? -1 : 0;
                if (open == 0) {
                    return at == text.length() - 1;
                }
            }
            return false;
        }

        @Override
        public String visitParenthesized(ParenthesizedTree tree, Void ignored) {
            return '(' + bare(text(tree.getExpression())) + ')';
        }

        @Override
        public String visitBinary(BinaryTree tree, Void ignored) {
            TypeKind left = typeOf(tree.getLeftOperand()).getKind();
            TypeKind right = typeOf(tree.getRightOperand()).getKind();
            String first = text(tree.getLeftOperand());
            String second = text(tree.getRightOperand());
            boolean shift = switch (tree.getKind()) {
                case LEFT_SHIFT, RIGHT_SHIFT, UNSIGNED_RIGHT_SHIFT -> true;
                default -> false;
            };
            if (!shift && (left == TypeKind.LONG || right == TypeKind.LONG)) {
                TypeKind both = left == TypeKind.DOUBLE || right == TypeKind.DOUBLE ? TypeKind.DOUBLE : TypeKind.LONG;
                first = converted(first, left, both);
                second = converted(second, right, both);
            }
            boolean whole = left == TypeKind.INT && right == TypeKind.INT;
            String operator = switch (tree.getKind()) {
                case PLUS -> "+";
                case MINUS -> "-";
                case MULTIPLY -> "*";
                case DIVIDE -> whole ? "~/" : "/";
                case LESS_THAN -> "<";
                case LESS_THAN_EQUAL -> "<=";
                case GREATER_THAN -> ">";
                case GREATER_THAN_EQUAL -> ">=";
                case EQUAL_TO -> "==";
                case NOT_EQUAL_TO -> "!=";
                case CONDITIONAL_AND -> "&&";
                case CONDITIONAL_OR -> "||";
                case AND -> "&";
                case OR -> "|";
                case XOR -> "^";
                case LEFT_SHIFT -> "<<";
                case RIGHT_SHIFT -> ">>";
                case UNSIGNED_RIGHT_SHIFT -> ">>>";
                case REMAINDER -> "%";
                default -> throw refused(tree);
            };
            return operator.equals("%") ? receiver(first) + ".remainder(" + bare(second) + ')' : '(' + first + ' ' + operator + ' ' + second + ')';
        }

        @Override
        public String visitUnary(UnaryTree tree, Void ignored) {
            String value = text(tree.getExpression());
            return switch (tree.getKind()) {
                case UNARY_MINUS -> '-' + value;
                case LOGICAL_COMPLEMENT -> '!' + value;
                case POSTFIX_INCREMENT, PREFIX_INCREMENT -> value + "++";
                case POSTFIX_DECREMENT, PREFIX_DECREMENT -> value + "--";
                default -> throw refused(tree);
            };
        }

        @Override
        public String visitConditionalExpression(ConditionalExpressionTree tree, Void ignored) {
            TypeMirror type = typeOf(path.getLeaf());
            return text(tree.getCondition()) + " ? " + as(tree.getTrueExpression(), type) + " : " + as(tree.getFalseExpression(), type);
        }

        @Override
        public String visitAssignment(AssignmentTree tree, Void ignored) {
            return text(tree.getVariable()) + " = " + bare(as(tree.getExpression(), typeOf(tree.getVariable())));
        }

        @Override
        public String visitCompoundAssignment(CompoundAssignmentTree tree, Void ignored) {
            String operator = switch (tree.getKind()) {
                case PLUS_ASSIGNMENT -> "+=";
                case MINUS_ASSIGNMENT -> "-=";
                case MULTIPLY_ASSIGNMENT -> "*=";
                default -> throw refused(tree);
            };
            return text(tree.getVariable()) + ' ' + operator + ' ' + as(tree.getExpression(), typeOf(tree.getVariable()));
        }

        @Override
        public String visitArrayAccess(ArrayAccessTree tree, Void ignored) {
            return text(tree.getExpression()) + '[' + bare(text(tree.getIndex())) + ']';
        }

        @Override
        public String visitNewArray(NewArrayTree tree, Void ignored) {
            if (tree.getInitializers() != null || tree.getDimensions().size() != 1) {
                throw refused(tree);
            }
            return type(typeOf(path.getLeaf())) + '(' + bare(text(tree.getDimensions().getFirst())) + ')';
        }

        @Override
        public String visitNewClass(NewClassTree tree, Void ignored) {
            ExecutableElement made = (ExecutableElement) trees.getElement(path);
            boolean named = made.getEnclosingElement().getKind() == ElementKind.RECORD;
            return name(typeOf(path.getLeaf())) + '(' + arguments(tree.getArguments(), made, named) + ')';
        }

        @Override
        public String visitTypeCast(TypeCastTree tree, Void ignored) {
            TypeKind to = typeOf(path.getLeaf()).getKind();
            TypeKind from = typeOf(tree.getExpression()).getKind();
            String value = text(tree.getExpression());
            return to == TypeKind.INT && from != TypeKind.INT ? receiver(value) + ".toInt()" : converted(value, from, to);
        }

        @Override
        public String visitLiteral(LiteralTree tree, Void ignored) {
            return switch (tree.getValue()) {
                case Long value -> "const Long(0x%08x, 0x%08x)".formatted((int) (value >>> 32), (int) (long) value);
                case Integer value -> value.toString();
                case Double value -> value.toString();
                case Boolean value -> value.toString();
                case null, default -> throw refused(tree);
            };
        }

        @Override
        public String visitIdentifier(IdentifierTree tree, Void ignored) {
            Element element = trees.getElement(path);
            return element.getKind() == ElementKind.FIELD ? owned(element, "") : tree.getName().toString();
        }

        @Override
        public String visitMemberSelect(MemberSelectTree tree, Void ignored) {
            Element element = trees.getElement(path);
            if (tree.toString().equals("Math.PI")) {
                return "math.pi";
            }
            if (tree.toString().equals("Double.POSITIVE_INFINITY")) {
                return "double.infinity";
            }
            if (tree.toString().equals("Double.NEGATIVE_INFINITY")) {
                return "double.negativeInfinity";
            }
            if (tree.getIdentifier().contentEquals("length") && typeOf(tree.getExpression()).getKind() == TypeKind.ARRAY) {
                return text(tree.getExpression()) + ".length";
            }
            if (element.getKind() != ElementKind.FIELD && element.getKind() != ElementKind.ENUM_CONSTANT) {
                throw refused(tree);
            }
            return element.getModifiers().contains(Modifier.STATIC) ? owned(element, "") : text(tree.getExpression()) + '.' + name(element);
        }

        private String owned(Element element, String self) {
            return (element.getModifiers().contains(Modifier.STATIC) ? name(element.getEnclosingElement().asType())
                    + (settings ? "Rule" : "") + '.' : self) + name(element);
        }

        @Override
        public String visitMethodInvocation(MethodInvocationTree tree, Void ignored) {
            ExecutableElement method = (ExecutableElement) trees.getElement(path);
            String arguments = arguments(tree.getArguments(), method, false);
            if (method.getEnclosingElement().toString().equals("java.lang.Math")) {
                return switch (method.getSimpleName().toString()) {
                    case "max", "min", "sqrt", "sin", "cos", "atan2" -> "math." + method.getSimpleName() + '(' + arguments + ')';
                    case "pow" -> "math.pow(" + arguments + ").toDouble()";
                    case "abs" -> receiver(arguments) + ".abs()";
                    case "hypot" -> "hypotenuse(" + arguments + ')';
                    case "rint" -> "roundHalfEven(" + arguments + ')';
                    default -> throw refused(tree);
                };
            }
            if (tree.getMethodSelect() instanceof MemberSelectTree select && !method.getModifiers().contains(Modifier.STATIC)) {
                boolean accessor = method.getEnclosingElement().getKind() == ElementKind.RECORD;
                return text(select.getExpression()) + '.' + name(method) + (accessor ? "" : '(' + arguments + ')');
            }
            return owned(method, "this.") + '(' + arguments + ')';
        }

        private String arguments(List<? extends ExpressionTree> given, ExecutableElement method, boolean named) {
            List<String> texts = new ArrayList<>();
            for (int index = 0; index < given.size(); index++) {
                VariableElement parameter = method.getParameters().get(index);
                texts.add((named ? parameter.getSimpleName() + ": " : "") + bare(as(given.get(index), parameter.asType())));
            }
            return String.join(", ", texts);
        }

        @Override
        public String visitSwitchExpression(SwitchExpressionTree tree, Void ignored) {
            TypeMirror type = typeOf(path.getLeaf());
            StringBuilder made = new StringBuilder("switch ").append(text(tree.getExpression())).append(" {\n");
            String indent = "  ".repeat(depth + 1);
            for (CaseTree choice : tree.getCases()) {
                if (!(choice.getBody() instanceof ExpressionTree body)) {
                    throw refused(choice);
                }
                List<String> labels = new ArrayList<>();
                for (CaseLabelTree label : choice.getLabels()) {
                    labels.add(switch (label) {
                        case ConstantCaseLabelTree constant -> name(typeOf(tree.getExpression())) + '.' + constant.getConstantExpression();
                        case DefaultCaseLabelTree other -> "_";
                        default -> throw refused(label);
                    });
                }
                made.append(indent).append(String.join(" || ", labels)).append(" => ").append(bare(as(body, type))).append(",\n");
            }
            return made.append("  ".repeat(depth)).append('}').toString();
        }

        private IllegalStateException refused(Tree tree) {
            return new IllegalStateException("Studio has no Dart for this Java: " + tree);
        }

        private Element elementOf(Tree tree) {
            return trees.getElement(new TreePath(path, tree));
        }

        private TypeMirror typeOf(Tree tree) {
            TypeMirror type = trees.getTypeMirror(tree == path.getLeaf() ? path : new TreePath(path, tree));
            if (type == null || type.getKind() == TypeKind.ERROR) {
                throw refused(tree);
            }
            return type;
        }

        private String type(TypeMirror type) {
            return switch (type.getKind()) {
                case DOUBLE -> "double";
                case INT -> "int";
                case LONG -> "Long";
                case BOOLEAN -> "bool";
                case VOID -> "void";
                case ARRAY -> {
                    if (((ArrayType) type).getComponentType().getKind() != TypeKind.DOUBLE) {
                        throw new IllegalStateException("Studio has no Dart for " + type);
                    }
                    yield "Float64List";
                }
                default -> name(type);
            };
        }

        /** A nested class is named after the one around it. */
        private String name(TypeMirror type) {
            Element element = ((DeclaredType) type).asElement();
            Element around = element.getEnclosingElement();
            return (around.getKind().isDeclaredType() ? name(around.asType()) : "") + element.getSimpleName();
        }

        /** Private members get an underscore, and methods that share a name the number of their parameters. */
        private String name(Element element) {
            String name = element.getSimpleName().toString();
            if (element instanceof ExecutableElement method && method.getEnclosingElement().getKind() != ElementKind.RECORD
                    && !method.getParameters().isEmpty()
                    && ElementFilter.methodsIn(method.getEnclosingElement().getEnclosedElements()).stream()
                    .filter(other -> other.getSimpleName().equals(method.getSimpleName())).count() > 1) {
                name += method.getParameters().size();
            }
            boolean open = settings && element.getKind() == ElementKind.FIELD && !element.getModifiers().contains(Modifier.STATIC);
            return element.getModifiers().contains(Modifier.PRIVATE) && !open ? '_' + name : name;
        }

        private void line(String text) {
            out.append("  ".repeat(depth)).append(text).append('\n');
        }
    }
}
