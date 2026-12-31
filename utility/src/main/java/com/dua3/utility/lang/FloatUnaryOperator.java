package com.dua3.utility.lang;

/**
 * A unary operator that takes a float operand and returns a float result.
 */
@FunctionalInterface
public interface FloatUnaryOperator {

    /**
     * Applies this operator to the given operand.
     *
     * @param operand the operand
     * @return the operator result
     */
    float applyAsFloat(float operand);

    /**
     * Returns a composed operator.
     *
     * @param before the operator to apply before this operator is applied
     * @return a composed operator that first applies the {@code before}
     * operator and then applies this operator
     *
     * @see #andThen(FloatUnaryOperator)
     */
    default FloatUnaryOperator compose(FloatUnaryOperator before) {
        return (float v) -> applyAsFloat(before.applyAsFloat(v));
    }

    /**
     * Returns a composed operator that first applies this operator to
     * its input, and then applies the {@code after} operator to the result.
     *
     * @param after the operator to apply after this operator is applied
     * @return a composed operator that first applies this operator and then
     * applies the {@code after} operator
     *
     * @see #compose(FloatUnaryOperator)
     */
    default FloatUnaryOperator andThen(FloatUnaryOperator after) {
        return (float t) -> after.applyAsFloat(applyAsFloat(t));
    }

    /**
     * Returns a unary operator that always returns its input argument.
     *
     * @return a unary operator that always returns its input argument
     */
    static FloatUnaryOperator identity() {
        return t -> t;
    }
}
