package com.dua3.utility.lang;

/**
 * A function that accepts a value of type T as argument and produces a float result.
 * @param <T> the type of the input to the function
 */
@FunctionalInterface
public interface ToFloatFunction<T> {

    /**
     * Applies this function to the given argument.
     *
     * @param value the function argument
     * @return the function result
     */
    float applyAsFloat(T value);
}
