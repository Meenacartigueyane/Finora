package com.finora;

import org.mindrot.jbcrypt.BCrypt;

import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Manages secure admin account initialization (from ADMIN_PASSWORD env var),
 * BCrypt password verification, and server-side admin sessions.
 * Never hardcodes or logs the admin password.
 */
public class AdminAuthService {
    public static final String ADMIN_EMAIL = "admin@finora.com";
    public static final String ADMIN_NAME = "Finora Admin";
    public static final String ADMIN_PASSWORD_ENV = "ADMIN_PASSWORD";

    private static final int BCRYPT_ROUNDS = 12;
    private static final Duration ADMIN_SESSION_DURATION = Duration.ofHours(12);

    private final AdminDAO adminDAO;
    private boolean adminAvailable = false;

    public AdminAuthService(AdminDAO adminDAO) {
        this.adminDAO = adminDAO;
    }

    /**
     * Initializes or synchronizes the admin@finora.com account using ADMIN_PASSWORD.
     * Never crashes normal user operation if ADMIN_PASSWORD is unset and no admin exists yet.
     */
    public void initializeFromEnv() throws SQLException {
        String rawPassword = System.getenv(ADMIN_PASSWORD_ENV);
        if (rawPassword == null || rawPassword.isBlank()) {
            adminAvailable = adminDAO.hasAdminAccount(ADMIN_EMAIL);
            if (!adminAvailable) {
                System.out.println("Admin login is disabled because " + ADMIN_PASSWORD_ENV + " is not set.");
            } else {
                System.out.println("Admin account loaded from database (" + ADMIN_EMAIL + ").");
            }
            return;
        }

        validateAdminPassword(rawPassword);

        Optional<AdminDAO.AdminAccountWithPassword> existing = adminDAO.findAdminByEmail(ADMIN_EMAIL);
        if (existing.isEmpty()) {
            String hash = BCrypt.hashpw(rawPassword, BCrypt.gensalt(BCRYPT_ROUNDS));
            adminDAO.createAdminAccount(ADMIN_NAME, ADMIN_EMAIL, hash);
            adminAvailable = true;
            System.out.println("Admin account initialized securely for " + ADMIN_EMAIL + ".");
            return;
        }

        AdminDAO.AdminAccountWithPassword account = existing.get();
        if (!account.user().isAdmin()) {
            throw new IllegalStateException(
                    "Email " + ADMIN_EMAIL + " is already used by a non-admin account. Refusing to elevate automatically."
            );
        }

        // Only rehash and revoke old sessions when ADMIN_PASSWORD actually changed or account was inactive.
        if (!safeCheckPassword(rawPassword, account.passwordHash())) {
            String newHash = BCrypt.hashpw(rawPassword, BCrypt.gensalt(BCRYPT_ROUNDS));
            adminDAO.updateAdminCredentials(account.user().id(), newHash);
            System.out.println("Admin credentials rotated from " + ADMIN_PASSWORD_ENV + " for " + ADMIN_EMAIL + ".");
        } else {
            System.out.println("Admin account verified for " + ADMIN_EMAIL + ".");
        }
        adminAvailable = true;
    }

    public boolean isAdminAvailable() {
        return adminAvailable;
    }

    public Optional<User> authenticate(String email, String password) throws SQLException {
        String normalizedEmail = AuthController.normalizeEmail(email);
        if (!ADMIN_EMAIL.equals(normalizedEmail) || password == null || password.isEmpty()) {
            return Optional.empty();
        }
        Optional<AdminDAO.AdminAccountWithPassword> found = adminDAO.findAdminByEmail(ADMIN_EMAIL);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        AdminDAO.AdminAccountWithPassword account = found.get();
        if (!account.user().isAdmin() || !account.user().active()) {
            return Optional.empty();
        }
        if (!safeCheckPassword(password, account.passwordHash())) {
            return Optional.empty();
        }
        return Optional.of(account.user());
    }

    public String createSession(long adminId) throws SQLException {
        return adminDAO.createAdminSession(adminId, Instant.now().plus(ADMIN_SESSION_DURATION));
    }

    public Optional<User> resolveSession(String rawToken) throws SQLException {
        return adminDAO.findAdminBySessionToken(rawToken);
    }

    public void logout(String rawToken) throws SQLException {
        adminDAO.deleteSession(rawToken);
    }

    public long sessionMaxAgeSeconds() {
        return ADMIN_SESSION_DURATION.toSeconds();
    }

    static void validateAdminPassword(String password) {
        if (password == null || password.length() < 8) {
            throw new IllegalArgumentException(ADMIN_PASSWORD_ENV + " must be at least 8 characters long.");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException(ADMIN_PASSWORD_ENV + " must be 72 bytes or fewer.");
        }
    }

    static boolean safeCheckPassword(String password, String hash) {
        if (hash == null || hash.isBlank()) {
            return false;
        }
        try {
            return BCrypt.checkpw(password, hash);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
