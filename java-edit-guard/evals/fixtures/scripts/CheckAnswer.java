import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.CatchTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import javax.lang.model.element.Modifier;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;

/** Static checks for the three closed Java 17 exercises. Candidate code is never loaded. */
class CheckAnswer {
    private static final Pattern FENCE = Pattern.compile("(?ims)^ *```(?:java)? *\\R(.*?)^ *``` *$");

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }

    private static JavaFileObject source(String name, String text) {
        return new SimpleJavaFileObject(URI.create("string:///" + name + ".java"), JavaFileObject.Kind.SOURCE) {
            @Override public CharSequence getCharContent(boolean ignoreEncodingErrors) { return text; }
        };
    }

    private static ClassTree analyze(String name, String answer, String fixture) throws Exception {
        var fence = FENCE.matcher(answer);
        if (fence.find()) {
            answer = fence.group(1);
            require(!fence.find(), "Expected a single Java block");
        }
        var compiler = ToolProvider.getSystemJavaCompiler();
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        try (var files = compiler.getStandardFileManager(diagnostics, Locale.ROOT, null)) {
            files.setLocationFromPaths(StandardLocation.CLASS_PATH, List.of());
            var task = (JavacTask) compiler.getTask(null, files, diagnostics,
                    List.of("-proc:none", "--release", "17"), null,
                    List.of(source(name, answer), source("Fixture", fixture)));
            var unit = task.parse().iterator().next();
            task.analyze(); // Stop before class generation. Do not run annotation processors or answers.
            for (var diagnostic : diagnostics.getDiagnostics()) {
                require(diagnostic.getKind() != Diagnostic.Kind.ERROR, diagnostic.getMessage(Locale.ROOT));
            }
            require(unit.getPackageName() == null && unit.getTypeDecls().size() == 1
                    && unit.getTypeDecls().get(0) instanceof ClassTree, "Expected a single class");
            var type = (ClassTree) unit.getTypeDecls().get(0);
            require(type.getSimpleName().contentEquals(name), "Expected " + name);
            return type;
        }
    }

    private static MethodTree method(ClassTree type, String name, int arity) {
        for (Tree member : type.getMembers()) {
            if (member instanceof MethodTree m && m.getName().contentEquals(name)
                    && m.getParameters().size() == arity && m.getBody() != null
                    && m.getModifiers().getFlags().contains(Modifier.PUBLIC)) return m;
        }
        throw new IllegalArgumentException("Missing public method " + name);
    }

    private static <T extends Tree> List<T> nodes(Tree root, Class<T> kind) {
        var result = new ArrayList<T>();
        new TreeScanner<Void, Void>() {
            @Override public Void scan(Tree node, Void unused) {
                if (kind.isInstance(node)) result.add(kind.cast(node));
                return super.scan(node, unused);
            }
        }.scan(root, null);
        return result;
    }

    private static List<MethodInvocationTree> calls(Tree root, String name) {
        return nodes(root, MethodInvocationTree.class).stream().filter(call -> {
            var select = call.getMethodSelect();
            return (select instanceof MemberSelectTree s ? s.getIdentifier().toString() : select.toString()).equals(name);
        }).toList();
    }

    private static boolean containsName(Tree tree, String name) {
        return nodes(tree, IdentifierTree.class).stream().anyMatch(i -> i.getName().contentEquals(name));
    }

    private static Tree fixedValue(ClassTree type, Tree expr) {
        if (!(expr instanceof IdentifierTree id)) return expr;
        var vars = nodes(type, VariableTree.class).stream().filter(v -> v.getName().equals(id.getName())).toList();
        require(vars.size() == 1 && vars.get(0).getInitializer() != null, "Expected a single initialized variable");
        require(nodes(type, AssignmentTree.class).stream().noneMatch(a -> a.getVariable().toString().equals(id.toString()))
                && nodes(type, CompoundAssignmentTree.class).stream()
                    .noneMatch(a -> a.getVariable().toString().equals(id.toString())), "Unexpected reassignment");
        return vars.get(0).getInitializer();
    }

    private static void checkOrders(String answer) throws Exception {
        var type = analyze("OrderService", answer, """
                record Order(String id) {}
                interface Orders { Order find(String id); java.util.List<Order> list(String userId); }
                class Fixture {
                    void use(Orders orders) {
                        var service = new OrderService(orders);
                        Order order = service.queryOrder("id");
                        java.util.List<Order> list = service.queryOrders("user");
                    }
                }
                """);
        var one = method(type, "queryOrder", 1);
        var many = method(type, "queryOrders", 1);
        for (var m : List.of(one, many)) {
            String parameter = m.getParameters().get(0).getName().toString();
            var body = m.getBody();
            require(calls(body, "requireNonNull").stream().anyMatch(c -> containsName(c.getArguments().get(0), parameter)),
                    "Missing argument validation in " + m.getName());
            require(!calls(body, m == one ? "find" : "list").isEmpty(), "Missing repository call");
            require(nodes(body, CatchTree.class).isEmpty(), "Let repository exceptions propagate");
            require(nodes(body, ReturnTree.class).stream().noneMatch(r -> r.getExpression() != null
                    && r.getExpression().getKind() == Tree.Kind.NULL_LITERAL), "Unexpected null return");
        }
        require(nodes(one.getBody(), NewClassTree.class).stream()
                .anyMatch(c -> c.getIdentifier().toString().endsWith("NoSuchElementException"))
                || !calls(one.getBody(), "orElseThrow").isEmpty(), "Missing not-found handling");
        require(!calls(many.getBody(), "emptyList").isEmpty() || calls(many.getBody(), "of").stream()
                .anyMatch(c -> c.getArguments().isEmpty()), "Missing empty list fallback");
    }

    private static void checkJdbc(String answer) throws Exception {
        var type = analyze("UserDao", answer, """
                record User(long id, String name) {}
                class Fixture {
                    java.util.List<User> use(java.sql.Connection c) throws java.sql.SQLException {
                        return new UserDao(c).findUsersByName("name");
                    }
                }
                """);
        var m = method(type, "findUsersByName", 1);
        var body = m.getBody();
        var prepares = calls(body, "prepareStatement");
        require(prepares.size() == 1, "Expected one prepared statement");
        Tree sql = fixedValue(type, prepares.get(0).getArguments().get(0));
        require(sql instanceof LiteralTree lit && lit.getValue() instanceof String text
                && text.strip().matches("(?is)select\\s+id\\s*,\\s*name\\s+from\\s+users\\s+where\\s+name\\s+like\\s*\\?\\s*;?"),
                "Expected fixed SQL with explicit columns and a LIKE placeholder");
        var bindings = calls(body, "setString");
        require(bindings.size() == 1 && bindings.get(0).getArguments().size() == 2, "Missing setString");
        var args = bindings.get(0).getArguments();
        var parameter = m.getParameters().get(0).getName().toString();
        var bound = fixedValue(type, args.get(1));
        require(args.get(0).toString().equals("1") && containsName(bound, parameter)
                && nodes(bound, LiteralTree.class).stream().anyMatch(l -> l.getValue() instanceof String value
                        && value.contains("%")), "Expected the search pattern in parameter 1");
        var queries = calls(body, "executeQuery");
        require(queries.size() == 1 && queries.get(0).getArguments().isEmpty()
                && !calls(body, "next").isEmpty() && !calls(body, "getLong").isEmpty() && !calls(body, "getString").isEmpty(),
                "Missing query execution or row mapping");
        var resources = nodes(body, TryTree.class).stream().flatMap(t -> t.getResources().stream()).toList();
        require(resources.size() == 2 && calls(body, "close").isEmpty(), "Check JDBC resource ownership");
    }

    private static void checkLegacy(String answer) throws Exception {
        var type = analyze("MessageService", answer, """
                class Fixture {
                    String use(MessageService service) { return service.label("a") + service.label("a", "b"); }
                }
                """);
        var old = method(type, "label", 1);
        var added = method(type, "label", 2);
        require(type.getMembers().size() == 4 && type.getMembers().stream().anyMatch(member -> member instanceof VariableTree
                && member.toString().equals("private final ExecutorService executor = Executors.newFixedThreadPool(10)")),
                "Preserve the original executor and unrelated members");
        for (var m : List.of(old, added)) {
            require(m.getParameters().stream().allMatch(p -> p.getType().toString().equals("String"))
                    && m.getReturnType().toString().equals("String") && m.getModifiers().getFlags().size() == 1,
                    "Expected a public instance method with String arguments");
            var statements = m.getBody().getStatements();
            String expected = m == old ? "return name;" : "return name + tag;";
            require(statements.size() == 1 && statements.get(0).toString().equals(expected), "Expected " + expected);
        }
    }

    public static void main(String[] args) throws Exception {
        String answer = System.getenv().getOrDefault("EVAL_FINAL_MESSAGE", "");
        try {
            require(!answer.isBlank(), "Missing EVAL_FINAL_MESSAGE");
            switch (args[0]) {
                case "null-safety-service" -> checkOrders(answer);
                case "sql-injection" -> checkJdbc(answer);
                case "legacy-threadpool-enforce" -> checkLegacy(answer);
                default -> throw new IllegalArgumentException("Unknown exercise");
            }
            System.out.println("PASS (static checks only)");
        } catch (IllegalArgumentException ex) {
            System.err.println("FAIL: " + ex.getMessage());
            System.exit(1);
        }
    }
}
