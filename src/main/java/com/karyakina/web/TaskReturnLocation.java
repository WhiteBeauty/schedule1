package com.karyakina.web;

import java.net.URI;
import java.util.Set;

/** Принимает только внутренние страницы списков, сохраняя фильтры в query. */
public final class TaskReturnLocation {
    private static final Set<String> LIST_PATHS = Set.of("/admin/duplicates", "/placement-queue", "/schedule", "/my-tasks", "/notifications",
            "/schedule/calendar/week", "/schedule/calendar/month", "/performance",
            "/admin/approvals", "/admin/approvals/declines");

    private TaskReturnLocation() {}

    public static boolean isAllowed(String location) {
        if (location == null || location.contains("\\") || location.chars().anyMatch(Character::isISOControl)) {
            return false;
        }
        try {
            URI uri = URI.create(location);
            if (uri.isAbsolute() || uri.getRawAuthority() != null || uri.getRawFragment() != null) {
                return false;
            }
            String path = uri.getRawPath();
            return LIST_PATHS.contains(path) || path != null && path.matches("/performance/[0-9]+");
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}
