package dev.aloramia.playermanager.web;

import dev.aloramia.playermanager.moderation.Permissions;
import dev.aloramia.playermanager.reports.ReportService;

import java.util.List;
import java.util.Map;

/**
 * Player report endpoints.
 */
public final class ReportRoutes {

    private final ReportService reports;

    public ReportRoutes(ReportService reports) {
        this.reports = reports;
    }

    public void register(Router router) {
        router.get("/api/reports", true, this::listReports);
        router.post("/api/reports/{id}/resolve", true, this::resolveReport);
    }

    private Response listReports(RequestContext context) {
        requirePermission(context);
        String status = context.query("status", "OPEN");
        int page = context.queryInt("page", 1, 1, 1000);
        int pageSize = context.queryInt("pageSize", 25, 1, 100);

        List<ReportService.Report> items = reports.listReports(status, page, pageSize);
        int total = reports.countReports(status);
        int totalPages = Math.max(1, (int) Math.ceil(total / (double) pageSize));

        return Response.json(200, Map.of(
                "items", items,
                "page", page,
                "pageSize", pageSize,
                "total", total,
                "totalPages", totalPages
        ));
    }

    private Response resolveReport(RequestContext context) {
        requirePermission(context);
        long id;
        try {
            id = Long.parseLong(context.pathParam("id"));
        } catch (NumberFormatException e) {
            throw ApiException.badRequest("The report id must be a number.");
        }
        String resolvedBy = context.requireSession().account().username();
        reports.resolveReport(id, resolvedBy);
        return Response.json(200, Map.of("ok", true));
    }

    private void requirePermission(RequestContext context) {
        if (!Permissions.can(context.requireSession().account(), Permissions.VIEW)) {
            throw ApiException.forbidden("permission_denied", "Your account cannot view reports.");
        }
    }
}