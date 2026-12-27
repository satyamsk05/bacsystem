package com.smsforwarder.app.calc;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * Pure Java scientific expression evaluator supporting basic arithmetic,
 * trig (deg/rad), inverse trig, log10, ln, powers, roots, factorials,
 * parentheses, constants (π, e), percent, and implicit multiplication.
 */
public final class ScientificEvaluator {

    private static final int MAX_FACTORIAL = 170;

    private final String expr;
    private final boolean degrees;
    private int pos;

    private ScientificEvaluator(String expr, boolean degrees) {
        this.expr = expr;
        this.degrees = degrees;
        this.pos = 0;
    }

    /**
     * Evaluates the expression and returns a formatted result string, or null on syntax/math error.
     */
    public static String evaluate(String raw, boolean degrees) {
        if (raw == null) {
            return null;
        }
        String normalized = raw
                .replace(" ", "")
                .replace("×", "*")
                .replace("÷", "/")
                .replace("−", "-")
                .replace("sin⁻¹(", "asin(")
                .replace("cos⁻¹(", "acos(")
                .replace("tan⁻¹(", "atan(");
        if (normalized.isEmpty()) {
            return null;
        }
        // Auto-close any unmatched opening parentheses (like stock Android calculators).
        int open = 0;
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            if (c == '(') open++;
            else if (c == ')' && open > 0) open--;
        }
        if (open > 0) {
            StringBuilder sb = new StringBuilder(normalized);
            for (int i = 0; i < open; i++) sb.append(')');
            normalized = sb.toString();
        }

        try {
            ScientificEvaluator parser = new ScientificEvaluator(normalized, degrees);
            double value = parser.parseExpression();
            if (parser.pos != parser.expr.length()) {
                return null;
            }
            if (Double.isNaN(value) || Double.isInfinite(value)) {
                return null;
            }
            return formatDouble(value);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private double parseExpression() {
        double v = parseTerm();
        while (pos < expr.length()) {
            char c = expr.charAt(pos);
            if (c == '+') {
                pos++;
                v += parseTerm();
            } else if (c == '-') {
                pos++;
                v -= parseTerm();
            } else {
                break;
            }
        }
        return v;
    }

    private double parseTerm() {
        double v = parsePower();
        while (pos < expr.length()) {
            char c = expr.charAt(pos);
            if (c == '*') {
                pos++;
                v *= parsePower();
            } else if (c == '/') {
                pos++;
                double divisor = parsePower();
                if (divisor == 0.0) {
                    throw new ArithmeticException("Division by zero");
                }
                v /= divisor;
            } else if (startsImplicitFactor(c)) {
                v *= parsePower();
            } else {
                break;
            }
        }
        return v;
    }

    private boolean startsImplicitFactor(char c) {
        return c == '(' || c == 'π' || c == 'e' || c == '√' || Character.isLetter(c);
    }

    private double parsePower() {
        double base = parseUnary();
        if (pos < expr.length() && expr.charAt(pos) == '^') {
            pos++;
            double exp = parsePower(); // right-associative
            return Math.pow(base, exp);
        }
        return base;
    }

    private double parseUnary() {
        if (pos < expr.length()) {
            char c = expr.charAt(pos);
            if (c == '+') {
                pos++;
                return parseUnary();
            }
            if (c == '-') {
                pos++;
                return -parseUnary();
            }
            if (c == '√') {
                pos++;
                double val = parsePower();
                if (val < 0.0) {
                    throw new ArithmeticException("Negative sqrt");
                }
                return Math.sqrt(val);
            }
        }
        return parsePostfix();
    }

    private double parsePostfix() {
        double v = parsePrimary();
        while (pos < expr.length()) {
            char c = expr.charAt(pos);
            if (c == '!') {
                pos++;
                v = factorial(v);
            } else if (c == '%') {
                pos++;
                v /= 100.0;
            } else {
                break;
            }
        }
        return v;
    }

    private double parsePrimary() {
        if (pos >= expr.length()) {
            throw new IllegalArgumentException("Unexpected end");
        }
        char c = expr.charAt(pos);
        if (c == '(') {
            pos++;
            double v = parseExpression();
            if (pos >= expr.length() || expr.charAt(pos) != ')') {
                throw new IllegalArgumentException("Missing ')'");
            }
            pos++;
            return v;
        }
        if (c == 'π') {
            pos++;
            return Math.PI;
        }
        if (c == 'e') {
            // Check if followed by "^(" or just Euler's constant.
            pos++;
            return Math.E;
        }
        if (Character.isDigit(c) || c == '.') {
            return parseNumber();
        }
        if (Character.isLetter(c)) {
            return parseFunction();
        }
        throw new IllegalArgumentException("Unexpected char: " + c);
    }

    private double parseNumber() {
        int start = pos;
        boolean seenDot = false;
        while (pos < expr.length()) {
            char c = expr.charAt(pos);
            if (Character.isDigit(c)) {
                pos++;
            } else if (c == '.' && !seenDot) {
                seenDot = true;
                pos++;
            } else {
                break;
            }
        }
        return Double.parseDouble(expr.substring(start, pos));
    }

    private double parseFunction() {
        int start = pos;
        while (pos < expr.length() && Character.isLetter(expr.charAt(pos))) {
            pos++;
        }
        String fn = expr.substring(start, pos);
        double arg;
        if (pos < expr.length() && expr.charAt(pos) == '(') {
            pos++;
            arg = parseExpression();
            if (pos >= expr.length() || expr.charAt(pos) != ')') {
                throw new IllegalArgumentException("Missing ')'");
            }
            pos++;
        } else {
            arg = parseUnary();
        }

        switch (fn) {
            case "sin":
                return cleanTrig(Math.sin(degrees ? Math.toRadians(arg) : arg));
            case "cos":
                return cleanTrig(Math.cos(degrees ? Math.toRadians(arg) : arg));
            case "tan": {
                double rad = degrees ? Math.toRadians(arg) : arg;
                double cos = Math.cos(rad);
                if (Math.abs(cos) < 1e-15) {
                    throw new ArithmeticException("Undefined tan");
                }
                return cleanTrig(Math.tan(rad));
            }
            case "asin": {
                if (arg < -1.0 || arg > 1.0) throw new ArithmeticException("Domain error");
                double r = Math.asin(arg);
                return degrees ? Math.toDegrees(r) : r;
            }
            case "acos": {
                if (arg < -1.0 || arg > 1.0) throw new ArithmeticException("Domain error");
                double r = Math.acos(arg);
                return degrees ? Math.toDegrees(r) : r;
            }
            case "atan": {
                double r = Math.atan(arg);
                return degrees ? Math.toDegrees(r) : r;
            }
            case "log":
                if (arg <= 0.0) throw new ArithmeticException("Domain error");
                return Math.log10(arg);
            case "ln":
                if (arg <= 0.0) throw new ArithmeticException("Domain error");
                return Math.log(arg);
            default:
                throw new IllegalArgumentException("Unknown function: " + fn);
        }
    }

    private static double factorial(double value) {
        if (value < 0.0 || value > MAX_FACTORIAL || Math.floor(value) != value) {
            throw new ArithmeticException("Invalid factorial");
        }
        int n = (int) value;
        double res = 1.0;
        for (int i = 2; i <= n; i++) {
            res *= i;
        }
        return res;
    }

    private static double cleanTrig(double v) {
        return Math.abs(v) < 1e-12 ? 0.0 : v;
    }

    private static String formatDouble(double value) {
        if (Math.abs(value) < 1e-12) {
            return "0";
        }
        BigDecimal bd = BigDecimal.valueOf(value)
                .round(new MathContext(10, RoundingMode.HALF_UP))
                .stripTrailingZeros();
        if (bd.scale() < 0) {
            bd = bd.setScale(0);
        }
        if (bd.signum() == 0) {
            return "0";
        }
        String plain = bd.toPlainString();
        if (plain.length() > 16) {
            return String.format(java.util.Locale.ROOT, "%.8g", value)
                    .replaceAll("\\.?0+(e|$)", "$1");
        }
        return plain;
    }
}
