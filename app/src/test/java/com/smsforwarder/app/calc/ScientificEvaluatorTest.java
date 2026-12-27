package com.smsforwarder.app.calc;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class ScientificEvaluatorTest {

    @Test
    public void evaluatesTrigInDegAndRad() {
        assertEquals("0.5", ScientificEvaluator.evaluate("sin(30)", true));
        assertEquals("1", ScientificEvaluator.evaluate("sin(90)", true));
        assertEquals("0", ScientificEvaluator.evaluate("cos(90)", true));
        assertEquals("1", ScientificEvaluator.evaluate("tan(45)", true));
        assertEquals("1", ScientificEvaluator.evaluate("sin(π/2)", false));
        assertEquals("30", ScientificEvaluator.evaluate("sin⁻¹(0.5)", true));
    }

    @Test
    public void evaluatesLogsPowersRootsAndFactorial() {
        assertEquals("2", ScientificEvaluator.evaluate("log(100)", true));
        assertEquals("1", ScientificEvaluator.evaluate("ln(e)", true));
        assertEquals("8", ScientificEvaluator.evaluate("2^3", true));
        assertEquals("5", ScientificEvaluator.evaluate("√25", true));
        assertEquals("120", ScientificEvaluator.evaluate("5!", true));
        assertEquals("1", ScientificEvaluator.evaluate("0!", true));
    }

    @Test
    public void supportsParenthesesImplicitMulAndAutoClose() {
        assertEquals("14", ScientificEvaluator.evaluate("2(3+4", true));
        assertEquals("12", ScientificEvaluator.evaluate("(1+2)(1+3)", true));
        assertEquals("6.283185307", ScientificEvaluator.evaluate("2π", true));
        assertEquals("0.25", ScientificEvaluator.evaluate("25%", true));
    }

    @Test
    public void rejectsInvalidOperations() {
        assertNull(ScientificEvaluator.evaluate("9÷0", true));
        assertNull(ScientificEvaluator.evaluate("√(-4)", true));
        assertNull(ScientificEvaluator.evaluate("log(0)", true));
        assertNull(ScientificEvaluator.evaluate("(-2)!", true));
        assertNull(ScientificEvaluator.evaluate("", true));
    }
}
