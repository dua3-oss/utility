package com.dua3.utility.lang;

/**
 * A binary operator that takes two float operands and returns a float result.
 */
@FunctionalInterface
public interface FloatBinaryOperator {
    /**
     * Applies this operator to the given operands.
     *
     * @param left the first operand
     * @param right the second operand
     * @return the operator result
     */
    float applyAsFloat(float left, float right);
}
