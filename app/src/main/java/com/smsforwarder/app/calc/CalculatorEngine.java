package com.smsforwarder.app.calc;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * Small, dependency-free calculator state machine used by the calculator-styled main screen.
 *
 * It supports the buttons visible in the UI: digits, 00, decimal point, + − × ÷, %,
 * backspace, AC and =. Arithmetic uses BigDecimal so 0.1 + 0.2 shows 0.3 instead of
 * floating point noise.
 */
public class CalculatorEngine {

    public static final String OP_ADD = "+";
    public static final String OP_SUB = "−";
    public static final String OP_MUL = "×";
    public static final String OP_DIV = "÷";

    private static final int MAX_INPUT_DIGITS = 15;
    private static final MathContext MC = new MathContext(12, RoundingMode.HALF_UP);
    private static final String ERROR_TEXT = "Error";

    private final StringBuilder entry = new StringBuilder();
    private BigDecimal accumulator;
    private String pendingOp;
    private boolean justEvaluated;
    private boolean error;

    private BigDecimal lastOperand;
    private String lastOp;
    private String expression = "";

    // ------------------------------------------------------------------------------------
    // Buttons
    // ------------------------------------------------------------------------------------

    public void inputDigit(String digit) {
        if (digit == null || digit.isEmpty()) {
            return;
        }
        if (error || justEvaluated) {
            clear();
        }
        char d = digit.charAt(0);
        if (d < '0' || d > '9') {
            return;
        }
        if ("0".equals(entry.toString())) {
            entry.setLength(0);
        }
        if (digitCount() >= MAX_INPUT_DIGITS) {
            return;
        }
        entry.append(d);
    }

    public void inputDoubleZero() {
        if (error || justEvaluated) {
            clear();
        }
        if (entry.length() == 0 || "0".equals(entry.toString())) {
            entry.setLength(0);
            entry.append('0');
            return;
        }
        if (digitCount() + 2 <= MAX_INPUT_DIGITS) {
            entry.append("00");
        } else if (digitCount() + 1 <= MAX_INPUT_DIGITS) {
            entry.append('0');
        }
    }

    public void inputDecimal() {
        if (error || justEvaluated) {
            clear();
        }
        if (entry.indexOf(".") >= 0) {
            return;
        }
        if (entry.length() == 0) {
            entry.append('0');
        }
        entry.append('.');
    }

    public void inputOperator(String op) {
        if (error || !isOperator(op)) {
            return;
        }
        if (pendingOp != null) {
            if (entry.length() > 0) {
                BigDecimal result = apply(accumulator, currentValue(), pendingOp);
                if (result == null) {
                    enterError();
                    return;
                }
                accumulator = result;
                entry.setLength(0);
            }
            pendingOp = op;
        } else {
            if (entry.length() > 0) {
                accumulator = currentValue();
                entry.setLength(0);
            } else if (accumulator == null) {
                accumulator = BigDecimal.ZERO;
            }
            pendingOp = op;
        }
        justEvaluated = false;
        lastOp = null;
        lastOperand = null;
        expression = format(accumulator) + " " + pendingOp;
    }

    public void percent() {
        if (error) {
            return;
        }
        if (entry.length() > 0) {
            BigDecimal value = currentValue();
            if (accumulator != null && (OP_ADD.equals(pendingOp) || OP_SUB.equals(pendingOp))) {
                value = accumulator.multiply(value, MC).divide(new BigDecimal("100"), MC);
            } else {
                value = value.divide(new BigDecimal("100"), MC);
            }
            entry.setLength(0);
            entry.append(format(value));
            return;
        }
        if (justEvaluated && accumulator != null) {
            accumulator = accumulator.divide(new BigDecimal("100"), MC);
        }
    }

    public void equals() {
        if (error) {
            return;
        }
        if (pendingOp != null) {
            BigDecimal left = accumulator != null ? accumulator : BigDecimal.ZERO;
            BigDecimal right = entry.length() > 0 ? currentValue() : left;
            BigDecimal result = apply(left, right, pendingOp);
            if (result == null) {
                enterError();
                return;
            }
            expression = format(left) + " " + pendingOp + " " + format(right) + " =";
            lastOp = pendingOp;
            lastOperand = right;
            pendingOp = null;
            accumulator = result;
            entry.setLength(0);
            justEvaluated = true;
        } else if (justEvaluated && lastOp != null && accumulator != null) {
            BigDecimal left = accumulator;
            BigDecimal result = apply(left, lastOperand, lastOp);
            if (result == null) {
                enterError();
                return;
            }
            expression = format(left) + " " + lastOp + " " + format(lastOperand) + " =";
            accumulator = result;
        } else if (entry.length() > 0) {
            accumulator = currentValue();
            expression = format(accumulator) + " =";
            entry.setLength(0);
            justEvaluated = true;
            lastOp = null;
            lastOperand = null;
        }
    }

    public void backspace() {
        if (error) {
            clear();
            return;
        }
        if (justEvaluated) {
            return;
        }
        if (entry.length() > 0) {
            entry.deleteCharAt(entry.length() - 1);
            return;
        }
        if (pendingOp != null) {
            // Cancel the pending operator and bring the left operand back for editing.
            pendingOp = null;
            expression = "";
            if (accumulator != null) {
                entry.append(format(accumulator));
                accumulator = null;
            }
            lastOp = null;
            lastOperand = null;
        }
    }

    public void clear() {
        entry.setLength(0);
        accumulator = null;
        pendingOp = null;
        justEvaluated = false;
        error = false;
        lastOperand = null;
        lastOp = null;
        expression = "";
    }

    // ------------------------------------------------------------------------------------
    // Display state
    // ------------------------------------------------------------------------------------

    public String getDisplay() {
        if (error) {
            return ERROR_TEXT;
        }
        if (entry.length() > 0) {
            return entry.toString();
        }
        if (accumulator != null) {
            return format(accumulator);
        }
        return "";
    }

    public String getExpression() {
        return error ? "" : expression;
    }

    public boolean isCursorVisible() {
        return !error && !justEvaluated;
    }

    public boolean isError() {
        return error;
    }

    // ------------------------------------------------------------------------------------
    // Internals
    // ------------------------------------------------------------------------------------

    private void enterError() {
        entry.setLength(0);
        accumulator = null;
        pendingOp = null;
        lastOperand = null;
        lastOp = null;
        expression = "";
        justEvaluated = false;
        error = true;
    }

    private int digitCount() {
        int count = 0;
        for (int i = 0; i < entry.length(); i++) {
            if (Character.isDigit(entry.charAt(i))) {
                count++;
            }
        }
        return count;
    }

    private BigDecimal currentValue() {
        String text = entry.toString();
        if (text.endsWith(".")) {
            text = text.substring(0, text.length() - 1);
        }
        if (text.isEmpty()) {
            return BigDecimal.ZERO;
        }
        return new BigDecimal(text);
    }

    private static boolean isOperator(String op) {
        return OP_ADD.equals(op) || OP_SUB.equals(op) || OP_MUL.equals(op) || OP_DIV.equals(op);
    }

    /**
     * @return the result, or null when the operation is invalid (division by zero).
     */
    private static BigDecimal apply(BigDecimal left, BigDecimal right, String op) {
        BigDecimal a = left == null ? BigDecimal.ZERO : left;
        BigDecimal b = right == null ? BigDecimal.ZERO : right;
        if (OP_ADD.equals(op)) {
            return a.add(b, MC);
        }
        if (OP_SUB.equals(op)) {
            return a.subtract(b, MC);
        }
        if (OP_MUL.equals(op)) {
            return a.multiply(b, MC);
        }
        if (OP_DIV.equals(op)) {
            if (b.signum() == 0) {
                return null;
            }
            return a.divide(b, MC);
        }
        return null;
    }

    private static String format(BigDecimal value) {
        if (value == null) {
            return "";
        }
        BigDecimal stripped = value.stripTrailingZeros();
        if (stripped.scale() < 0) {
            stripped = stripped.setScale(0);
        }
        if (stripped.signum() == 0) {
            return "0";
        }
        String text = stripped.toPlainString();
        // Keep absurdly small results from creating an unreadably wide line.
        if (text.length() > 18) {
            text = stripped.round(new MathContext(8, RoundingMode.HALF_UP)).stripTrailingZeros().toPlainString();
        }
        return text;
    }
}
