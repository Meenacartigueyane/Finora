package com.finora;

/**
 * Safe public user representation exposed in sessions and API responses.
 * Never includes the password hash.
 */
public record User(
        long id,
        String name,
        String email,
        String role,
        boolean active
) {
    public static final String ROLE_USER = "USER";
    public static final String ROLE_ADMIN = "ADMIN";

    public User(long id, String name, String email) {
        this(id, name, email, ROLE_USER, true);
    }

    public boolean isAdmin() {
        return ROLE_ADMIN.equalsIgnoreCase(role);
    }
}
