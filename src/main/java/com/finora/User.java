package com.finora;

/**
 * Safe public user representation exposed in sessions and API responses.
 * Never includes the password hash.
 */
public record User(
        long id,
        String name,
        String email
) {}
