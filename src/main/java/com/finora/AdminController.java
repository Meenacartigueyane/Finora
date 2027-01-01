package com.finora;

import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.ForbiddenResponse;
import io.javalin.http.UnauthorizedResponse;

import java.sql.SQLException;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Registers separate admin authentication routes, page guards, and read-only
 * user monitoring / account-status APIs.
 */
public class AdminController {
    public static final String ADMIN_SESSION_COOKIE = "FINORA_ADMIN_SESSION";
    public static final String CURRENT_ADMIN_ATTR = "currentAdmin";

    private static final Set<String> PUBLIC_ADMIN_API_PATHS = Set.of(
            "/api/admin/auth/login",
            "/api/admin/auth/logout",
            "/api/admin/auth/me"
    );

    private final AdminDAO adminDAO;
    private final AdminAuthService adminAuthService;
    private final UserDAO userDAO;
    private final boolean secureCookie;

    public AdminController(AdminDAO adminDAO, AdminAuthService adminAuthService, UserDAO userDAO, boolean secureCookie) {
        this.adminDAO = adminDAO;
        this.adminAuthService = adminAuthService;
        this.userDAO = userDAO;
        this.secureCookie = secureCookie;
    }

    public void registerRoutes(Javalin app) {
        // Protect the admin dashboard HTML page itself before static file serving.
        app.before("/admin-dashboard.html", this::guardAdminPage);

        // Protect every /api/admin/* endpoint except admin auth endpoints.
        app.before("/api/admin/*", this::authenticateAdminRequest);

        app.before("/api/admin/auth/login", ctx -> {
            if ("POST".equals(ctx.method().name())) {
                requireJson(ctx);
            }
        });
        app.before("/api/admin/users/*/status", ctx -> {
            if ("PUT".equals(ctx.method().name())) {
                requireJson(ctx);
            }
        });

        app.post("/api/admin/auth/login", this::login);
        app.post("/api/admin/auth/logout", this::logout);
        app.get("/api/admin/auth/me", this::me);

        app.get("/api/admin/stats", this::stats);
        app.get("/api/admin/users", this::listUsers);
        app.get("/api/admin/users/{id}", this::userDetail);
        app.get("/api/admin/users/{id}/transactions", this::userTransactions);
        app.get("/api/admin/users/{id}/budgets", this::userBudgets);
        app.put("/api/admin/users/{id}/status", this::updateUserStatus);

        app.exception(ForbiddenResponse.class, (e, ctx) ->
                ctx.status(403).json(Map.of("message", e.getMessage() == null ? "Forbidden." : e.getMessage()))
        );
    }

    private void guardAdminPage(Context ctx) throws SQLException {
        Optional<User> admin = resolveAdmin(ctx);
        if (admin.isEmpty()) {
            ctx.redirect("/admin-login.html");
            ctx.skipRemainingHandlers();
        }
    }

    private void authenticateAdminRequest(Context ctx) throws SQLException {
        if ("OPTIONS".equals(ctx.method().name())) {
            return;
        }
        String path = ctx.path();
        if (PUBLIC_ADMIN_API_PATHS.contains(path)) {
            return;
        }
        Optional<User> admin = resolveAdmin(ctx);
        if (admin.isPresent()) {
            ctx.attribute(CURRENT_ADMIN_ATTR, admin.get());
            return;
        }
        // Distinguish normal logged-in users (403 Forbidden) from anonymous callers (401 Unauthorized).
        String userToken = ctx.cookie(AuthController.SESSION_COOKIE);
        if (userToken != null && !userToken.isBlank() && userDAO.findUserBySessionToken(userToken).isPresent()) {
            throw new ForbiddenResponse("Admin access required.");
        }
        throw new UnauthorizedResponse("Admin authentication required.");
    }

    private void login(Context ctx) throws SQLException {
        if (!adminAuthService.isAdminAvailable()) {
            ctx.status(503).json(Map.of(
                    "message", "Admin login is not configured. Set the ADMIN_PASSWORD environment variable and restart the server."
            ));
            return;
        }

        AdminLoginRequest req = ctx.bodyAsClass(AdminLoginRequest.class);
        String email = req.email() == null ? "" : req.email().trim();
        String password = req.password() == null ? "" : req.password();

        if (email.isEmpty() || password.isEmpty()) {
            throw new IllegalArgumentException("Enter both admin email and password.");
        }

        Optional<User> adminOpt = adminAuthService.authenticate(email, password);
        if (adminOpt.isEmpty()) {
            ctx.status(401).json(Map.of("message", "Invalid admin credentials."));
            return;
        }

        // Rotate any existing admin token on login to prevent session fixation.
        String oldToken = ctx.cookie(ADMIN_SESSION_COOKIE);
        if (oldToken != null && !oldToken.isBlank()) {
            adminAuthService.logout(oldToken);
        }

        User admin = adminOpt.get();
        String token = adminAuthService.createSession(admin.id());
        setAdminCookie(ctx, token, adminAuthService.sessionMaxAgeSeconds());
        ctx.json(Map.of(
                "admin", admin,
                "message", "Admin login successful."
        ));
    }

    private void logout(Context ctx) throws SQLException {
        String token = ctx.cookie(ADMIN_SESSION_COOKIE);
        if (token != null && !token.isBlank()) {
            adminAuthService.logout(token);
        }
        clearAdminCookie(ctx);
        ctx.json(Map.of("message", "Admin logged out successfully."));
    }

    private void me(Context ctx) throws SQLException {
        Optional<User> admin = resolveAdmin(ctx);
        if (admin.isEmpty()) {
            ctx.status(401).json(Map.of("message", "Admin authentication required."));
            return;
        }
        ctx.json(Map.of("admin", admin.get()));
    }

    private void stats(Context ctx) throws SQLException {
        ctx.json(adminDAO.getDashboardStats());
    }

    private void listUsers(Context ctx) throws SQLException {
        ctx.json(adminDAO.listUsers(ctx.queryParam("search")));
    }

    private void userDetail(Context ctx) throws SQLException {
        long userId = Long.parseLong(ctx.pathParam("id"));
        Optional<Map<String, Object>> detail = adminDAO.getUserDetail(userId, ctx.queryParam("month"));
        if (detail.isEmpty()) {
            ctx.status(404).json(Map.of("message", "User not found."));
            return;
        }
        ctx.json(detail.get());
    }

    private void userTransactions(Context ctx) throws SQLException {
        long userId = Long.parseLong(ctx.pathParam("id"));
        if (adminDAO.findUserProfile(userId).isEmpty()) {
            ctx.status(404).json(Map.of("message", "User not found."));
            return;
        }
        ctx.json(adminDAO.getUserTransactions(userId, ctx.queryParam("type"), ctx.queryParam("month")));
    }

    private void userBudgets(Context ctx) throws SQLException {
        long userId = Long.parseLong(ctx.pathParam("id"));
        if (adminDAO.findUserProfile(userId).isEmpty()) {
            ctx.status(404).json(Map.of("message", "User not found."));
            return;
        }
        ctx.json(adminDAO.getUserBudgets(userId, ctx.queryParam("month")));
    }

    private void updateUserStatus(Context ctx) throws SQLException {
        long userId = Long.parseLong(ctx.pathParam("id"));
        UpdateStatusRequest req = ctx.bodyAsClass(UpdateStatusRequest.class);
        if (req.active() == null) {
            throw new IllegalArgumentException("Provide 'active' as true or false.");
        }
        boolean found = adminDAO.updateUserStatus(userId, req.active());
        if (!found) {
            ctx.status(404).json(Map.of("message", "User not found."));
            return;
        }
        ctx.json(Map.of(
                "active", req.active(),
                "message", req.active() ? "User account activated." : "User account deactivated. Financial records preserved."
        ));
    }

    private Optional<User> resolveAdmin(Context ctx) throws SQLException {
        String token = ctx.cookie(ADMIN_SESSION_COOKIE);
        return adminAuthService.resolveSession(token);
    }

    private void setAdminCookie(Context ctx, String token, long maxAgeSeconds) {
        String header = ADMIN_SESSION_COOKIE + "=" + token
                + "; Path=/; HttpOnly; SameSite=Lax; Max-Age=" + maxAgeSeconds
                + (secureCookie ? "; Secure" : "");
        ctx.res().addHeader("Set-Cookie", header);
    }

    private void clearAdminCookie(Context ctx) {
        String header = ADMIN_SESSION_COOKIE + "=; Path=/; HttpOnly; SameSite=Lax; Max-Age=0"
                + (secureCookie ? "; Secure" : "");
        ctx.res().addHeader("Set-Cookie", header);
    }

    private void requireJson(Context ctx) {
        String contentType = ctx.contentType();
        if (contentType == null || !contentType.toLowerCase().startsWith("application/json")) {
            throw new IllegalArgumentException("Send JSON with Content-Type: application/json.");
        }
    }

    public record AdminLoginRequest(String email, String password) {}

    public record UpdateStatusRequest(Boolean active) {}
}
