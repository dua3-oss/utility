package com.dua3.utility.lang;

/**
 * A function that accepts a float value as argument and produces a result.
 *
 * @param <R> the type of the result of the function
 */
@FunctionalInterface
public interface FloatFunction<R> {

    /**
     * Applies this function to the given argument.
     *
     * @param value the function argument
     * @return the function result
     */
    R apply(float value);
}
