package com.finora;

import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.UnauthorizedResponse;
import org.mindrot.jbcrypt.BCrypt;

import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Handles user registration, login, logout, session cookies, and API authentication middleware.
 */
public class AuthController {
    public static final String SESSION_COOKIE = "FINORA_SESSION";
    public static final String CURRENT_USER_ATTR = "currentUser";

    private static final int BCRYPT_ROUNDS = 12;
    private static final Duration SESSION_DURATION = Duration.ofDays(7);
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private static final Set<String> PUBLIC_API_PATHS = Set.of(
            "/api/health",
            "/api/auth/register",
            "/api/auth/login",
            "/api/auth/logout",
            "/api/auth/me"
    );

    private final UserDAO userDAO;
    private final boolean secureCookie;

    public AuthController(UserDAO userDAO, boolean secureCookie) {
        this.userDAO = userDAO;
        this.secureCookie = secureCookie;
    }

    public void registerRoutes(Javalin app) {
        // Authenticate every protected /api/* route before any controller handler runs.
        app.before("/api/*", this::authenticateRequest);

        app.before("/api/auth/register", ctx -> {
            if ("POST".equals(ctx.method().name())) {
                requireJson(ctx);
            }
        });
        app.before("/api/auth/login", ctx -> {
            if ("POST".equals(ctx.method().name())) {
                requireJson(ctx);
            }
        });

        app.post("/api/auth/register", this::register);
        app.post("/api/auth/login", this::login);
        app.post("/api/auth/logout", this::logout);
        app.get("/api/auth/me", this::me);

        app.exception(UnauthorizedResponse.class, (e, ctx) ->
                ctx.status(401).json(Map.of("message", e.getMessage() == null ? "Please log in to continue." : e.getMessage()))
        );
        app.exception(UserDAO.DuplicateEmailException.class, (e, ctx) ->
                ctx.status(409).json(Map.of("message", e.getMessage()))
        );
    }

    private void authenticateRequest(Context ctx) throws SQLException {
        if ("OPTIONS".equals(ctx.method().name())) {
            return;
        }
        String path = ctx.path();
        if (path.startsWith("/api/admin/") || PUBLIC_API_PATHS.contains(path)) {
            return;
        }
        User user = resolveSessionUser(ctx)
                .orElseThrow(() -> new UnauthorizedResponse("Please log in to continue."));
        ctx.attribute(CURRENT_USER_ATTR, user);
    }

    private void register(Context ctx) throws SQLException {
        RegisterRequest req = ctx.bodyAsClass(RegisterRequest.class);
        String name = req.name() == null ? "" : req.name().trim();
        String email = normalizeEmail(req.email());
        String password = req.password() == null ? "" : req.password();
        String confirmPassword = req.confirmPassword() == null ? "" : req.confirmPassword();

        validateRegistration(name, email, password, confirmPassword);
        if (AdminAuthService.ADMIN_EMAIL.equals(email)) {
            throw new IllegalArgumentException("This email address is reserved and cannot be registered.");
        }

        String hash = BCrypt.hashpw(password, BCrypt.gensalt(BCRYPT_ROUNDS));
        User created = userDAO.createUser(name, email, hash);

        issueSessionCookie(ctx, created.id());
        ctx.status(201).json(Map.of(
                "user", created,
                "message", "Account created successfully."
        ));
    }

    private void login(Context ctx) throws SQLException {
        LoginRequest req = ctx.bodyAsClass(LoginRequest.class);
        String email = normalizeEmail(req.email());
        String password = req.password() == null ? "" : req.password();

        if (email.isEmpty() || password.isEmpty()) {
            throw new IllegalArgumentException("Enter both email and password.");
        }

        Optional<UserDAO.UserWithPassword> found = userDAO.findByEmail(email);
        if (found.isEmpty()
                || found.get().user().isAdmin()
                || !safeCheckPassword(password, found.get().passwordHash())) {
            ctx.status(401).json(Map.of("message", "Invalid email or password."));
            return;
        }

        User user = found.get().user();
        if (!user.active()) {
            ctx.status(403).json(Map.of("message", "Your account has been deactivated. Contact the administrator."));
            return;
        }

        // Always rotate/issue a fresh session token on login to prevent session fixation.
        String oldToken = ctx.cookie(SESSION_COOKIE);
        if (oldToken != null && !oldToken.isBlank()) {
            userDAO.deleteSession(oldToken);
        }
        issueSessionCookie(ctx, user.id());
        ctx.json(Map.of(
                "user", user,
                "message", "Logged in successfully."
        ));
    }

    private void logout(Context ctx) throws SQLException {
        String token = ctx.cookie(SESSION_COOKIE);
        if (token != null && !token.isBlank()) {
            userDAO.deleteSession(token);
        }
        clearSessionCookie(ctx);
        ctx.json(Map.of("message", "Logged out successfully."));
    }

    private void me(Context ctx) throws SQLException {
        Optional<User> user = resolveSessionUser(ctx);
        if (user.isEmpty()) {
            ctx.status(401).json(Map.of("message", "Not authenticated."));
            return;
        }
        ctx.json(Map.of("user", user.get()));
    }

    private Optional<User> resolveSessionUser(Context ctx) throws SQLException {
        String token = ctx.cookie(SESSION_COOKIE);
        return userDAO.findUserBySessionToken(token);
    }

    private void issueSessionCookie(Context ctx, long userId) throws SQLException {
        Instant expiresAt = Instant.now().plus(SESSION_DURATION);
        String token = userDAO.createSession(userId, expiresAt);
        long maxAgeSeconds = SESSION_DURATION.toSeconds();
        String header = SESSION_COOKIE + "=" + token
                + "; Path=/; HttpOnly; SameSite=Lax; Max-Age=" + maxAgeSeconds
                + (secureCookie ? "; Secure" : "");
        ctx.res().addHeader("Set-Cookie", header);
    }

    private void clearSessionCookie(Context ctx) {
        String header = SESSION_COOKIE + "=; Path=/; HttpOnly; SameSite=Lax; Max-Age=0"
                + (secureCookie ? "; Secure" : "");
        ctx.res().addHeader("Set-Cookie", header);
    }

    static User currentUser(Context ctx) {
        User user = ctx.attribute(CURRENT_USER_ATTR);
        if (user == null) {
            throw new UnauthorizedResponse("Please log in to continue.");
        }
        return user;
    }

    static long currentUserId(Context ctx) {
        return currentUser(ctx).id();
    }

    static void validateRegistration(String name, String email, String password, String confirmPassword) {
        if (name.length() < 2 || name.length() > 100) {
            throw new IllegalArgumentException("Enter a name between 2 and 100 characters.");
        }
        if (email.isEmpty() || email.length() > 255 || !EMAIL_PATTERN.matcher(email).matches()) {
            throw new IllegalArgumentException("Enter a valid email address.");
        }
        if (password.length() < 8) {
            throw new IllegalArgumentException("Password must be at least 8 characters long.");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Password must be 72 bytes or fewer.");
        }
        if (!password.equals(confirmPassword)) {
            throw new IllegalArgumentException("Passwords do not match.");
        }
    }

    static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    private boolean safeCheckPassword(String password, String hash) {
        if (hash == null || hash.isBlank()) {
            return false;
        }
        try {
            return BCrypt.checkpw(password, hash);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private void requireJson(Context ctx) {
        String contentType = ctx.contentType();
        if (contentType == null || !contentType.toLowerCase().startsWith("application/json")) {
            throw new IllegalArgumentException("Send JSON with Content-Type: application/json.");
        }
    }

    public record RegisterRequest(String name, String email, String password, String confirmPassword) {}

    public record LoginRequest(String email, String password) {}
}
