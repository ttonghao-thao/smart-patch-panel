package com.smartpatch.panel.security;

import com.smartpatch.panel.model.entity.User;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public final class MenuAccess {
    private MenuAccess() {}

    private static final String DTU = "/workbench/dtu-monitor", BUILDING = "/building-workbench",
        CAD = "/cad-imports", NMS = "/nms/topology", SERVICE = "/service/commands",
        SETTINGS = "/system/config", BASIC = "/system/basic-data", MODELS = "/system/device-info",
        FIRMWARE = "/system/firmware-upgrade", REPORTS = "/phase2/reports", POINTS = "/info-points";
    private static final Set<String> MENUS = Set.of("/screen", DTU, BUILDING, CAD, "/racks", "/devices",
        "/ports", POINTS, NMS, SERVICE, REPORTS, SETTINGS, BASIC, MODELS, FIRMWARE, "/system/help");

    public static String validate(String paths) {
        if (paths == null || paths.isBlank() || !MENUS.containsAll(Arrays.asList(paths.split(",", -1)))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择有效的授权菜单");
        }
        return Arrays.stream(paths.split(",")).distinct().collect(Collectors.joining(","));
    }

    public static boolean allows(User user, String method, String path) {
        return allows(user, method, path, Map.of());
    }

    private static boolean scoped(Map<String, String[]> params, String key) {
        String[] values = params.get(key);
        return values != null && values.length == 1 && values[0].matches("[1-9][0-9]*");
    }

    static boolean allows(User user, String method, String path, Map<String, String[]> params) {
        if ("SUPER_ADMIN".equals(user.getRole())) return "admin".equals(user.getUsername());
        if (!"ADMIN".equals(user.getRole()) && !"VIEWER".equals(user.getRole())) return false;
        boolean read = method.equals("GET") || method.equals("HEAD");
        if (!read && !"ADMIN".equals(user.getRole()) && !(method.equals("POST") && path.equals("/search/global"))) return false;
        if ("VIEWER".equals(user.getRole()) && (path.startsWith("/exports/") || path.startsWith("/qrcodes/")
            || path.endsWith("/export") || path.endsWith("/template") || path.endsWith("/qrcode")
            || path.endsWith("/download"))) return false;
        if ("VIEWER".equals(user.getRole()) && path.matches("/(dtu-config|system/(control-interface-test|test-commands|test-command-logs))(/.*)?")) return false;
        if (user.getMenuPaths() == null || user.getMenuPaths().isBlank()) return false;
        var menus = Arrays.asList(user.getMenuPaths().split(","));
        if (menus.stream().noneMatch(MENUS::contains)) return false;
        if (path.equals("/search") || path.equals("/search/global")) return menus.containsAll(MENUS);
        if (read && path.matches("/system/(device|info-point|room|port)-types/options")) return true;
        if (read && path.matches("/(buildings|rooms|floors)/options"))
            return menus.contains(BUILDING) || menus.contains(POINTS) || menus.contains("/racks")
                || (menus.contains(CAD) && path.equals("/buildings/options"));
        if (read && path.equals("/link-health") && (
            (menus.contains(POINTS) && scoped(params, "pointId"))
            || (menus.contains(SERVICE) && scoped(params, "alertId"))
            || (menus.contains("/racks") && scoped(params, "linkId")))) return true;
        if (read && path.equals("/info-points/options") && menus.contains("/devices")) return true;
        if (read && path.matches("/nms/mib/(port|observations)")) {
            boolean pointDetail = menus.contains(POINTS) || menus.contains(BUILDING);
            if (path.endsWith("/port") && pointDetail && scoped(params, "pointId")) return true;
            if (scoped(params, "devicePortId") && (menus.contains("/racks")
                || (pointDetail && path.endsWith("/observations")))) return true;
        }
        if (read && path.equals("/dtu-management-domains") && menus.contains(DTU)) return true;
        if (read && path.matches("/maps(/[0-9]+)?") && menus.contains("/screen")) return true;
        if (method.equals("DELETE") && path.matches("/devices/[0-9]+/offline") && menus.contains(DTU)) return true;
        if (read && path.equals("/ops-monitor/dtus") && menus.contains(FIRMWARE)) return true;
        if (read && path.equals("/system/device-brands") && (menus.contains(MODELS) || menus.contains("/devices"))) return true;
        if (read && path.equals("/phase2/device-models") && (menus.contains("/racks") || menus.contains("/devices"))) return true;
        if (read && path.equals("/racks/overview") && menus.contains("/devices")) return true;
        if (read && path.equals("/dtu-management-domains") && menus.contains(NMS)) return true;
        if (read && path.equals("/dtu-ports/cascades") && menus.contains("/racks")) return true;
        if (menus.contains(BUILDING)) {
            if (read && path.matches("/info-points/(map-markers|room-summary|[0-9]+(/operation-detail)?)")) return true;
            if (method.equals("POST") && path.equals("/info-points/map-marker")) return true;
            if (method.equals("PUT") && path.matches("/info-points/[0-9]+/position")) return true;
        }
        if (read && path.equals("/nms/access/points") && menus.contains(POINTS)) return true;
        if (read && path.equals("/nms/access/events") && menus.contains(NMS)) return true;
        if (read && path.matches("/nms/access(/events)?") && scoped(params, "pointId")
            && (menus.contains(POINTS) || menus.contains(BUILDING))) return true;
        if (path.matches("/dtus/(firmware/upload|[0-9]+/ota-.*)")) return menus.contains(FIRMWARE);
        if (path.matches("/devices/([0-9]+/rack-(placement|position)|available-for-rack|dtu-options-for-rack)"))
            return menus.contains("/racks");
        if ("VIEWER".equals(user.getRole()) && path.startsWith("/cad/campuses"))
            return read && menus.contains(CAD) && path.matches("/cad/campuses(/[0-9]+)?");
        if (path.startsWith("/cad/floors/") && read && menus.contains(BUILDING)) return true;
        if (path.startsWith("/mqtt/broadcast/config")) return menus.contains(SETTINGS);
        if (path.equals("/exports/info-points")) return read && menus.contains(POINTS);
        String[] parts = path.split("/", 4);
        if (parts.length < 2) return false;
        String key = switch (parts[1]) {
            case "phase2", "phase3", "system", "nms", "mqtt" -> parts.length > 2 ? parts[1] + "/" + parts[2] : "";
            default -> parts[1];
        };
        String menu = switch (key) {
            case "screen", "dashboard" -> "/screen";
            case "ops-monitor", "dtus", "dtu-ports", "phase2/dtus", "mqtt/broadcast" -> DTU;
            case "buildings", "floors", "rooms", "maps", "files" -> BUILDING;
            case "cad" -> CAD;
            case "racks", "rack", "cabinets", "wiring-rooms", "dtu-management-domains" -> "/racks";
            case "devices", "nms/access" -> "/devices";
            case "ports", "port-overview", "patch-panels", "patch-panel-ports" -> "/ports";
            case "info-points", "information-points", "qrcodes" -> POINTS;
            case "nms/topology", "nms/mib", "nms/observations", "switches", "switch-ports",
                "nms-mac", "nms-vct", "link-health", "scan-jobs" -> NMS;
            case "service", "commands", "alerts", "alarms", "phase2/alerts", "work-orders",
                "phase3/work-orders", "phase3/work-order-logs" -> SERVICE;
            case "reports" -> REPORTS;
            case "system/device-brands", "system/device-types", "system/port-types", "system/room-types",
                "system/info-point-types" -> BASIC;
            case "system/mqtt-configs", "system/notifications", "system/test-commands", "system/test-command-logs",
                "system/mail", "system/control-interface-test", "phase2/notification-configs",
                "phase2/mqtt-configs", "phase2/notification-events", "dtu-config" -> SETTINGS;
            case "device-model-management", "device-models", "phase2/device-models", "phase2/device-templates" -> MODELS;
            case "phase2/help-documents" -> "/system/help";
            default -> "";
        };
        return !menu.isEmpty() && menus.contains(menu);
    }
}
