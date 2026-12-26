package com.smsforwarder.app.calc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CalculatorEngineTest {

    private static void type(CalculatorEngine engine, String digits) {
        for (int i = 0; i < digits.length(); i++) {
            engine.inputDigit(String.valueOf(digits.charAt(i)));
        }
    }

    @Test
    public void startsBlankWithVisibleCursor() {
        CalculatorEngine engine = new CalculatorEngine();
        assertEquals("", engine.getDisplay());
        assertEquals("", engine.getExpression());
        assertTrue(engine.isCursorVisible());
        assertFalse(engine.isError());
    }

    @Test
    public void addsTwoNumbers() {
        CalculatorEngine engine = new CalculatorEngine();
        type(engine, "12");
        engine.inputOperator(CalculatorEngine.OP_ADD);
        type(engine, "30");
        engine.equals();
        assertEquals("42", engine.getDisplay());
        assertEquals("12 + 30 =", engine.getExpression());
        assertFalse(engine.isCursorVisible());
    }

    @Test
    public void decimalArithmeticIsExact() {
        CalculatorEngine engine = new CalculatorEngine();
        engine.inputDigit("0");
        engine.inputDecimal();
        engine.inputDigit("1");
        engine.inputOperator(CalculatorEngine.OP_ADD);
        engine.inputDigit("0");
        engine.inputDecimal();
        engine.inputDigit("2");
        engine.equals();
        assertEquals("0.3", engine.getDisplay());
    }

    @Test
    public void chainedOperationsUseRunningResult() {
        CalculatorEngine engine = new CalculatorEngine();
        type(engine, "2");
        engine.inputOperator(CalculatorEngine.OP_ADD);
        type(engine, "3");
        engine.inputOperator(CalculatorEngine.OP_MUL);
        assertEquals("5", engine.getDisplay());
        type(engine, "4");
        engine.equals();
        assertEquals("20", engine.getDisplay());
        assertEquals("5 × 4 =", engine.getExpression());
    }

    @Test
    public void divisionByZeroShowsErrorAndNextDigitRecovers() {
        CalculatorEngine engine = new CalculatorEngine();
        type(engine, "9");
        engine.inputOperator(CalculatorEngine.OP_DIV);
        type(engine, "0");
        engine.equals();
        assertEquals("Error", engine.getDisplay());
        assertTrue(engine.isError());
        assertFalse(engine.isCursorVisible());

        engine.inputDigit("7");
        assertEquals("7", engine.getDisplay());
        assertFalse(engine.isError());
    }

    @Test
    public void percentWorksAloneAndWithAddition() {
        CalculatorEngine engine = new CalculatorEngine();
        type(engine, "50");
        engine.percent();
        assertEquals("0.5", engine.getDisplay());

        engine.clear();
        type(engine, "200");
        engine.inputOperator(CalculatorEngine.OP_ADD);
        type(engine, "10");
        engine.percent();
        assertEquals("20", engine.getDisplay());
        engine.equals();
        assertEquals("220", engine.getDisplay());
    }

    @Test
    public void backspaceRemovesDigitsThenPendingOperator() {
        CalculatorEngine engine = new CalculatorEngine();
        type(engine, "123");
        engine.backspace();
        assertEquals("12", engine.getDisplay());
        engine.backspace();
        engine.backspace();
        assertEquals("", engine.getDisplay());

        engine.inputOperator(CalculatorEngine.OP_MUL); // blank starts from 0: "0 ×"
        type(engine, "5");
        engine.backspace();
        assertEquals("0", engine.getDisplay());
        engine.backspace(); // cancels the operator and brings 0 back for editing
        assertEquals("0", engine.getDisplay());
        engine.backspace();
        assertEquals("", engine.getDisplay());
    }

    @Test
    public void repeatedEqualsRepeatsLastOperation() {
        CalculatorEngine engine = new CalculatorEngine();
        type(engine, "5");
        engine.inputOperator(CalculatorEngine.OP_ADD);
        type(engine, "3");
        engine.equals();
        assertEquals("8", engine.getDisplay());
        engine.equals();
        assertEquals("11", engine.getDisplay());
    }

    @Test
    public void typingAfterEqualsStartsFreshEntry() {
        CalculatorEngine engine = new CalculatorEngine();
        type(engine, "2");
        engine.inputOperator(CalculatorEngine.OP_MUL);
        type(engine, "6");
        engine.equals();
        assertEquals("12", engine.getDisplay());
        type(engine, "9");
        assertEquals("9", engine.getDisplay());
        assertEquals("", engine.getExpression());
    }

    @Test
    public void doubleZeroAndDecimalPrefixRules() {
        CalculatorEngine engine = new CalculatorEngine();
        engine.inputDoubleZero();
        assertEquals("0", engine.getDisplay());
        type(engine, "5");
        engine.inputDoubleZero();
        assertEquals("500", engine.getDisplay());

        engine.clear();
        engine.inputDoubleZero();
        engine.inputDecimal();
        assertEquals("0.", engine.getDisplay());
        engine.inputDigit("5");
        assertEquals("0.5", engine.getDisplay());
        engine.inputDecimal();
        assertEquals("0.5", engine.getDisplay());
    }
}
