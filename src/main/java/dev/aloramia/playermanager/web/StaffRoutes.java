package dev.aloramia.playermanager.web;

import dev.aloramia.playermanager.auth.StaffService;
import dev.aloramia.playermanager.moderation.Permissions;

import java.util.List;
import java.util.Map;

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
        @SuppressWarnings("unchecked")
        List<String> permissions = body.get("permissions") instanceof List<?> list
                ? (List<String>) list
                : List.of();
        StaffService.Role role = staff.createRole(name, permissions);
        return Response.json(201, Map.of("role", role));
    }

    private Response updateRole(RequestContext context) {
        requirePermission(context);
        long id = context.pathParam("id") != null ? Long.parseLong(context.pathParam("id")) : 0;
        Map<String, Object> body = context.json(Map.class);
        String name = stringValue(body.get("name"));
        @SuppressWarnings("unchecked")
        List<String> permissions = body.get("permissions") instanceof List<?> list
                ? (List<String>) list
                : List.of();
        StaffService.Role role = staff.updateRole(id, name, permissions);
        return Response.json(200, Map.of("role", role));
    }

    private Response deleteRole(RequestContext context) {
        requirePermission(context);
        long id = context.pathParam("id") != null ? Long.parseLong(context.pathParam("id")) : 0;
        staff.deleteRole(id);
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
        StaffService.StaffAccount account = staff.createStaff(username, password, displayName, role);
        return Response.json(201, Map.of("account", account));
    }

    private Response updateStaff(RequestContext context) {
        requirePermission(context);
        long id = context.pathParam("id") != null ? Long.parseLong(context.pathParam("id")) : 0;
        Map<String, Object> body = context.json(Map.class);
        String displayName = stringValue(body.get("displayName"));
        String role = stringValue(body.get("role"));
        boolean disabled = Boolean.TRUE.equals(body.get("disabled"));
        staff.updateStaff(id, displayName, role, disabled);
        return Response.json(200, Map.of("ok", true));
    }

    private Response deleteStaff(RequestContext context) {
        requirePermission(context);
        long id = context.pathParam("id") != null ? Long.parseLong(context.pathParam("id")) : 0;
        staff.deleteStaff(id);
        return Response.json(204, null);
    }

    private Response resetPassword(RequestContext context) {
        requirePermission(context);
        long id = context.pathParam("id") != null ? Long.parseLong(context.pathParam("id")) : 0;
        Map<String, Object> body = context.json(Map.class);
        String password = stringValue(body.get("password"));
        staff.resetStaffPassword(id, password);
        return Response.json(200, Map.of("ok", true));
    }

    private void requirePermission(RequestContext context) {
        if (!Permissions.can(context.requireSession().account(), STAFF_MANAGE)) {
            throw ApiException.forbidden("permission_denied", "Your account cannot manage staff.");
        }
    }

    private static String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}