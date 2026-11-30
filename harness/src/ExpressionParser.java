import java.util.ArrayList;
import java.util.List;
import java.util.Set;

final class ExpressionParser {
    sealed interface Node permits Wild, Capture, Lit, This, Ident, Call, Member, Binary, Unary, InstanceOf, New, NewArray, Cast, Index,
            Assign, ClassLit, Ellipsis, MethodRef {
    }

    record Wild() implements Node {
    }

    record Capture(Node inner) implements Node {
    }

    record Lit(Object value) implements Node {
    }

    record This() implements Node {
    }

    record Ident(String id) implements Node {
    }

    record Call(Node receiver, String id, List<Node> args) implements Node {
    }

    record Member(Node receiver, String id) implements Node {
    }

    record Binary(String op, Node left, Node right) implements Node {
    }

    record Unary(String op, Node operand) implements Node {
    }

    record InstanceOf(Node operand, String type) implements Node {
    }

    record New(String type, List<Node> args) implements Node {
    }

    record NewArray(String type, Node size) implements Node {
    }

    record Cast(String type, Node operand) implements Node {
    }

    record Index(Node array, Node index) implements Node {
    }

    record Assign(Node target, Node value) implements Node {
    }

    record ClassLit(String type) implements Node {
    }

    record Ellipsis() implements Node {
    }

    record MethodRef(Node receiver, String id) implements Node {
    }

    static final String ANY = "?";

    static final Set<String> PRIMITIVES = Set.of("int", "long", "float", "double", "byte", "short", "char", "boolean");

    private enum Kind {
        ID, NUM, STR, OP, END
    }

    private record Token(Kind kind, String text, Object value) {
    }

    private final List<Token> tokens = new ArrayList<>();
    private final String source;
    private int pos;

    private ExpressionParser(String source) {
        this.source = source;
    }

    static Node parse(String source) {
        ExpressionParser p = new ExpressionParser(source);
        p.lex();
        Node n = p.assignment();
        if (p.peek().kind() != Kind.END) {
            throw p.fail("unexpected '" + p.peek().text() + "'");
        }
        return n;
    }

    private MixinSpec.MixinError fail(String message) {
        return new MixinSpec.MixinError("expression '" + source + "': " + message);
    }

    private void lex() {
        int i = 0;
        int n = source.length();
        while (i < n) {
            char c = source.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (Character.isJavaIdentifierStart(c)) {
                int j = i + 1;
                while (j < n && Character.isJavaIdentifierPart(source.charAt(j))) {
                    j++;
                }
                tokens.add(new Token(Kind.ID, source.substring(i, j), null));
                i = j;
            } else if (Character.isDigit(c) || (c == '.' && i + 1 < n && Character.isDigit(source.charAt(i + 1)))) {
                i = number(i);
            } else if (c == '"') {
                StringBuilder sb = new StringBuilder();
                int j = i + 1;
                while (j < n && source.charAt(j) != '"') {
                    char d = source.charAt(j);
                    if (d == '\\' && j + 1 < n) {
                        j++;
                        d = switch (source.charAt(j)) {
                            case 'n' -> '\n';
                            case 't' -> '\t';
                            case 'r' -> '\r';
                            case '0' -> '\0';
                            default -> source.charAt(j);
                        };
                    }
                    sb.append(d);
                    j++;
                }
                if (j >= n) {
                    throw fail("unterminated string");
                }
                tokens.add(new Token(Kind.STR, source.substring(i, j + 1), sb.toString()));
                i = j + 1;
            } else if (c == '\'') {
                if (i + 2 < n && source.charAt(i + 2) == '\'') {
                    tokens.add(new Token(Kind.NUM, source.substring(i, i + 3), (int) source.charAt(i + 1)));
                    i += 3;
                } else {
                    throw fail("bad character literal");
                }
            } else {
                String op = null;
                for (String candidate : new String[]{">>>", "...", "::", "<<", ">>", "<=", ">=", "==", "!=", "&&", "||"}) {
                    if (source.startsWith(candidate, i)) {
                        op = candidate;
                        break;
                    }
                }
                if (op == null) {
                    if ("?@()[],.+-*/%&|^<>=!~".indexOf(c) < 0) {
                        throw fail("unexpected character '" + c + "'");
                    }
                    op = String.valueOf(c);
                }
                tokens.add(new Token(Kind.OP, op, null));
                i += op.length();
            }
        }
        tokens.add(new Token(Kind.END, "end of expression", null));
    }

    private int number(int start) {
        int n = source.length();
        int j = start;
        boolean real = false;
        if (source.startsWith("0x", j) || source.startsWith("0X", j)) {
            j += 2;
            while (j < n && Character.digit(source.charAt(j), 16) >= 0) {
                j++;
            }
        } else {
            while (j < n && (Character.isDigit(source.charAt(j)) || source.charAt(j) == '_')) {
                j++;
            }
            if (j + 1 < n && source.charAt(j) == '.' && Character.isDigit(source.charAt(j + 1))) {
                real = true;
                j++;
                while (j < n && Character.isDigit(source.charAt(j))) {
                    j++;
                }
            }
            if (j + 1 < n && (source.charAt(j) == 'e' || source.charAt(j) == 'E')
                    && (Character.isDigit(source.charAt(j + 1)) || (source.charAt(j + 1) == '-' || source.charAt(j + 1) == '+')
                    && j + 2 < n && Character.isDigit(source.charAt(j + 2)))) {
                real = true;
                j += 2;
                while (j < n && Character.isDigit(source.charAt(j))) {
                    j++;
                }
            }
        }
        String text = source.substring(start, j).replace("_", "");
        Object value;
        char suffix = j < n ? Character.toLowerCase(source.charAt(j)) : ' ';
        try {
            if (suffix == 'l') {
                value = Long.decode(text);
                j++;
            } else if (suffix == 'f') {
                value = Float.parseFloat(text);
                j++;
            } else if (suffix == 'd') {
                value = Double.parseDouble(text);
                j++;
            } else if (real) {
                value = Double.parseDouble(text);
            } else {
                value = Integer.decode(text);
            }
        } catch (NumberFormatException e) {
            throw fail("bad number '" + text + "'");
        }
        tokens.add(new Token(Kind.NUM, source.substring(start, j), value));
        return j;
    }

    private Token peek() {
        return tokens.get(pos);
    }

    private Token peek(int ahead) {
        return tokens.get(Math.min(pos + ahead, tokens.size() - 1));
    }

    private boolean isOp(String text) {
        return peek().kind() == Kind.OP && peek().text().equals(text);
    }

    private boolean isWord(String text) {
        return peek().kind() == Kind.ID && peek().text().equals(text);
    }

    private void expect(String text) {
        if (!isOp(text)) {
            throw fail("expected '" + text + "' but found '" + peek().text() + "'");
        }
        pos++;
    }

    private String identifier() {
        if (peek().kind() != Kind.ID) {
            throw fail("expected a name but found '" + peek().text() + "'");
        }
        return tokens.get(pos++).text();
    }

    private String memberName() {
        if (isOp("?")) {
            pos++;
            return ANY;
        }
        return identifier();
    }

    private Node assignment() {
        Node left = binary(1);
        if (isOp("=")) {
            pos++;
            if (!(left instanceof Member || left instanceof Ident || left instanceof Index || left instanceof Wild)) {
                throw fail("cannot assign to this expression");
            }
            return new Assign(left, assignment());
        }
        return left;
    }

    private static int precedence(String op) {
        return switch (op) {
            case "||" -> 1;
            case "&&" -> 2;
            case "|" -> 3;
            case "^" -> 4;
            case "&" -> 5;
            case "==", "!=" -> 6;
            case "<", ">", "<=", ">=" -> 7;
            case "<<", ">>", ">>>" -> 8;
            case "+", "-" -> 9;
            case "*", "/", "%" -> 10;
            default -> -1;
        };
    }

    private Node binary(int min) {
        Node left = unary();
        while (true) {
            if (isWord("instanceof") && min <= 7) {
                pos++;
                left = new InstanceOf(left, identifier());
                continue;
            }
            Token t = peek();
            int prec = t.kind() == Kind.OP ? precedence(t.text()) : -1;
            if (prec < min) {
                return left;
            }
            if (t.text().equals("&&") || t.text().equals("||")) {
                throw fail("'" + t.text() + "' is not supported");
            }
            pos++;
            left = new Binary(t.text(), left, binary(prec + 1));
        }
    }

    private Node unary() {
        if (isOp("-")) {
            pos++;
            if (peek().kind() == Kind.NUM) {
                Object v = tokens.get(pos++).value();
                return postfix(new Lit(negate(v)));
            }
            return new Unary("-", unary());
        }
        if (isOp("~")) {
            pos++;
            return new Unary("~", unary());
        }
        if (isOp("!")) {
            throw fail("'!' is not supported");
        }
        if (isOp("(") && isCast()) {
            pos++;
            String type = memberName();
            expect(")");
            return new Cast(type, unary());
        }
        return postfix(primary());
    }

    private static Object negate(Object v) {
        if (v instanceof Integer i) {
            return -i;
        }
        if (v instanceof Long l) {
            return -l;
        }
        if (v instanceof Float f) {
            return -f;
        }
        return -(Double) v;
    }

    private boolean isCast() {
        boolean typeToken = peek(1).kind() == Kind.ID || peek(1).kind() == Kind.OP && peek(1).text().equals("?");
        if (!typeToken || !(peek(2).kind() == Kind.OP && peek(2).text().equals(")"))) {
            return false;
        }
        Token after = peek(3);
        if (after.kind() == Kind.ID || after.kind() == Kind.NUM || after.kind() == Kind.STR) {
            return !after.text().equals("instanceof");
        }
        return after.kind() == Kind.OP && (after.text().equals("(") || after.text().equals("?") || after.text().equals("@"));
    }

    private Node postfix(Node base) {
        Node n = base;
        while (true) {
            if (isOp(".")) {
                pos++;
                String name = memberName();
                if (name.equals("class") && n instanceof Ident id) {
                    n = new ClassLit(id.id());
                } else if (isOp("(")) {
                    n = new Call(n, name, arguments());
                } else {
                    n = new Member(n, name);
                }
            } else if (isOp("::")) {
                pos++;
                n = new MethodRef(n, identifier());
            } else if (isOp("[")) {
                pos++;
                Node idx = assignment();
                expect("]");
                n = new Index(n, idx);
            } else {
                return n;
            }
        }
    }

    private List<Node> arguments() {
        expect("(");
        List<Node> out = new ArrayList<>();
        if (isOp(")")) {
            pos++;
            return out;
        }
        while (true) {
            if (isOp("...")) {
                pos++;
                out.add(new Ellipsis());
            } else {
                out.add(assignment());
            }
            if (isOp(",")) {
                pos++;
                continue;
            }
            expect(")");
            return out;
        }
    }

    private Node primary() {
        Token t = peek();
        if (t.kind() == Kind.NUM || t.kind() == Kind.STR) {
            pos++;
            return new Lit(t.value());
        }
        if (t.kind() == Kind.OP) {
            switch (t.text()) {
                case "?" -> {
                    pos++;
                    if (isOp("(")) {
                        return new Call(null, ANY, arguments());
                    }
                    return new Wild();
                }
                case "::" -> {
                    pos++;
                    return new MethodRef(null, identifier());
                }
                case "@" -> {
                    pos++;
                    expect("(");
                    Node inner = assignment();
                    expect(")");
                    return new Capture(inner);
                }
                case "(" -> {
                    pos++;
                    Node inner = assignment();
                    expect(")");
                    return inner;
                }
                default -> throw fail("unexpected '" + t.text() + "'");
            }
        }
        if (t.kind() == Kind.ID) {
            switch (t.text()) {
                case "this" -> {
                    pos++;
                    return new This();
                }
                case "true" -> {
                    pos++;
                    return new Lit(1);
                }
                case "false" -> {
                    pos++;
                    return new Lit(0);
                }
                case "null" -> {
                    pos++;
                    return new Lit(null);
                }
                case "new" -> {
                    pos++;
                    String type = memberName();
                    if (isOp("[")) {
                        pos++;
                        Node size = assignment();
                        expect("]");
                        return new NewArray(type, size);
                    }
                    return new New(type, arguments());
                }
                default -> {
                    pos++;
                    if (isOp("(")) {
                        return new Call(null, t.text(), arguments());
                    }
                    return new Ident(t.text());
                }
            }
        }
        throw fail("unexpected " + t.text());
    }
}
