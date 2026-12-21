package com.notonotes.app;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Evaluates note calculations without executing scripts. */
public final class TemplateEngine {
    enum ErrorCode {
        UNTERMINATED_EXPRESSION,
        UNEXPECTED_INPUT,
        EXPECTED_CLOSING_PARENTHESIS,
        EXPECTED_EXPRESSION,
        UNTERMINATED_STRING,
        EXPECTED_VARIABLE,
        DATE_NO_ARGUMENTS,
        UNDEFINED_VARIABLE,
        INVALID_EXPRESSION,
        OPERATOR_NEEDS_NUMBERS,
        DIVISION_BY_ZERO
    }

    static final class TemplateException extends IllegalArgumentException {
        final ErrorCode code;
        final Object[] args;
        final int line;

        TemplateException(ErrorCode code, int line, Object... args) {
            super(defaultMessage(code, line, args));
            this.code = code;
            this.line = line;
            this.args = args;
        }

        TemplateException withLine(int line) {
            return new TemplateException(code, line, args);
        }

        private static String defaultMessage(ErrorCode code, int line, Object[] args) {
            String message;
            switch (code) {
                case UNTERMINATED_EXPRESSION:
                    message = "Unterminated expression";
                    break;
                case UNEXPECTED_INPUT:
                    message = "Unexpected input at column " + args[0];
                    break;
                case EXPECTED_CLOSING_PARENTHESIS:
                    message = "Expected closing parenthesis";
                    break;
                case EXPECTED_EXPRESSION:
                    message = "Expected expression";
                    break;
                case UNTERMINATED_STRING:
                    message = "Unterminated string";
                    break;
                case EXPECTED_VARIABLE:
                    message = "Expected variable";
                    break;
                case DATE_NO_ARGUMENTS:
                    message = "date() expects no arguments";
                    break;
                case UNDEFINED_VARIABLE:
                    message = "Undefined variable: " + args[0];
                    break;
                case INVALID_EXPRESSION:
                    message = "Invalid expression: " + args[0];
                    break;
                case OPERATOR_NEEDS_NUMBERS:
                    message = "Operator needs numbers";
                    break;
                default:
                    message = "Division by zero";
                    break;
            }
            return line > 0 ? "Line " + line + ": " + message : message;
        }
    }

    private static final Pattern ASSIGNMENT = Pattern.compile("^\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*=\\s*(.+?)\\s*$");
    private static final Pattern VARIABLE = Pattern.compile("\\b([A-Za-z_][A-Za-z0-9_]*)\\b");
    private static final Pattern DATE_ASSIGNMENT = Pattern.compile("^\\s*date\\(([^)]*)\\)\\s*=\\s*([\\\"'])(.*?)\\2\\s*$");

    public String render(String source) {
        Map<String, Object> values = new HashMap<>();
        StringBuilder output = new StringBuilder();
        String[] lines = source.split("\\n", -1);
        for (int line = 0; line < lines.length; line++) {
            if (line > 0) output.append('\n');
            try {
                output.append(evaluateLine(lines[line], values));
            } catch (TemplateException error) {
                throw error.withLine(line + 1);
            }
        }
        return output.toString();
    }

    static String assignmentName(String source) {
        Matcher match = ASSIGNMENT.matcher(source);
        return match.matches() ? match.group(1) : null;
    }

    String evaluateLine(String line, Map<String, Object> values) {
        StringBuilder output = new StringBuilder();
        Matcher assignment = ASSIGNMENT.matcher(line);
        Matcher date = DATE_ASSIGNMENT.matcher(line);
        if (date.matches()) {
            String selected = date.group(1).trim();
            output.append(selected.isEmpty() ? java.time.LocalDate.now().toString() : selected)
                    .append(" = ").append(date.group(3));
        } else if (line.trim().startsWith("$sch(")) {
            output.append(line);
        } else if (assignment.matches()) {
            Object value = new Parser(assignment.group(2), values).parse();
            values.put(assignment.group(1), value);
            output.append(assignment.group(1)).append(" = ").append(format(value));
        } else {
            renderLine(line, values, output);
        }
        return output.toString();
    }

    private void renderLine(String line, Map<String, Object> values, StringBuilder output) {
        int index = 0;
        while (index < line.length()) {
            int expression = line.indexOf("{{", index);
            Matcher variable = VARIABLE.matcher(line);
            boolean found = variable.find(index);
            if (expression >= 0 && (!found || expression < variable.start())) {
                output.append(line, index, expression);
                int end = line.indexOf("}}", expression + 2);
                if (end < 0) throw new TemplateException(ErrorCode.UNTERMINATED_EXPRESSION, 0);
                output.append(format(new Parser(line.substring(expression + 2, end), values).parse()));
                index = end + 2;
            } else if (found) {
                output.append(line, index, variable.start());
                if (variable.group(1).equals("date") && line.startsWith("date()", variable.start())) {
                    output.append(java.time.LocalDate.now());
                    index = variable.end() + 2;
                    continue;
                }
                if (!values.containsKey(variable.group(1))) {
                    output.append(line, variable.start(), variable.end());
                    index = variable.end();
                    continue;
                }
                output.append(format(values.get(variable.group(1))));
                index = variable.end();
            } else {
                output.append(line.substring(index));
                break;
            }
        }
    }

    private static String format(Object value) {
        if (value == null) return "";
        if (!(value instanceof Number)) return value.toString();
        DecimalFormat format = new DecimalFormat("#,##0.###############", DecimalFormatSymbols.getInstance(new Locale("id", "ID")));
        return format.format(value);
    }

    private static final class Parser {
        private final String source;
        private final Map<String, Object> values;
        private int position;

        Parser(String source, Map<String, Object> values) { this.source = source; this.values = values; }
        Object parse() {
            Object result = additive();
            whitespace();
            if (position != source.length()) {
                throw new TemplateException(ErrorCode.UNEXPECTED_INPUT, 0, position + 1);
            }
            return result;
        }
        Object additive() {
            Object left = multiply();
            while (true) {
                if (take('+')) left = apply('+', left, multiply());
                else if (take('-')) left = apply('-', left, multiply());
                else return left;
            }
        }
        Object multiply() {
            Object left = unary();
            while (true) {
                if (take('*')) left = apply('*', left, unary());
                else if (take('/')) left = apply('/', left, unary());
                else if (take('%')) left = apply('%', left, unary());
                else return left;
            }
        }
        Object unary() {
            if (take('+')) return number(unary());
            if (take('-')) return -number(unary());
            if (take('(')) {
                Object result = additive();
                if (!take(')')) {
                    throw new TemplateException(ErrorCode.EXPECTED_CLOSING_PARENTHESIS, 0);
                }
                return result;
            }
            whitespace();
            if (position >= source.length()) {
                throw new TemplateException(ErrorCode.EXPECTED_EXPRESSION, 0);
            }
            char start = source.charAt(position);
            if (start == '"' || start == '\'') {
                position++;
                StringBuilder text = new StringBuilder();
                while (position < source.length() && source.charAt(position) != start) {
                    char c = source.charAt(position++);
                    if (c == '\\' && position < source.length()) c = source.charAt(position++);
                    text.append(c);
                }
                if (position == source.length()) {
                    throw new TemplateException(ErrorCode.UNTERMINATED_STRING, 0);
                }
                position++;
                return text.toString();
            }
            if (Character.isLetter(start) || start == '_') {
                Matcher match = VARIABLE.matcher(source);
                if (!match.find(position) || match.start() != position) {
                    throw new TemplateException(ErrorCode.EXPECTED_VARIABLE, 0);
                }
                position = match.end();
                if (match.group(1).equals("date") && take('(')) {
                    if (!take(')')) {
                        throw new TemplateException(ErrorCode.DATE_NO_ARGUMENTS, 0);
                    }
                    return java.time.LocalDate.now().toString();
                }
                if (match.group(1).equals("true")) return true;
                if (match.group(1).equals("false")) return false;
                if (match.group(1).equals("null")) return null;
                if (!values.containsKey(match.group(1))) {
                    throw new TemplateException(ErrorCode.UNDEFINED_VARIABLE, 0, match.group(1));
                }
                return values.get(match.group(1));
            }
            int begin = position;
            while (position < source.length() && (Character.isLetterOrDigit(source.charAt(position)) || source.charAt(position) == '.')) position++;
            String token = source.substring(begin, position);
            try { return Double.parseDouble(token); }
            catch (NumberFormatException e) {
                throw new TemplateException(ErrorCode.INVALID_EXPRESSION, 0, token);
            }
        }
        private static String formatDate(String date) { return date; }
        boolean take(char c) {
            whitespace();
            if (position < source.length() && source.charAt(position) == c) { position++; return true; }
            return false;
        }
        void whitespace() { while (position < source.length() && Character.isWhitespace(source.charAt(position))) position++; }
        double number(Object value) {
            if (!(value instanceof Number)) {
                throw new TemplateException(ErrorCode.OPERATOR_NEEDS_NUMBERS, 0);
            }
            return ((Number) value).doubleValue();
        }
        Object apply(char operator, Object left, Object right) {
            if (operator == '+' && left instanceof String && right instanceof String) return (String) left + right;
            double a = number(left), b = number(right);
            if ((operator == '/' || operator == '%') && b == 0) {
                throw new TemplateException(ErrorCode.DIVISION_BY_ZERO, 0);
            }
            switch (operator) {
                case '+': return a + b;
                case '-': return a - b;
                case '*': return a * b;
                case '/': return a / b;
                default: return ((a % b) + Math.abs(b)) % Math.abs(b);
            }
        }
    }
}
