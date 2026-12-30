package dev.aloramia.playermanager.web;

import dev.aloramia.playermanager.auth.StaffService;
import dev.aloramia.playermanager.moderation.Permissions;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Staff account and role management endpoints.
 */
public final class StaffRoutes {

    private static final String STAFF_MANAGE = "playermanager.staff.manage";

    private final StaffService staff;

    public StaffRoutes(StaffService staff) {
        this.staff = staff;
    }

    public void register(Router router) {
        router.get("/api/staff/roles", true, this::listRoles);
        router.post("/api/staff/roles", true, this::createRole);
        router.put("/api/staff/roles/{id}", true, this::updateRole);
        router.delete("/api/staff/roles/{id}", true, this::deleteRole);

        router.get("/api/staff", true, this::listStaff);
        router.post("/api/staff", true, this::createStaff);
        router.put("/api/staff/{id}", true, this::updateStaff);
        router.delete("/api/staff/{id}", true, this::deleteStaff);
        router.post("/api/staff/{id}/password", true, this::resetPassword);
    }

    private Response listRoles(RequestContext context) {
        requirePermission(context);
        List<StaffService.Role> roles = staff.listRoles();
        return Response.json(200, Map.of("roles", roles));
    }

    private Response createRole(RequestContext context) {
        requirePermission(context);
        Map<String, Object> body = context.json(Map.class);
        String name = stringValue(body.get("name"));
        List<String> permissions = stringList(body.get("permissions"));
        StaffService.Role role = guard(() -> staff.createRole(name, permissions));
        return Response.json(201, Map.of("role", role));
    }

    private Response updateRole(RequestContext context) {
        requirePermission(context);
        long id = pathId(context);
        Map<String, Object> body = context.json(Map.class);
        String name = stringValue(body.get("name"));
        List<String> permissions = stringList(body.get("permissions"));
        StaffService.Role role = guard(() -> staff.updateRole(id, name, permissions));
        return Response.json(200, Map.of("role", role));
    }

    private Response deleteRole(RequestContext context) {
        requirePermission(context);
        long id = pathId(context);
        guard(() -> {
            staff.deleteRole(id);
            return null;
        });
        return Response.json(204, null);
    }

    private Response listStaff(RequestContext context) {
        requirePermission(context);
        List<StaffService.StaffAccount> accounts = staff.listStaff();
        return Response.json(200, Map.of("accounts", accounts));
    }

    private Response createStaff(RequestContext context) {
        requirePermission(context);
        Map<String, Object> body = context.json(Map.class);
        String username = stringValue(body.get("username"));
        String password = stringValue(body.get("password"));
        String displayName = stringValue(body.get("displayName"));
        String role = stringValue(body.get("role"));
        StaffService.StaffAccount account = guard(() -> staff.createStaff(username, password, displayName, role));
        return Response.json(201, Map.of("account", account));
    }

    private Response updateStaff(RequestContext context) {
        requirePermission(context);
        long id = pathId(context);
        Map<String, Object> body = context.json(Map.class);
        String displayName = stringValue(body.get("displayName"));
        String role = stringValue(body.get("role"));
        boolean disabled = Boolean.TRUE.equals(body.get("disabled"));
        guard(() -> {
            staff.updateStaff(id, displayName, role, disabled);
            return null;
        });
        return Response.json(200, Map.of("ok", true));
    }

    private Response deleteStaff(RequestContext context) {
        requirePermission(context);
        long id = pathId(context);
        guard(() -> {
            staff.deleteStaff(id);
            return null;
        });
        return Response.json(204, null);
    }

    private Response resetPassword(RequestContext context) {
        requirePermission(context);
        long id = pathId(context);
        Map<String, Object> body = context.json(Map.class);
        String password = stringValue(body.get("password"));
        guard(() -> {
            staff.resetStaffPassword(id, password);
            return null;
        });
        return Response.json(200, Map.of("ok", true));
    }

    private void requirePermission(RequestContext context) {
        if (!Permissions.can(context.requireSession().account(), STAFF_MANAGE)) {
            throw ApiException.forbidden("permission_denied", "Your account cannot manage staff.");
        }
    }

    /**
     * StaffService signals validation problems (bad names, weak passwords,
     * protected owner accounts, reserved role names) with
     * IllegalArgumentException. Those are client errors and must surface as
     * 400 responses, never 500s.
     */
    private static <T> T guard(Supplier<T> call) {
        try {
            return call.get();
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest(e.getMessage());
        }
    }

    private static long pathId(RequestContext context) {
        String raw = context.pathParam("id");
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw ApiException.badRequest("The id must be a number.");
        }
    }

    private static List<String> stringList(Object value) {
        if (value == null) {
            return List.of();
        }
        if (!(value instanceof List<?> list)) {
            throw ApiException.badRequest("Permissions must be a list of strings.");
        }
        List<String> out = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof String text)) {
                throw ApiException.badRequest("Permissions must be a list of strings.");
            }
            out.add(text);
        }
        return out;
    }

    private static String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}